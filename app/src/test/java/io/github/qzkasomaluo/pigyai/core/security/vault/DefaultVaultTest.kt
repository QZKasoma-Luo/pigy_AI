package io.github.qzkasomaluo.pigyai.core.security.vault

import io.github.qzkasomaluo.pigyai.core.security.crypto.KeyPurpose
import io.github.qzkasomaluo.pigyai.core.security.crypto.WrappedKeyEnvelope
import io.github.qzkasomaluo.pigyai.core.security.keystore.DeviceNotSecureException
import io.github.qzkasomaluo.pigyai.core.security.testing.FakeKeyEncryptionKey
import io.github.qzkasomaluo.pigyai.core.security.testing.InMemoryWrappedKeyStorage
import io.github.qzkasomaluo.pigyai.core.security.testing.RecordingVaultDataWiper
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import javax.crypto.Cipher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultVaultTest {

    private fun TestScope.newVault(
        kek: FakeKeyEncryptionKey,
        storage: WrappedKeyStorage,
        wiper: RecordingVaultDataWiper,
    ): DefaultVault = DefaultVault(
        keyEncryptionKey = kek,
        storage = storage,
        dataWiper = wiper,
        secureRandom = SecureRandom(),
        ioDispatcher = StandardTestDispatcher(testScheduler),
        // A plain scope on the test scheduler, not backgroundScope: jobs launched from the
        // vault (initial read, teardown) must run when the scheduler advances.
        scope = CoroutineScope(StandardTestDispatcher(testScheduler)),
    )

    private suspend fun DefaultVault.setup() {
        completeSetup(beginSetup())
    }

    private fun DefaultVault.unlockedSession(): VaultSession =
        (state.value as VaultState.Unlocked).session

    private fun assertDatabaseKeysEqual(first: VaultSession, second: VaultSession) {
        first.key(KeyPurpose.Database).use { a ->
            second.key(KeyPurpose.Database).use { b -> assertArrayEquals(a, b) }
        }
    }

    // ---- Initial state ----------------------------------------------------

    @Test
    fun initialUninitializedStateWhenNothingIsStored() = runTest {
        val kek = FakeKeyEncryptionKey()
        val vault = newVault(kek, InMemoryWrappedKeyStorage(), RecordingVaultDataWiper())
        assertEquals(VaultState.Loading, vault.state.value)
        testScheduler.advanceUntilIdle()
        assertEquals(VaultState.Uninitialized, vault.state.value)
    }

    @Test
    fun initialLockedStateWhenEnvelopeAndKeyExist() = runTest {
        val kek = FakeKeyEncryptionKey()
        kek.create()
        val storage = InMemoryWrappedKeyStorage()
        storage.write(WrappedKeyEnvelope(ByteArray(12), ByteArray(48)).encode())
        val vault = newVault(kek, storage, RecordingVaultDataWiper())
        testScheduler.advanceUntilIdle()
        assertEquals(VaultState.Locked, vault.state.value)
    }

    @Test
    fun initialInvalidatedStateWhenTheKeyIsMissing() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        storage.write(WrappedKeyEnvelope(ByteArray(12), ByteArray(48)).encode())
        val vault = newVault(kek, storage, RecordingVaultDataWiper())
        testScheduler.advanceUntilIdle()
        assertEquals(VaultState.Invalidated, vault.state.value)
    }

    @Test
    fun initialInvalidatedStateWhenTheEnvelopeIsMalformed() = runTest {
        val kek = FakeKeyEncryptionKey()
        kek.create()
        val storage = InMemoryWrappedKeyStorage()
        storage.write(ByteArray(10))
        val vault = newVault(kek, storage, RecordingVaultDataWiper())
        testScheduler.advanceUntilIdle()
        assertEquals(VaultState.Invalidated, vault.state.value)
    }

    @Test
    fun initialLockedStateWhenTheStorageReadFails() = runTest {
        val kek = FakeKeyEncryptionKey()
        kek.create()
        val storage = InMemoryWrappedKeyStorage()
        storage.failNextRead = true
        val vault = newVault(kek, storage, RecordingVaultDataWiper())
        testScheduler.advanceUntilIdle()
        assertEquals(VaultState.Locked, vault.state.value)
    }

    @Test
    fun initialLockedStateWhenKeyExistenceCheckFails() = runTest {
        val kek = FakeKeyEncryptionKey()
        kek.create()
        val storage = InMemoryWrappedKeyStorage()
        storage.write(WrappedKeyEnvelope(ByteArray(12), ByteArray(48)).encode())
        kek.failNextExists = true
        val vault = newVault(kek, storage, RecordingVaultDataWiper())
        testScheduler.advanceUntilIdle()
        assertEquals(VaultState.Locked, vault.state.value)
    }

    // ---- Setup ------------------------------------------------------------

    @Test
    fun setupCreatesAValidEnvelopeAndUnlocks() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val vault = newVault(kek, storage, RecordingVaultDataWiper())
        vault.setup()
        assertTrue(vault.state.value is VaultState.Unlocked)
        val stored = storage.read()!!
        assertEquals(66, stored.size)
        assertArrayEquals("PGMK".toByteArray(StandardCharsets.US_ASCII), stored.copyOfRange(0, 4))
    }

    @Test
    fun setupFailsWhenTheDeviceHasNoSecureLock() = runTest {
        val kek = FakeKeyEncryptionKey()
        kek.noSecureLock = true
        val vault = newVault(kek, InMemoryWrappedKeyStorage(), RecordingVaultDataWiper())
        assertThrowsSuspend(DeviceNotSecureException::class.java) { vault.beginSetup() }
        assertEquals(VaultState.Uninitialized, vault.state.value)
    }

    @Test
    fun failedWritesLeaveTheVaultUninitializedAndClean() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val vault = newVault(kek, storage, RecordingVaultDataWiper())
        val cipher = vault.beginSetup()
        assertTrue(kek.exists())
        storage.failNextWrite = true
        assertThrowsSuspend(VaultOperationException::class.java) { vault.completeSetup(cipher) }
        assertEquals(VaultState.Uninitialized, vault.state.value)
        assertNull(storage.read())
        assertFalse(kek.exists())
    }

    @Test
    fun cleanupStillDeletesTheKeyWhenStorageDeleteFails() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val vault = newVault(kek, storage, RecordingVaultDataWiper())
        val cipher = vault.beginSetup()
        assertTrue(kek.exists())
        storage.failNextWrite = true
        storage.failNextDelete = true
        assertThrowsSuspend(VaultOperationException::class.java) { vault.completeSetup(cipher) }
        assertEquals(VaultState.Uninitialized, vault.state.value)
        assertFalse(kek.exists()) // keyEncryptionKey.delete() ran despite the storage.delete() failure
    }

    @Test
    fun cancelledCallerDuringCompleteSetupStillFinishesTheSetup() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val vault = newVault(kek, storage, RecordingVaultDataWiper())
        val cipher = vault.beginSetup()
        val setup = async { vault.completeSetup(cipher) }
        storage.beforeWrite = { setup.cancel() }
        assertThrowsSuspend(CancellationException::class.java) { setup.await() }
        // The operation ran to completion despite the cancellation.
        assertTrue(vault.state.value is VaultState.Unlocked)
        assertEquals(66, storage.read()!!.size)
    }

    // ---- Lock and unlock --------------------------------------------------

    @Test
    fun lockAndUnlockRestoresTheSameKey() = runTest {
        val kek = FakeKeyEncryptionKey()
        val vault = newVault(kek, InMemoryWrappedKeyStorage(), RecordingVaultDataWiper())
        vault.setup()
        val firstSession = vault.unlockedSession()
        val firstKeyBytes = firstSession.key(KeyPurpose.Database).use { it.copyOf() }
        vault.lock()
        assertEquals(VaultState.Locked, vault.state.value)
        vault.completeUnlock(vault.beginUnlock())
        vault.unlockedSession().key(KeyPurpose.Database).use { assertArrayEquals(firstKeyBytes, it) }
    }

    @Test
    fun aNewInstanceReadsTheSameVault() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val wiper = RecordingVaultDataWiper()
        val firstVault = newVault(kek, storage, wiper)
        firstVault.setup()
        val firstSession = firstVault.unlockedSession()

        val secondVault = newVault(kek, storage, wiper)
        testScheduler.advanceUntilIdle()
        assertEquals(VaultState.Locked, secondVault.state.value)
        secondVault.completeUnlock(secondVault.beginUnlock())
        assertDatabaseKeysEqual(firstSession, secondVault.unlockedSession())
    }

    @Test
    fun lockClosesTheSessionAndItsResources() = runTest {
        val kek = FakeKeyEncryptionKey()
        val vault = newVault(kek, InMemoryWrappedKeyStorage(), RecordingVaultDataWiper())
        vault.setup()
        val session = vault.unlockedSession()
        val key = session.key(KeyPurpose.Database)
        var closed = false
        session.resource(ResourceKey<AutoCloseable>("r")) { AutoCloseable { closed = true } }
        vault.lock()
        testScheduler.advanceUntilIdle()
        assertEquals(VaultState.Locked, vault.state.value)
        assertFalse(session.isOpen)
        assertTrue(key.isDestroyed)
        assertTrue(closed)
    }

    @Test
    fun lockFlipsTheStateSynchronouslyAndTearsDownLater() = runTest {
        val kek = FakeKeyEncryptionKey()
        val vault = newVault(kek, InMemoryWrappedKeyStorage(), RecordingVaultDataWiper())
        vault.setup()
        val session = vault.unlockedSession()
        val key = session.key(KeyPurpose.Database)
        var closed = false
        session.resource(ResourceKey<AutoCloseable>("r")) { AutoCloseable { closed = true } }

        vault.lock()
        // The scheduler has not advanced: the state flipped at once, the teardown has not run.
        assertEquals(VaultState.Locked, vault.state.value)
        assertTrue(session.isOpen)
        assertFalse(closed)
        assertFalse(key.isDestroyed)

        testScheduler.advanceUntilIdle()
        assertFalse(session.isOpen)
        assertTrue(closed)
        assertTrue(key.isDestroyed)
    }

    @Test
    fun unlockWaitsForThePendingTeardown() = runTest {
        val kek = FakeKeyEncryptionKey()
        val vault = newVault(kek, InMemoryWrappedKeyStorage(), RecordingVaultDataWiper())
        vault.setup()
        val session = vault.unlockedSession()
        val key = session.key(KeyPurpose.Database)
        val firstKeyBytes = key.use { it.copyOf() }
        var closed = false
        session.resource(ResourceKey<AutoCloseable>("r")) { AutoCloseable { closed = true } }

        vault.lock()
        val cipher = vault.beginUnlock()
        // beginUnlock only returned after the previous session was fully closed.
        assertFalse(session.isOpen)
        assertTrue(closed)
        assertTrue(key.isDestroyed)

        vault.completeUnlock(cipher)
        assertTrue(vault.state.value is VaultState.Unlocked)
        vault.unlockedSession().key(KeyPurpose.Database).use { assertArrayEquals(firstKeyBytes, it) }
    }

    // ---- Failure paths ----------------------------------------------------

    @Test
    fun tamperedCiphertextInvalidatesTheVault() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val vault = newVault(kek, storage, RecordingVaultDataWiper())
        vault.setup()
        vault.lock()
        testScheduler.advanceUntilIdle()

        val stored = storage.read()!!
        stored[stored.size - 1] = (stored[stored.size - 1] + 1).toByte()
        storage.write(stored)

        val cipher = vault.beginUnlock()
        assertThrowsSuspend(VaultInvalidatedException::class.java) { vault.completeUnlock(cipher) }
        assertEquals(VaultState.Invalidated, vault.state.value)
    }

    @Test
    fun readFailureDuringUnlockKeepsTheVaultLocked() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val vault = newVault(kek, storage, RecordingVaultDataWiper())
        vault.setup()
        vault.lock()
        testScheduler.advanceUntilIdle()

        storage.failNextRead = true
        assertThrowsSuspend(VaultOperationException::class.java) { vault.beginUnlock() }
        assertEquals(VaultState.Locked, vault.state.value)

        // Once the storage works again, the same envelope unlocks normally.
        vault.completeUnlock(vault.beginUnlock())
        assertTrue(vault.state.value is VaultState.Unlocked)
    }

    @Test
    fun cancelledCallerDuringBeginUnlockKeepsTheVaultLocked() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val vault = newVault(kek, storage, RecordingVaultDataWiper())
        vault.setup()
        vault.lock()
        testScheduler.advanceUntilIdle()

        // The caller is cancelled while the envelope is being read. That must never look like
        // a lost vault: Invalidated would offer the user a destructive reset.
        val unlock = async { vault.beginUnlock() }
        storage.beforeRead = { unlock.cancel() }
        assertThrowsSuspend(CancellationException::class.java) { unlock.await() }
        assertEquals(VaultState.Locked, vault.state.value)

        storage.beforeRead = null
        vault.completeUnlock(vault.beginUnlock())
        assertTrue(vault.state.value is VaultState.Unlocked)
    }

    @Test
    fun invalidatedKeyInvalidatesTheVaultOnUnlock() = runTest {
        val kek = FakeKeyEncryptionKey()
        val vault = newVault(kek, InMemoryWrappedKeyStorage(), RecordingVaultDataWiper())
        vault.setup()
        vault.lock()
        testScheduler.advanceUntilIdle()

        kek.invalidate()
        assertThrowsSuspend(VaultInvalidatedException::class.java) { vault.beginUnlock() }
        assertEquals(VaultState.Invalidated, vault.state.value)
        assertThrowsSuspend(VaultInvalidatedException::class.java) { vault.beginUnlock() }
        assertEquals(VaultState.Invalidated, vault.state.value)
    }

    @Test
    fun uninitializedCipherKeepsTheVaultLockedAndReUnlockWorks() = runTest {
        val kek = FakeKeyEncryptionKey()
        val vault = newVault(kek, InMemoryWrappedKeyStorage(), RecordingVaultDataWiper())
        vault.setup()
        vault.lock()
        testScheduler.advanceUntilIdle()

        vault.beginUnlock()
        val badCipher = Cipher.getInstance("AES/GCM/NoPadding")
        assertThrowsSuspend(VaultOperationException::class.java) { vault.completeUnlock(badCipher) }
        assertEquals(VaultState.Locked, vault.state.value)

        vault.completeUnlock(vault.beginUnlock())
        assertTrue(vault.state.value is VaultState.Unlocked)
    }

    @Test
    fun wrongStateCallsAreRejected() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val vault = newVault(kek, storage, RecordingVaultDataWiper())
        testScheduler.advanceUntilIdle()

        // Uninitialized: unlock calls are rejected.
        assertThrowsSuspend(VaultStateException::class.java) { vault.beginUnlock() }
        assertThrowsSuspend(VaultStateException::class.java) {
            vault.completeUnlock(Cipher.getInstance("AES/GCM/NoPadding"))
        }

        vault.setup()
        // Unlocked: setup, unlock and a second complete are rejected.
        assertThrowsSuspend(VaultStateException::class.java) { vault.beginSetup() }
        assertThrowsSuspend(VaultStateException::class.java) { vault.beginUnlock() }
        assertThrowsSuspend(VaultStateException::class.java) {
            vault.completeUnlock(Cipher.getInstance("AES/GCM/NoPadding"))
        }

        vault.lock()
        testScheduler.advanceUntilIdle()
        // Locked: setup is rejected; completeUnlock without beginUnlock is rejected.
        assertThrowsSuspend(VaultStateException::class.java) { vault.beginSetup() }
        assertThrowsSuspend(VaultStateException::class.java) {
            vault.completeUnlock(Cipher.getInstance("AES/GCM/NoPadding"))
        }
    }

    @Test
    fun lockIsANoOpInNonUnlockedStates() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val vault = newVault(kek, storage, RecordingVaultDataWiper())
        testScheduler.advanceUntilIdle()

        vault.lock()
        assertEquals(VaultState.Uninitialized, vault.state.value)

        vault.setup()
        vault.lock()
        testScheduler.advanceUntilIdle()
        vault.lock()
        assertEquals(VaultState.Locked, vault.state.value)

        val stored = storage.read()!!
        stored[stored.size - 1] = (stored[stored.size - 1] + 1).toByte()
        storage.write(stored)
        val cipher = vault.beginUnlock()
        assertThrowsSuspend(VaultInvalidatedException::class.java) { vault.completeUnlock(cipher) }
        assertEquals(VaultState.Invalidated, vault.state.value)
        vault.lock()
        assertEquals(VaultState.Invalidated, vault.state.value)
    }

    // ---- Reset ------------------------------------------------------------

    @Test
    fun resetFromUnlockedWipesEverythingAndAllowsAFreshSetup() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val wiper = RecordingVaultDataWiper()
        val vault = newVault(kek, storage, wiper)
        vault.setup()
        val session = vault.unlockedSession()
        val oldKeyBytes = session.key(KeyPurpose.Database).use { it.copyOf() }
        var closed = false
        session.resource(ResourceKey<AutoCloseable>("r")) { AutoCloseable { closed = true } }

        vault.reset()
        assertEquals(VaultState.Uninitialized, vault.state.value)
        assertNull(storage.read())
        assertFalse(kek.exists())
        assertEquals(1, wiper.wipeCount)
        assertFalse(session.isOpen)
        assertTrue(closed)

        vault.setup()
        assertTrue(vault.state.value is VaultState.Unlocked)
        vault.unlockedSession().key(KeyPurpose.Database).use { assertFalse(it.contentEquals(oldKeyBytes)) }
    }

    @Test
    fun resetFromInvalidatedRecoversToUninitialized() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val wiper = RecordingVaultDataWiper()
        val vault = newVault(kek, storage, wiper)
        vault.setup()
        vault.lock()
        testScheduler.advanceUntilIdle()
        kek.invalidate()
        assertThrowsSuspend(VaultInvalidatedException::class.java) { vault.beginUnlock() }
        assertEquals(VaultState.Invalidated, vault.state.value)

        vault.reset()
        assertEquals(VaultState.Uninitialized, vault.state.value)
        assertNull(storage.read())
        assertFalse(kek.exists())
        assertEquals(1, wiper.wipeCount)
    }

    @Test
    fun resetStillCleansUpWhenTheWiperFails() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val wiper = RecordingVaultDataWiper()
        val vault = newVault(kek, storage, wiper)
        vault.setup()
        wiper.failNextWipe = true

        assertThrowsSuspend(VaultOperationException::class.java) { vault.reset() }
        assertEquals(VaultState.Uninitialized, vault.state.value)
        assertNull(storage.read())
        assertFalse(kek.exists())
    }

    @Test
    fun resetStillWipesTheRestWhenTheKeyDeletionFails() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val wiper = RecordingVaultDataWiper()
        val vault = newVault(kek, storage, wiper)
        vault.setup()
        kek.failNextDelete = true

        assertThrowsSuspend(VaultOperationException::class.java) { vault.reset() }
        assertEquals(VaultState.Uninitialized, vault.state.value)
        assertNull(storage.read()) // storage.delete() ran
        assertEquals(1, wiper.wipeCount) // dataWiper.wipe() ran
    }

    // ---- Helpers ----------------------------------------------------------

    private suspend fun assertThrowsSuspend(expected: Class<out Exception>, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            if (expected.isInstance(e)) return
            throw e
        }
        fail("Expected an exception of type ${expected.simpleName}")
    }
}
