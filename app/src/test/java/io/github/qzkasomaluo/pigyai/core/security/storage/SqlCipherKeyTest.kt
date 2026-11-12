package io.github.qzkasomaluo.pigyai.core.security.storage

import io.github.qzkasomaluo.pigyai.core.security.crypto.SecretBytes
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class SqlCipherKeyTest {

    @Test
    fun allZeroKeyBecomesTheZeroHexLiteral() {
        val expected = ByteArray(SqlCipherKey.RAW_KEY_SPEC_SIZE_BYTES)
        expected[0] = 'x'.code.toByte()
        expected[1] = '\''.code.toByte()
        expected.fill('0'.code.toByte(), 2, 66)
        expected[66] = '\''.code.toByte()

        assertArrayEquals(expected, SqlCipherKey.rawKeySpec(SecretBytes(ByteArray(32))))
    }

    @Test
    fun knownKeyBecomesItsLowercaseHexLiteral() {
        val keyBytes = ByteArray(32) { it.toByte() } // 00 01 02 ... 1f
        val spec = SqlCipherKey.rawKeySpec(SecretBytes(keyBytes))

        assertEquals(67, spec.size)
        val expected =
            "x'000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f'".toByteArray(Charsets.US_ASCII)
        assertArrayEquals(expected, spec)
    }

    @Test
    fun specHasTheDocumentedLength() {
        val spec = SqlCipherKey.rawKeySpec(SecretBytes(ByteArray(32)))
        assertEquals(SqlCipherKey.RAW_KEY_SPEC_SIZE_BYTES, spec.size)
    }

    @Test
    fun keySizesOtherThan32BytesAreRejected() {
        for (size in listOf(0, 1, 31, 33, 64)) {
            try {
                SqlCipherKey.rawKeySpec(SecretBytes(ByteArray(size)))
                fail("Expected IllegalArgumentException for a $size-byte key")
            } catch (_: IllegalArgumentException) {
                // Expected.
            }
        }
    }
}
