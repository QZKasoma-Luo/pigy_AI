package io.github.qzkasomaluo.pigyai.core.security.testing

import io.github.qzkasomaluo.pigyai.core.security.keystore.DeviceNotSecureException
import io.github.qzkasomaluo.pigyai.core.security.keystore.KeyEncryptionKey
import io.github.qzkasomaluo.pigyai.core.security.keystore.KeyInvalidatedException
import io.github.qzkasomaluo.pigyai.core.security.keystore.KeyProtection
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Software stand-in for the Android Keystore: an AES-256-GCM key in the JCE.
 * Can simulate a device without a secure screen lock ([noSecureLock]) and a permanently
 * invalidated key ([invalidate]).
 */
class FakeKeyEncryptionKey(
    private val random: SecureRandom = SecureRandom(),
) : KeyEncryptionKey {

    /** When true, [create] fails as if the device has no secure screen lock. */
    var noSecureLock = false

    private var key: SecretKey? = null
    private var invalidated = false

    override fun exists(): Boolean = key != null

    /** Simulates permanent invalidation, e.g. after a new biometric enrollment. */
    fun invalidate() {
        invalidated = true
    }

    override fun create() {
        if (noSecureLock) throw DeviceNotSecureException()
        val bytes = ByteArray(32)
        try {
            random.nextBytes(bytes)
            key = SecretKeySpec(bytes, "AES")
        } finally {
            bytes.fill(0)
        }
        invalidated = false
    }

    override fun delete() {
        key = null
        invalidated = false
    }

    override fun newEncryptCipher(): Cipher {
        val usable = usableKey()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, usable)
        }
    }

    override fun newDecryptCipher(iv: ByteArray): Cipher {
        val usable = usableKey()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, usable, GCMParameterSpec(128, iv))
        }
    }

    override fun protection(): KeyProtection = KeyProtection.Software

    private fun usableKey(): SecretKey {
        val usable = key ?: throw KeyInvalidatedException()
        if (invalidated) throw KeyInvalidatedException()
        return usable
    }
}
