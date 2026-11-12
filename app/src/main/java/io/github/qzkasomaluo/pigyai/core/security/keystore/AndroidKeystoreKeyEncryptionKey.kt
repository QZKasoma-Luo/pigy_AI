package io.github.qzkasomaluo.pigyai.core.security.keystore

import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.security.InvalidAlgorithmParameterException
import java.security.KeyStore
import java.security.ProviderException
import java.security.UnrecoverableKeyException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec

/**
 * The hardware-held AES-256-GCM key that wraps the master key, stored in the Android Keystore.
 *
 * Every use requires the user to have been verified (timeout 0), accepting either a Class 3
 * biometric or the device credential, so a cipher from [newEncryptCipher] or [newDecryptCipher]
 * refuses to work until the system prompt authorised it. StrongBox is preferred when the device
 * has it; otherwise the TEE is used (see docs/SECURITY_DESIGN.md).
 *
 * Every method performs blocking Binder calls: callers run them on an IO dispatcher. This class
 * never switches threads.
 */
class AndroidKeystoreKeyEncryptionKey(
    context: Context,
    private val alias: String = DEFAULT_ALIAS,
) : KeyEncryptionKey {

    private val keyguardManager = context.getSystemService(KeyguardManager::class.java)
    private val hasStrongBox =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)

    override fun exists(): Boolean = keyStore().containsAlias(alias)

    /**
     * Creates the key, replacing an existing one.
     *
     * @throws DeviceNotSecureException when the device has no secure screen lock
     */
    override fun create() {
        if (keyguardManager?.isDeviceSecure != true) throw DeviceNotSecureException()
        delete()
        try {
            generateKey(useStrongBox = hasStrongBox)
        } catch (e: StrongBoxUnavailableException) {
            // StrongBox was preferred, not required: fall back to the TEE. Only when the failed
            // attempt actually used StrongBox, otherwise there is nothing to fall back from.
            if (!hasStrongBox) throw e
            generateKey(useStrongBox = false)
        } catch (e: ProviderException) {
            if (!hasStrongBox) throw e
            generateKey(useStrongBox = false)
        } catch (e: InvalidAlgorithmParameterException) {
            // The secure lock screen can disappear between the check above and the generation.
            if (e.cause is IllegalStateException) throw DeviceNotSecureException(e)
            throw e
        }
    }

    /** Deletes the key if present; a missing key is not an error. */
    override fun delete() {
        val store = keyStore()
        if (store.containsAlias(alias)) store.deleteEntry(alias)
    }

    /**
     * A cipher for wrapping; its fresh IV is available from [Cipher.getIV].
     *
     * @throws KeyInvalidatedException if the key is missing or invalidated
     */
    override fun newEncryptCipher(): Cipher = withKey { key ->
        Cipher.getInstance(AES_GCM_NO_PADDING).apply { init(Cipher.ENCRYPT_MODE, key) }
    }

    /**
     * A cipher for unwrapping with [iv].
     *
     * @throws KeyInvalidatedException if the key is missing or invalidated
     */
    override fun newDecryptCipher(iv: ByteArray): Cipher = withKey { key ->
        Cipher.getInstance(AES_GCM_NO_PADDING).apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        }
    }

    /**
     * Where the key lives: StrongBox, the trusted execution environment, software, or Unknown
     * when the key is missing or the information cannot be obtained.
     */
    // DEPRECATION: KeyInfo.isInsideSecureHardware is deprecated in API 33 in favour of
    // securityLevel, but securityLevel does not exist on API 30, where isInsideSecureHardware is
    // still the documented way (see the M1-B card). The API-31+ path does not use it.
    @Suppress("DEPRECATION")
    override fun protection(): KeyProtection {
        val key = try {
            keyStore().getKey(alias, null) as? SecretKey ?: return KeyProtection.Unknown
        } catch (_: Exception) {
            return KeyProtection.Unknown
        }
        return try {
            val factory = SecretKeyFactory.getInstance(key.algorithm, ANDROID_KEYSTORE)
            // android.jar ships getKeySpec without generics, hence the cast.
            val info = factory.getKeySpec(key, KeyInfo::class.java) as KeyInfo
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                when (info.securityLevel) {
                    KeyProperties.SECURITY_LEVEL_STRONGBOX -> KeyProtection.StrongBox
                    KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT,
                    KeyProperties.SECURITY_LEVEL_UNKNOWN_SECURE,
                    -> KeyProtection.TrustedEnvironment
                    KeyProperties.SECURITY_LEVEL_SOFTWARE -> KeyProtection.Software
                    else -> KeyProtection.Unknown
                }
            } else {
                // API 30 has no security-level distinction: inside secure hardware, but not
                // whether it is StrongBox or a TEE.
                if (info.isInsideSecureHardware) {
                    KeyProtection.TrustedEnvironment
                } else {
                    KeyProtection.Software
                }
            }
        } catch (_: Exception) {
            KeyProtection.Unknown
        }
    }

    /** Loads the key and runs [block]; missing or invalidated keys become [KeyInvalidatedException]. */
    private fun <T> withKey(block: (SecretKey) -> T): T {
        val key = try {
            keyStore().getKey(alias, null) as? SecretKey ?: throw KeyInvalidatedException()
        } catch (e: KeyInvalidatedException) {
            throw e
        } catch (e: UnrecoverableKeyException) {
            throw KeyInvalidatedException(e)
        }
        return try {
            block(key)
        } catch (e: KeyPermanentlyInvalidatedException) {
            throw KeyInvalidatedException(e)
        } catch (e: UnrecoverableKeyException) {
            throw KeyInvalidatedException(e)
        }
    }

    private fun generateKey(useStrongBox: Boolean) {
        val builder = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setKeySize(KEY_SIZE_BITS)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            // One authorised operation per unlock; the system prompt must have run first.
            .setUserAuthenticationRequired(true)
            .setUserAuthenticationParameters(
                0,
                KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL,
            )
            // Enrolling a new fingerprint already requires the device credential, which unlocks
            // the vault anyway, so invalidation would only destroy data without adding security.
            .setInvalidatedByBiometricEnrollment(false)
        if (useStrongBox) builder.setIsStrongBoxBacked(true)
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).apply {
            init(builder.build())
            generateKey()
        }
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    companion object {
        const val DEFAULT_ALIAS = "pigy.vault.kek.v1"

        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val AES_GCM_NO_PADDING = "AES/GCM/NoPadding"
        private const val KEY_SIZE_BITS = 256
        private const val GCM_TAG_LENGTH_BITS = 128
    }
}
