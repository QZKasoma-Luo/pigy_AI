package io.github.qzkasomaluo.pigyai.core.security.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class KeyDerivationTest {

    @Test
    fun rfc5869TestCase1() {
        val ikm = ByteArray(22) { 0x0b }
        val salt = unhex("000102030405060708090a0b0c")
        val info = unhex("f0f1f2f3f4f5f6f7f8f9")
        val expected = unhex(
            "3cb25f25faacd57a90434f64d0362f2a" +
                "2d2d0a90cf1a5a4c5db02d56ecc4c5bf" +
                "34007208d5b887185865",
        )
        assertArrayEquals(expected, KeyDerivation.hkdfSha256(ikm, salt, info, 42))
    }

    @Test
    fun rfc5869TestCase3() {
        val ikm = ByteArray(22) { 0x0b }
        val expected = unhex(
            "8da4e775a563c18f715f802a063c5a31" +
                "b8a11f5c5ee1879ec3454e5f3c738d2d" +
                "9d201395faa4b61a96c8",
        )
        assertArrayEquals(expected, KeyDerivation.hkdfSha256(ikm, ByteArray(0), ByteArray(0), 42))
    }

    @Test
    fun databaseKeyGolden() {
        val master = SecretBytes(ByteArray(32) { it.toByte() })
        val expected = unhex("d92845640df86eae0f2deb03c91cacbd29b9c0c29aceae568c2f052368998cdc")
        val derived = KeyDerivation.derive(master, KeyPurpose.Database)
        try {
            derived.use { assertArrayEquals(expected, it) }
        } finally {
            derived.destroy()
        }
    }

    @Test
    fun filesKeyGolden() {
        val master = SecretBytes(ByteArray(32) { it.toByte() })
        val expected = unhex("062c32f3e74f3494918e817a9e03e838e6508693555931380dd19562e0adf8a5")
        val derived = KeyDerivation.derive(master, KeyPurpose.Files)
        try {
            derived.use { assertArrayEquals(expected, it) }
        } finally {
            derived.destroy()
        }
    }

    @Test
    fun deriveDoesNotDestroyTheMaster() {
        val master = SecretBytes(ByteArray(32) { it.toByte() })
        val derived = KeyDerivation.derive(master, KeyPurpose.Database)
        derived.destroy()
        assertFalse(master.isDestroyed)
        master.destroy()
    }

    private fun unhex(s: String): ByteArray {
        check(s.length % 2 == 0)
        return ByteArray(s.length / 2) { i ->
            s.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
