package io.github.qzkasomaluo.pigyai.core.security.keystore

import javax.crypto.Cipher

/**
 * The hardware-held key that wraps the master key. On a device every cipher it returns
 * must be authorised by the user before it will work.
 *
 * This card defines the contract only; the Android Keystore implementation arrives in M1-B.
 */
interface KeyEncryptionKey {
    fun exists(): Boolean

    /** Creates the key, replacing an existing one. @throws DeviceNotSecureException without a screen lock. */
    fun create()

    /** Deletes the key if present. */
    fun delete()

    /** A cipher for wrapping; its fresh IV is available from Cipher.getIV(). @throws KeyInvalidatedException */
    fun newEncryptCipher(): Cipher

    /** A cipher for unwrapping with [iv]. @throws KeyInvalidatedException if the key is missing or invalidated. */
    fun newDecryptCipher(iv: ByteArray): Cipher

    fun protection(): KeyProtection
}

enum class KeyProtection { StrongBox, TrustedEnvironment, Software, Unknown }

class DeviceNotSecureException(cause: Throwable? = null) :
    Exception("The device has no secure screen lock", cause)

class KeyInvalidatedException(cause: Throwable? = null) :
    Exception("The key-encryption key is missing or invalidated", cause)
