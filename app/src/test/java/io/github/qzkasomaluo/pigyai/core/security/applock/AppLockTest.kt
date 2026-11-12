package io.github.qzkasomaluo.pigyai.core.security.applock

import io.github.qzkasomaluo.pigyai.core.security.auth.AuthPurpose
import io.github.qzkasomaluo.pigyai.core.security.auth.AuthorizationResult
import io.github.qzkasomaluo.pigyai.core.security.crypto.WrappedKeyEnvelope
import io.github.qzkasomaluo.pigyai.core.security.testing.FakeKeyEncryptionKey
import io.github.qzkasomaluo.pigyai.core.security.testing.FakeUserAuthorizer
import io.github.qzkasomaluo.pigyai.core.security.testing.InMemoryWrappedKeyStorage
import io.github.qzkasomaluo.pigyai.core.security.testing.RecordingVaultDataWiper
import io.github.qzkasomaluo.pigyai.core.security.vault.DefaultVault
import io.github.qzkasomaluo.pigyai.core.security.vault.VaultState
import io.github.qzkasomaluo.pigyai.core.security.vault.WrappedKeyStorage
import java.security.SecureRandom
import javax.crypto.Cipher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppLockTest {

    private fun TestScope.newAppLock(
        kek: FakeKeyEncryptionKey,
        storage: WrappedKeyStorage,
        wiper: RecordingVaultDataWiper,
        authorizer: FakeUserAuthorizer,
    ): AppLock {
        val vault = DefaultVault(
            keyEncryptionKey = kek,
            storage = storage,
            dataWiper = wiper,
            secureRandom = SecureRandom(),
            ioDispatcher = StandardTestDispatcher(testScheduler),
            // A plain scope on the test scheduler, not backgroundScope: jobs launched from the
            // vault (initial read, teardown) must run when the scheduler advances.
            scope = CoroutineScope(StandardTestDispatcher(testScheduler)),
        )
        return AppLock(vault, authorizer)
    }

    private suspend fun AppLock.setUpSuccessfully(authorizer: FakeUserAuthorizer) {
        authorizer.enqueueAuthorizedWithReceivedCipher()
        assertEquals(AppLockResult.Success, setUp())
    }

    private suspend fun TestScope.setupUnlockedAppLock(
        kek: FakeKeyEncryptionKey,
        storage: InMemoryWrappedKeyStorage,
        wiper: RecordingVaultDataWiper,
        authorizer: FakeUserAuthorizer,
    ): AppLock {
        val appLock = newAppLock(kek, storage, wiper, authorizer)
        appLock.setUpSuccessfully(authorizer)
        return appLock
    }

    // ---- setUp, row by row ------------------------------------------------

    @Test
    fun setUpReportsDeviceNotSecureWhenTheDeviceHasNoScreenLock() = runTest {
        val kek = FakeKeyEncryptionKey()
        kek.noSecureLock = true
        val storage = InMemoryWrappedKeyStorage()
        val authorizer = FakeUserAuthorizer()
        val appLock = newAppLock(kek, storage, RecordingVaultDataWiper(), authorizer)

        assertEquals(AppLockResult.DeviceNotSecure, appLock.setUp())
        assertEquals(VaultState.Uninitialized, appLock.state.value)
        assertEquals(0, authorizer.callCount)
    }

    @Test
    fun setUpReportsFailedWhenBeginSetupFailsForAnotherReason() = runTest {
        val kek = FakeKeyEncryptionKey()
        kek.create()
        val storage = InMemoryWrappedKeyStorage()
        // An existing envelope makes the initial state Locked, where beginSetup is rejected.
        storage.write(WrappedKeyEnvelope(ByteArray(12), ByteArray(48)).encode())
        val appLock = newAppLock(kek, storage, RecordingVaultDataWiper(), FakeUserAuthorizer())
        testScheduler.advanceUntilIdle()

        assertEquals(AppLockResult.Failed(null), appLock.setUp())
        assertEquals(VaultState.Locked, appLock.state.value)
    }

    @Test
    fun setUpReportsCancelledWhenTheUserBacksOut() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val authorizer = FakeUserAuthorizer()
        val appLock = newAppLock(kek, storage, RecordingVaultDataWiper(), authorizer)
        authorizer.enqueue(AuthorizationResult.Cancelled)

        assertEquals(AppLockResult.Cancelled, appLock.setUp())
        assertEquals(VaultState.Uninitialized, appLock.state.value)
    }

    @Test
    fun setUpReportsFailedWithTheSystemMessage() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val authorizer = FakeUserAuthorizer()
        val appLock = newAppLock(kek, storage, RecordingVaultDataWiper(), authorizer)
        authorizer.enqueue(AuthorizationResult.Failed(7, "No space left"))

        assertEquals(AppLockResult.Failed("No space left"), appLock.setUp())
        assertEquals(VaultState.Uninitialized, appLock.state.value)
    }

    @Test
    fun setUpReportsFailedWithoutMessageWhenTheSystemMessageIsEmpty() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val authorizer = FakeUserAuthorizer()
        val appLock = newAppLock(kek, storage, RecordingVaultDataWiper(), authorizer)
        authorizer.enqueue(AuthorizationResult.Failed(8, ""))

        assertEquals(AppLockResult.Failed(null), appLock.setUp())
        assertEquals(VaultState.Uninitialized, appLock.state.value)
    }

    @Test
    fun setUpSucceedsWhenTheAuthorisationCompletes() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val authorizer = FakeUserAuthorizer()
        val appLock = newAppLock(kek, storage, RecordingVaultDataWiper(), authorizer)
        authorizer.enqueueAuthorizedWithReceivedCipher()

        assertEquals(AppLockResult.Success, appLock.setUp())
        assertTrue(appLock.state.value is VaultState.Unlocked)
    }

    @Test
    fun setUpReportsFailedWhenCompleteSetupThrows() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val authorizer = FakeUserAuthorizer()
        val appLock = newAppLock(kek, storage, RecordingVaultDataWiper(), authorizer)
        authorizer.enqueueAuthorizedWithReceivedCipher()
        storage.failNextWrite = true

        assertEquals(AppLockResult.Failed(null), appLock.setUp())
        assertEquals(VaultState.Uninitialized, appLock.state.value)
    }

    // ---- unlock, row by row ------------------------------------------------

    @Test
    fun unlockReportsInvalidatedWhenTheKeyIsInvalidated() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val wiper = RecordingVaultDataWiper()
        val authorizer = FakeUserAuthorizer()
        val appLock = setupUnlockedAppLock(kek, storage, wiper, authorizer)
        appLock.lock()
        testScheduler.advanceUntilIdle()
        kek.invalidate()

        assertEquals(AppLockResult.Invalidated, appLock.unlock())
        assertEquals(VaultState.Invalidated, appLock.state.value)
    }

    @Test
    fun unlockReportsSuccessWhenTheVaultIsAlreadyUnlocked() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val authorizer = FakeUserAuthorizer()
        val appLock = setupUnlockedAppLock(kek, storage, RecordingVaultDataWiper(), authorizer)

        assertEquals(AppLockResult.Success, appLock.unlock())
        assertTrue(appLock.state.value is VaultState.Unlocked)
        assertEquals(1, authorizer.callCount) // no additional authorisation: only the setUp call
    }

    @Test
    fun unlockReportsFailedWhenBeginUnlockFailsForAnotherReason() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val wiper = RecordingVaultDataWiper()
        val authorizer = FakeUserAuthorizer()
        val appLock = setupUnlockedAppLock(kek, storage, wiper, authorizer)
        appLock.lock()
        testScheduler.advanceUntilIdle()
        storage.failNextRead = true

        assertEquals(AppLockResult.Failed(null), appLock.unlock())
        assertEquals(VaultState.Locked, appLock.state.value)
    }

    @Test
    fun unlockReportsCancelledWhenTheUserBacksOut() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val wiper = RecordingVaultDataWiper()
        val authorizer = FakeUserAuthorizer()
        val appLock = setupUnlockedAppLock(kek, storage, wiper, authorizer)
        appLock.lock()
        testScheduler.advanceUntilIdle()
        authorizer.enqueue(AuthorizationResult.Cancelled)

        assertEquals(AppLockResult.Cancelled, appLock.unlock())
        assertEquals(VaultState.Locked, appLock.state.value)
    }

    @Test
    fun unlockReportsFailedWithTheSystemMessage() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val wiper = RecordingVaultDataWiper()
        val authorizer = FakeUserAuthorizer()
        val appLock = setupUnlockedAppLock(kek, storage, wiper, authorizer)
        appLock.lock()
        testScheduler.advanceUntilIdle()
        authorizer.enqueue(AuthorizationResult.Failed(1, "Hardware unavailable"))

        assertEquals(AppLockResult.Failed("Hardware unavailable"), appLock.unlock())
        assertEquals(VaultState.Locked, appLock.state.value)
    }

    @Test
    fun unlockSucceedsWhenTheAuthorisationCompletes() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val wiper = RecordingVaultDataWiper()
        val authorizer = FakeUserAuthorizer()
        val appLock = setupUnlockedAppLock(kek, storage, wiper, authorizer)
        appLock.lock()
        testScheduler.advanceUntilIdle()
        authorizer.enqueueAuthorizedWithReceivedCipher()

        assertEquals(AppLockResult.Success, appLock.unlock())
        assertTrue(appLock.state.value is VaultState.Unlocked)
    }

    @Test
    fun unlockReportsInvalidatedWhenCompleteUnlockDetectsTampering() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val wiper = RecordingVaultDataWiper()
        val authorizer = FakeUserAuthorizer()
        val appLock = setupUnlockedAppLock(kek, storage, wiper, authorizer)
        appLock.lock()
        testScheduler.advanceUntilIdle()
        val stored = storage.read()!!
        stored[stored.size - 1] = (stored[stored.size - 1] + 1).toByte()
        storage.write(stored)
        authorizer.enqueueAuthorizedWithReceivedCipher()

        assertEquals(AppLockResult.Invalidated, appLock.unlock())
        assertEquals(VaultState.Invalidated, appLock.state.value)
    }

    @Test
    fun unlockReportsFailedWhenCompleteUnlockThrows() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val wiper = RecordingVaultDataWiper()
        val authorizer = FakeUserAuthorizer()
        val appLock = setupUnlockedAppLock(kek, storage, wiper, authorizer)
        appLock.lock()
        testScheduler.advanceUntilIdle()
        // An uninitialised cipher makes completeUnlock fail without invalidating the vault.
        authorizer.enqueue(AuthorizationResult.Authorized(Cipher.getInstance("AES/GCM/NoPadding")))

        assertEquals(AppLockResult.Failed(null), appLock.unlock())
        assertEquals(VaultState.Locked, appLock.state.value)
    }

    // ---- Retries, purposes, cancellation, lock, reset -----------------------

    @Test
    fun setUpAfterACancelledSetUpSucceeds() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val authorizer = FakeUserAuthorizer()
        val appLock = newAppLock(kek, storage, RecordingVaultDataWiper(), authorizer)
        authorizer.enqueue(AuthorizationResult.Cancelled)

        assertEquals(AppLockResult.Cancelled, appLock.setUp())
        assertEquals(VaultState.Uninitialized, appLock.state.value)

        appLock.setUpSuccessfully(authorizer)
        assertTrue(appLock.state.value is VaultState.Unlocked)
    }

    @Test
    fun unlockAfterACancelledUnlockSucceedsAndTheStateStaysLockedInBetween() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val wiper = RecordingVaultDataWiper()
        val authorizer = FakeUserAuthorizer()
        val appLock = setupUnlockedAppLock(kek, storage, wiper, authorizer)
        appLock.lock()
        testScheduler.advanceUntilIdle()
        authorizer.enqueue(AuthorizationResult.Cancelled)

        assertEquals(AppLockResult.Cancelled, appLock.unlock())
        assertEquals(VaultState.Locked, appLock.state.value)

        authorizer.enqueueAuthorizedWithReceivedCipher()
        assertEquals(AppLockResult.Success, appLock.unlock())
        assertTrue(appLock.state.value is VaultState.Unlocked)
    }

    @Test
    fun setUpUsesTheSetUpPurposeAndUnlockUsesTheUnlockPurpose() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val wiper = RecordingVaultDataWiper()
        val authorizer = FakeUserAuthorizer()
        val appLock = newAppLock(kek, storage, wiper, authorizer)
        appLock.setUpSuccessfully(authorizer)
        appLock.lock()
        testScheduler.advanceUntilIdle()
        authorizer.enqueueAuthorizedWithReceivedCipher()

        assertEquals(AppLockResult.Success, appLock.unlock())

        assertEquals(2, authorizer.callCount)
        assertEquals(listOf(AuthPurpose.SetUp, AuthPurpose.Unlock), authorizer.purposes)
    }

    @Test
    fun cancellationWhileAuthorisingPropagatesAndLeavesTheStateUnchanged() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val authorizer = FakeUserAuthorizer()
        val appLock = newAppLock(kek, storage, RecordingVaultDataWiper(), authorizer)
        authorizer.holdNextCall()
        authorizer.enqueueAuthorizedWithReceivedCipher()

        val setup = async { appLock.setUp() }
        testScheduler.runCurrent() // setUp reached the authorizer's gate
        setup.cancel()
        assertThrowsSuspend(CancellationException::class.java) { setup.await() }
        assertEquals(VaultState.Uninitialized, appLock.state.value)
    }

    @Test
    fun lockFlipsTheStateImmediately() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val wiper = RecordingVaultDataWiper()
        val authorizer = FakeUserAuthorizer()
        val appLock = setupUnlockedAppLock(kek, storage, wiper, authorizer)

        appLock.lock()
        // The scheduler has not advanced: the state is Locked already.
        assertEquals(VaultState.Locked, appLock.state.value)
    }

    @Test
    fun lockMarksTheLockAsUserRequestedAndTheMarkIsConsumedOnce() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val wiper = RecordingVaultDataWiper()
        val authorizer = FakeUserAuthorizer()
        val appLock = setupUnlockedAppLock(kek, storage, wiper, authorizer)

        assertFalse(appLock.consumeUserRequestedLock())

        appLock.lock()
        assertTrue(appLock.consumeUserRequestedLock())
        assertFalse(appLock.consumeUserRequestedLock())
    }

    @Test
    fun aSuccessfulUnlockClearsTheUserRequestedLockMark() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val wiper = RecordingVaultDataWiper()
        val authorizer = FakeUserAuthorizer()
        val appLock = setupUnlockedAppLock(kek, storage, wiper, authorizer)

        appLock.lock()
        testScheduler.advanceUntilIdle()
        authorizer.enqueueAuthorizedWithReceivedCipher()
        assertEquals(AppLockResult.Success, appLock.unlock())

        assertFalse(appLock.consumeUserRequestedLock())
    }

    @Test
    fun aSuccessfulSetUpClearsTheUserRequestedLockMark() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val authorizer = FakeUserAuthorizer()
        val appLock = newAppLock(kek, storage, RecordingVaultDataWiper(), authorizer)

        // Locking an uninitialized vault does not change its state, but the mark is still set.
        appLock.lock()
        assertTrue(appLock.consumeUserRequestedLock())
        appLock.lock()
        appLock.setUpSuccessfully(authorizer)

        assertFalse(appLock.consumeUserRequestedLock())
    }

    @Test
    fun resetReturnsTrueWhenEverythingIsDeleted() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val wiper = RecordingVaultDataWiper()
        val authorizer = FakeUserAuthorizer()
        val appLock = setupUnlockedAppLock(kek, storage, wiper, authorizer)

        assertTrue(appLock.reset())
        assertEquals(VaultState.Uninitialized, appLock.state.value)
        assertNull(storage.read())
        assertFalse(kek.exists())
        assertEquals(1, wiper.wipeCount)
    }

    @Test
    fun resetReturnsFalseWhenSomethingCouldNotBeDeleted() = runTest {
        val kek = FakeKeyEncryptionKey()
        val storage = InMemoryWrappedKeyStorage()
        val wiper = RecordingVaultDataWiper()
        val authorizer = FakeUserAuthorizer()
        val appLock = setupUnlockedAppLock(kek, storage, wiper, authorizer)
        wiper.failNextWipe = true

        assertFalse(appLock.reset())
        assertEquals(VaultState.Uninitialized, appLock.state.value)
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
