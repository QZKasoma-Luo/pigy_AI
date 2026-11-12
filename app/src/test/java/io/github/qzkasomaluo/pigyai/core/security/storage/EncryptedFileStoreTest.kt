package io.github.qzkasomaluo.pigyai.core.security.storage

import io.github.qzkasomaluo.pigyai.core.security.crypto.SecretBytes
import io.github.qzkasomaluo.pigyai.core.security.vault.VaultLockedException
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EncryptedFileStoreTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val random = SecureRandom()

    private fun newStore(): EncryptedFileStore =
        EncryptedFileStore(temporaryFolder.root, SecretBytes.random(32, random))

    private fun marker(): ByteArray = "PIGY-PLAINTEXT-MARKER-0123456789".toByteArray(StandardCharsets.UTF_8)

    private fun content(size: Int): ByteArray = ByteArray(size) { i -> (i % 251).toByte() }

    private fun File.contains(bytes: ByteArray): Boolean {
        val haystack = readBytes()
        if (bytes.isEmpty()) return false
        outer@ for (start in 0..haystack.size - bytes.size) {
            for (i in bytes.indices) {
                if (haystack[start + i] != bytes[i]) continue@outer
            }
            return true
        }
        return false
    }

    private fun EncryptedFileStore.writeBytes(name: String, bytes: ByteArray) =
        write(name) { it.write(bytes) }

    private fun EncryptedFileStore.readBytes(name: String): ByteArray =
        read(name) { it.readBytes() }

    // ---- Round trips ------------------------------------------------------

    @Test
    fun roundTripsContentOfVariousSizes() {
        for (size in listOf(0, 1, 4080, 4081, 100000)) {
            val store = newStore()
            val expected = content(size)
            store.writeBytes("blob-$size", expected)
            store.read("blob-$size") { stream ->
                assertArrayEquals(expected, stream.readBytes())
            }
        }
    }

    @Test
    fun diskFilesContainNoPlaintextMarker() {
        val store = newStore()
        store.writeBytes("marked", marker())
        store.writeBytes("marked2", content(100000) + marker())
        assertFalse(File(temporaryFolder.root, "marked").contains(marker()))
        assertFalse(File(temporaryFolder.root, "marked2").contains(marker()))
    }

    // ---- Tampering --------------------------------------------------------

    @Test
    fun flippedByteFailsTheRead() {
        val store = newStore()
        store.writeBytes("f", content(10000))
        val file = File(temporaryFolder.root, "f")
        val bytes = file.readBytes()
        bytes[bytes.size / 2] = (bytes[bytes.size / 2] + 1).toByte()
        file.writeBytes(bytes)
        assertReadFails(store, "f")
    }

    @Test
    fun truncationFailsTheRead() {
        val store = newStore()
        val expected = content(10000)
        store.writeBytes("f", expected)
        val file = File(temporaryFolder.root, "f")
        file.writeBytes(file.readBytes().copyOf(file.readBytes().size - 10))
        assertReadFails(store, "f")
    }

    @Test
    fun wrongKeyFailsTheRead() {
        val store = newStore()
        store.writeBytes("f", content(1000))
        val otherStore = newStore()
        assertReadFails(otherStore, "f")
    }

    @Test
    fun ciphertextMovedToAnotherValidNameFailsTheRead() {
        val store = newStore()
        store.writeBytes("original", content(1000))
        File(temporaryFolder.root, "original").renameTo(File(temporaryFolder.root, "renamed"))
        assertReadFails(store, "renamed")
    }

    private fun assertReadFails(store: EncryptedFileStore, name: String) {
        try {
            store.read(name) { it.readBytes() }
            fail("Expected an IOException")
        } catch (e: IOException) {
            // Expected: Tink authenticates every segment and the name (associated data).
        }
    }

    // ---- Write failure leaves the previous content ------------------------

    @Test
    fun failingBlockKeepsTheOldContentAndLeavesNoTempFile() {
        val store = newStore()
        store.writeBytes("f", content(100))
        try {
            store.write("f") {
                it.write(content(50))
                throw IOException("injected failure")
            }
            fail("Expected an IOException")
        } catch (e: IOException) {
            assertEquals("injected failure", e.message)
        }
        assertArrayEquals(content(100), store.readBytes("f"))
        assertEquals(listOf("f"), store.list())
    }

    // ---- Names ------------------------------------------------------------

    @Test
    fun illegalNamesAreRejected() {
        val store = newStore()
        for (name in listOf("", "../x", "a/b", ".hidden", "x.tmp", "a".repeat(129))) {
            try {
                store.write(name) { }
                fail("Expected IllegalArgumentException for <$name>")
            } catch (_: IllegalArgumentException) {
                // Expected.
            }
            try {
                store.read(name) { }
                fail("Expected IllegalArgumentException for <$name>")
            } catch (_: IllegalArgumentException) {
                // Expected.
            }
        }
        assertEquals(emptyList<String>(), store.list())
    }

    @Test
    fun legalNamesAreAccepted() {
        val store = newStore()
        for (name in listOf("a", "A0._-b", "x".repeat(128), "x.tmp2")) {
            store.writeBytes(name, content(1))
        }
        assertEquals(listOf("A0._-b", "a", "x.tmp2", "x".repeat(128)), store.list())
    }

    // ---- exists / delete / list ------------------------------------------

    @Test
    fun existsDeleteAndList() {
        val store = newStore()
        assertFalse(store.exists("a"))
        assertFalse(store.delete("a"))
        store.writeBytes("a", content(10))
        store.writeBytes("b", content(20))
        assertTrue(store.exists("a"))
        assertEquals(listOf("a", "b"), store.list())
        assertTrue(store.delete("a"))
        assertFalse(store.exists("a"))
        assertEquals(listOf("b"), store.list())
    }

    @Test
    fun readOfMissingFileThrowsFileNotFound() {
        val store = newStore()
        try {
            store.read("nope") { }
            fail("Expected FileNotFoundException")
        } catch (_: java.io.FileNotFoundException) {
            // Expected.
        }
    }

    // ---- Close ------------------------------------------------------------

    @Test
    fun closedStoreRejectsEveryCall() {
        val store = newStore()
        store.writeBytes("f", content(10))
        store.close()
        assertThrowsVaultLocked { store.write("f") { } }
        assertThrowsVaultLocked { store.read("f") { } }
        assertThrowsVaultLocked { store.exists("f") }
        assertThrowsVaultLocked { store.delete("f") }
        assertThrowsVaultLocked { store.list() }
    }

    private fun assertThrowsVaultLocked(block: () -> Unit) {
        try {
            block()
            fail("Expected VaultLockedException")
        } catch (e: VaultLockedException) {
            // Expected.
        }
    }

    // Small sanity: a fresh store must not be confused with another store's instance identity.
    @Test
    fun storesAreIndependentInstances() {
        assertNotSame(newStore(), newStore())
    }
}
