package io.github.qzkasomaluo.pigyai.core.security.crypto

import com.google.crypto.tink.subtle.Hkdf
import java.nio.charset.StandardCharsets

/**
 * Derives purpose keys from the master key with HKDF-SHA256 (RFC 5869).
 *
 * The master key is never used directly: each purpose gets its own key, so a weakness in one use
 * cannot expose the key of another (see docs/SECURITY_DESIGN.md).
 */
object KeyDerivation {
    const val KEY_SIZE_BYTES = 32

    /**
     * HKDF-SHA256 (RFC 5869), empty salt, info = [KeyPurpose.label] in US-ASCII, 32 bytes out.
     *
     * [master] is neither modified nor destroyed; every intermediate array is zeroed.
     */
    fun derive(master: SecretBytes, purpose: KeyPurpose): SecretBytes {
        var result: SecretBytes? = null
        master.use { masterBytes ->
            val info = purpose.label.toByteArray(StandardCharsets.US_ASCII)
            val derived = hkdfSha256(masterBytes, ByteArray(0), info, KEY_SIZE_BYTES)
            result = SecretBytes(derived)
            derived.fill(0)
        }
        return checkNotNull(result)
    }

    /** Plain HKDF-SHA256, exposed for the RFC test vectors. */
    internal fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, size: Int): ByteArray =
        Hkdf.computeHkdf("HMACSHA256", ikm, salt, info, size)
}
