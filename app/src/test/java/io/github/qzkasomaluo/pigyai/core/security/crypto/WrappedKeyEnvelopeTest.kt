package io.github.qzkasomaluo.pigyai.core.security.crypto

import java.nio.charset.StandardCharsets
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class WrappedKeyEnvelopeTest {

    @Test
    fun roundTripPreservesIvAndCiphertext() {
        val iv = ByteArray(12) { (it * 3).toByte() }
        val ciphertext = ByteArray(48) { (it * 7).toByte() }
        val decoded = WrappedKeyEnvelope.decode(WrappedKeyEnvelope(iv, ciphertext).encode())
        assertArrayEquals(iv, decoded.iv)
        assertArrayEquals(ciphertext, decoded.ciphertext)
    }

    @Test
    fun encodingMatchesTheDocumentedLayout() {
        val iv = unhex("000102030405060708090a0b")
        val ciphertext = ByteArray(48) { 0xaa.toByte() }
        val expected = unhex("50474d4b010c") + iv + ciphertext
        assertArrayEquals(expected, WrappedKeyEnvelope(iv, ciphertext).encode())
    }

    @Test
    fun decodeRejectsMalformedEnvelopes() {
        val valid = WrappedKeyEnvelope(ByteArray(12), ByteArray(48)).encode()

        assertThrows(EnvelopeFormatException::class.java) { WrappedKeyEnvelope.decode(ByteArray(0)) }
        assertThrows(EnvelopeFormatException::class.java) { WrappedKeyEnvelope.decode(valid.copyOf(valid.size - 1)) }
        assertThrows(EnvelopeFormatException::class.java) { WrappedKeyEnvelope.decode(valid + byteArrayOf(0)) }

        val badMagic = valid.copyOf()
        badMagic[0] = 0
        assertThrows(EnvelopeFormatException::class.java) { WrappedKeyEnvelope.decode(badMagic) }

        val badVersion = valid.copyOf()
        badVersion[4] = 2
        assertThrows(EnvelopeFormatException::class.java) { WrappedKeyEnvelope.decode(badVersion) }

        val badIvLength = valid.copyOf()
        badIvLength[5] = 16
        assertThrows(EnvelopeFormatException::class.java) { WrappedKeyEnvelope.decode(badIvLength) }
    }

    @Test
    fun constructorRejectsWrongSizes() {
        assertThrows(IllegalArgumentException::class.java) { WrappedKeyEnvelope(ByteArray(11), ByteArray(48)) }
        assertThrows(IllegalArgumentException::class.java) { WrappedKeyEnvelope(ByteArray(13), ByteArray(48)) }
        assertThrows(IllegalArgumentException::class.java) { WrappedKeyEnvelope(ByteArray(12), ByteArray(47)) }
        assertThrows(IllegalArgumentException::class.java) { WrappedKeyEnvelope(ByteArray(12), ByteArray(49)) }
    }

    @Test
    fun constructorDefensivelyCopies() {
        val iv = ByteArray(12)
        val ciphertext = ByteArray(48)
        val envelope = WrappedKeyEnvelope(iv, ciphertext)
        iv.fill(0x7f.toByte())
        ciphertext.fill(0x7f.toByte())
        assertArrayEquals(ByteArray(12), envelope.iv)
        assertArrayEquals(ByteArray(48), envelope.ciphertext)
    }

    @Test
    fun associatedDataIsAsciiAndAFreshArrayEveryTime() {
        val first = WrappedKeyEnvelope.associatedData()
        val second = WrappedKeyEnvelope.associatedData()
        assertArrayEquals("pigy.master-key.v1".toByteArray(StandardCharsets.US_ASCII), first)
        assertArrayEquals(first, second)
        assertFalse(first === second)
    }

    private fun unhex(s: String): ByteArray {
        check(s.length % 2 == 0)
        return ByteArray(s.length / 2) { i ->
            s.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
