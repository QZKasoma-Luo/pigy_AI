package io.github.qzkasomaluo.pigyai.core.security.storage

import io.github.qzkasomaluo.pigyai.core.security.testing.FakeKeyEncryptionKey
import io.github.qzkasomaluo.pigyai.core.security.testing.InMemoryWrappedKeyStorage
import io.github.qzkasomaluo.pigyai.core.security.testing.RecordingVaultDataWiper
import io.github.qzkasomaluo.pigyai.core.security.vault.DefaultVault
import io.github.qzkasomaluo.pigyai.core.security.vault.VaultLockedException
import java.security.SecureRandom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * SessionStorage against the real DefaultVault with the M1-A fakes. The database driver is not
 * covered here: constructing it loads the SQLCipher native library, which does not exist on the
 * JVM; that path is exercised by the instrumented SqlCipherDatabaseTest.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionStorageTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private fun TestScope.newPair(): Pair<DefaultVault, SessionStorage> {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val vault = DefaultVault(
            keyEncryptionKey = kek,
            storage = storage,
            dataWiper = RecordingVaultDataWiper(),
            secureRandom = SecureRandom(),
            ioDispatcher = StandardTestDispatcher(testScheduler),
            scope = CoroutineScope(StandardTestDispatcher(testScheduler)),
        )
        return vault to SessionStorage(vault, VaultPaths(temporaryFolder.root))
    }

    private suspend fun TestScope.unlock(vault: DefaultVault) {
        vault.completeUnlock(vault.beginUnlock())
    }

    private fun assertVaultLocked(block: () -> Unit) {
        try {
            block()
            fail("Expected VaultLockedException")
        } catch (e: VaultLockedException) {
            // Expected.
        }
    }

    @Test
    fun lockedVaultHasNoFileStore() = runTest {
        val (vault, storage) = newPair()
        testScheduler.advanceUntilIdle()
        assertVaultLocked { storage.fileStore() }
    }

    @Test
    fun sameSessionReturnsTheSameInstance() = runTest {
        val (vault, storage) = newPair()
        vault.completeSetup(vault.beginSetup())
        assertSame(storage.fileStore(), storage.fileStore())
    }

    @Test
    fun lockingClosesTheFileStore() = runTest {
        val (vault, storage) = newPair()
        vault.completeSetup(vault.beginSetup())
        val store = storage.fileStore()
        vault.lock()
        testScheduler.advanceUntilIdle()
        assertVaultLocked { store.list() }
    }

    @Test
    fun aNewSessionGetsAFreshStoreThatReadsThePreviousSessionsFiles() = runTest {
        val (vault, storage) = newPair()
        vault.completeSetup(vault.beginSetup())
        val first = storage.fileStore()
        val expected = "written by the first session".toByteArray(Charsets.UTF_8)
        first.write("note") { it.write(expected) }

        vault.lock()
        testScheduler.advanceUntilIdle()
        unlock(vault)

        val second = storage.fileStore()
        assertNotSame(first, second)
        second.read("note") { stream -> assertArrayEquals(expected, stream.readBytes()) }
    }
}
