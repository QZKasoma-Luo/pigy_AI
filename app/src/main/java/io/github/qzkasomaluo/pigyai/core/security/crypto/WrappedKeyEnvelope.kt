package io.github.qzkasomaluo.pigyai.core.security.crypto

import java.nio.charset.StandardCharsets

/**
 * On-disk form of the wrapped master key. Layout: see docs/SECURITY_DESIGN.md.
 */
class WrappedKeyEnvelope(iv: ByteArray, ciphertext: ByteArray) {
    init {
        require(iv.size == IV_SIZE_BYTES) { "The IV must be $IV_SIZE_BYTES bytes" }
        require(ciphertext.size == CIPHERTEXT_SIZE_BYTES) { "The ciphertext must be $CIPHERTEXT_SIZE_BYTES bytes" }
    }

    val iv: ByteArray = iv.copyOf()
    val ciphertext: ByteArray = ciphertext.copyOf()

    fun encode(): ByteArray {
        val out = ByteArray(ENCODED_SIZE_BYTES)
        MAGIC.copyInto(out, 0)
        out[4] = FORMAT_VERSION.toByte()
        out[5] = IV_SIZE_BYTES.toByte()
        this.iv.copyInto(out, 6)
        ciphertext.copyInto(out, 6 + IV_SIZE_BYTES)
        return out
    }

    companion object {
        const val FORMAT_VERSION = 1
        const val IV_SIZE_BYTES = 12
        const val CIPHERTEXT_SIZE_BYTES = 48      // 32-byte key + 16-byte GCM tag
        const val ENCODED_SIZE_BYTES = 66

        private val MAGIC = byteArrayOf(0x50, 0x47, 0x4D, 0x4B) // "PGMK"

        /** "pigy.master-key.v1" in US-ASCII; a new array on every call. */
        fun associatedData(): ByteArray =
            "pigy.master-key.v1".toByteArray(StandardCharsets.US_ASCII)

        /** @throws EnvelopeFormatException if [bytes] is not exactly one well-formed envelope. */
        fun decode(bytes: ByteArray): WrappedKeyEnvelope {
            if (bytes.size != ENCODED_SIZE_BYTES) {
                throw EnvelopeFormatException("The envelope is not the documented size")
            }
            for (i in MAGIC.indices) {
                if (bytes[i] != MAGIC[i]) throw EnvelopeFormatException("The envelope has the wrong magic")
            }
            if (bytes[4].toInt() and 0xFF != FORMAT_VERSION) {
                throw EnvelopeFormatException("The envelope has an unsupported version")
            }
            if (bytes[5].toInt() and 0xFF != IV_SIZE_BYTES) {
                throw EnvelopeFormatException("The envelope has an unsupported IV length")
            }
            val iv = bytes.copyOfRange(6, 6 + IV_SIZE_BYTES)
            val ciphertext = bytes.copyOfRange(6 + IV_SIZE_BYTES, ENCODED_SIZE_BYTES)
            return WrappedKeyEnvelope(iv, ciphertext)
        }
    }
}

class EnvelopeFormatException(message: String) : Exception(message)
