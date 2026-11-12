package io.github.qzkasomaluo.pigyai.core.security.crypto

import java.security.SecureRandom
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretBytesTest {

    @Test
    fun constructionCopiesTheSource() {
        val source = byteArrayOf(1, 2, 3, 4)
        val secret = SecretBytes(source)
        source.fill(0)
        secret.use { assertArrayEquals(byteArrayOf(1, 2, 3, 4), it) }
    }

    @Test
    fun destroyZeroesTheInternalArray() {
        val secret = SecretBytes(byteArrayOf(1, 2, 3))
        lateinit var internal: ByteArray
        secret.use { internal = it }
        secret.destroy()
        assertArrayEquals(ByteArray(3), internal)
    }

    @Test
    fun accessAfterDestroyThrows() {
        val secret = SecretBytes(byteArrayOf(1))
        secret.destroy()
        assertThrows(IllegalStateException::class.java) { secret.use { } }
        assertThrows(IllegalStateException::class.java) { secret.copyBytes() }
    }

    @Test
    fun repeatedDestroyIsSafe() {
        val secret = SecretBytes(byteArrayOf(1, 2, 3))
        secret.destroy()
        secret.destroy()
        assertTrue(secret.isDestroyed)
        assertEquals(3, secret.size)
    }

    @Test
    fun toStringNeverContainsTheContent() {
        val secret = SecretBytes("super-secret-material".toByteArray())
        assertEquals("SecretBytes(size=21)", secret.toString())
        assertFalse(secret.toString().contains("super-secret"))
    }

    @Test
    fun randomHasTheRequestedSizeAndDifferentResults() {
        val random = SecureRandom()
        val first = SecretBytes.random(32, random)
        val second = SecretBytes.random(32, random)
        assertEquals(32, first.size)
        assertEquals(32, second.size)
        assertFalse(first.isDestroyed)
        first.use { a -> second.use { b -> assertFalse(a.contentEquals(b)) } }
    }
}
