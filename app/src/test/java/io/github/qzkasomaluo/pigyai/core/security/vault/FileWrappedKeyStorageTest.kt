package io.github.qzkasomaluo.pigyai.core.security.vault

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileWrappedKeyStorageTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun readReturnsNullWhenNothingIsStored() {
        val storage = FileWrappedKeyStorage(File(tmp.root, "master.key"))
        assertNull(storage.read())
    }

    @Test
    fun writeThenReadRoundTrips() {
        val storage = FileWrappedKeyStorage(File(tmp.root, "master.key"))
        val bytes = ByteArray(66) { (it * 5).toByte() }
        storage.write(bytes)
        assertArrayEquals(bytes, storage.read())
    }

    @Test
    fun overwriteReplacesThePreviousContent() {
        val storage = FileWrappedKeyStorage(File(tmp.root, "master.key"))
        storage.write(ByteArray(66) { 1 })
        val second = ByteArray(66) { 2 }
        storage.write(second)
        assertArrayEquals(second, storage.read())
    }

    @Test
    fun missingParentDirectoriesAreCreated() {
        val storage = FileWrappedKeyStorage(File(tmp.root, "nested/vault/master.key"))
        val bytes = ByteArray(66) { 7 }
        storage.write(bytes)
        assertArrayEquals(bytes, storage.read())
    }

    @Test
    fun writeLeavesNoTemporaryFile() {
        val storage = FileWrappedKeyStorage(File(tmp.root, "vault/master.key"))
        storage.write(ByteArray(66))
        assertFalse(File(tmp.root, "vault/master.key.tmp").exists())
    }

    @Test
    fun deleteRemovesTheFileAndIsIdempotent() {
        val storage = FileWrappedKeyStorage(File(tmp.root, "master.key"))
        storage.write(ByteArray(66))
        storage.delete()
        assertNull(storage.read())
        storage.delete()
        assertNull(storage.read())
    }

    @Test
    fun deleteAlsoRemovesAStrayTemporaryFile() {
        val stray = File(tmp.root, "master.key.tmp")
        stray.writeBytes(ByteArray(10))
        val storage = FileWrappedKeyStorage(File(tmp.root, "master.key"))
        storage.delete()
        assertFalse(stray.exists())
    }
}
