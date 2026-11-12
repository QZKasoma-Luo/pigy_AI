package io.github.qzkasomaluo.pigyai.core.security.storage

import io.github.qzkasomaluo.pigyai.core.security.crypto.KeyDerivation
import io.github.qzkasomaluo.pigyai.core.security.crypto.SecretBytes

/**
 * SQLCipher's raw-key form for a derived database key.
 *
 * The key is already 256 uniformly random bits, so the passphrase KDF is skipped: SQLCipher takes
 * the ASCII bytes of `x'<64 lowercase hex digits>'` (67 bytes) as the key directly. The form is
 * assembled byte by byte on purpose: the key material never passes through a `String`.
 */
object SqlCipherKey {
    const val RAW_KEY_SPEC_SIZE_BYTES = 67

    private const val HEX_DIGITS = "0123456789abcdef"

    /** @throws IllegalArgumentException unless [key] is exactly 32 bytes. */
    fun rawKeySpec(key: SecretBytes): ByteArray = key.use { bytes ->
        require(bytes.size == KeyDerivation.KEY_SIZE_BYTES) {
            "The database key must be ${KeyDerivation.KEY_SIZE_BYTES} bytes"
        }
        val spec = ByteArray(RAW_KEY_SPEC_SIZE_BYTES)
        spec[0] = 'x'.code.toByte()
        spec[1] = '\''.code.toByte()
        for (i in bytes.indices) {
            val value = bytes[i].toInt() and 0xFF
            spec[2 + i * 2] = HEX_DIGITS[value ushr 4].code.toByte()
            spec[3 + i * 2] = HEX_DIGITS[value and 0x0F].code.toByte()
        }
        spec[RAW_KEY_SPEC_SIZE_BYTES - 1] = '\''.code.toByte()
        spec
    }
}
