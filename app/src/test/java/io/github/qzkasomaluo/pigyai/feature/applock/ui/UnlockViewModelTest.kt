package io.github.qzkasomaluo.pigyai.feature.applock.ui

import io.github.qzkasomaluo.pigyai.core.security.applock.AppLock
import io.github.qzkasomaluo.pigyai.core.security.auth.AuthorizationResult
import io.github.qzkasomaluo.pigyai.core.security.testing.FakeKeyEncryptionKey
import io.github.qzkasomaluo.pigyai.core.security.testing.FakeUserAuthorizer
import io.github.qzkasomaluo.pigyai.core.security.testing.InMemoryWrappedKeyStorage
import io.github.qzkasomaluo.pigyai.core.security.testing.RecordingVaultDataWiper
import io.github.qzkasomaluo.pigyai.core.security.vault.VaultState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UnlockViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    /** An AppLock whose vault has a wrapped key but is locked, ready for unlock attempts. */
    private suspend fun TestScope.lockedAppLock(
        kek: FakeKeyEncryptionKey = FakeKeyEncryptionKey(),
        storage: InMemoryWrappedKeyStorage = InMemoryWrappedKeyStorage(),
        wiper: RecordingVaultDataWiper = RecordingVaultDataWiper(),
        authorizer: FakeUserAuthorizer = FakeUserAuthorizer(),
    ): AppLock {
        val appLock = newAppLock(kek, storage, wiper, authorizer)
        appLock.setUpSuccessfully(authorizer)
        appLock.lock()
        testScheduler.advanceUntilIdle()
        return appLock
    }

    @Test
    fun onScreenShownTwiceInitiatesOnlyOneAuthorizationAndUnlocksTheVault() = runTest {
        val authorizer = FakeUserAuthorizer()
        val appLock = lockedAppLock(authorizer = authorizer)
        val viewModel = UnlockViewModel(appLock)
        val callsBefore = authorizer.callCount

        authorizer.enqueueAuthorizedWithReceivedCipher()
        viewModel.onScreenShown()
        viewModel.onScreenShown()
        testScheduler.advanceUntilIdle()

        assertEquals(callsBefore + 1, authorizer.callCount)
        assertTrue(appLock.state.value is VaultState.Unlocked)
    }

    @Test
    fun cancelledUnlockLeavesTheScreenClickableWithoutErrorAndARetrySucceeds() = runTest {
        val authorizer = FakeUserAuthorizer()
        val appLock = lockedAppLock(authorizer = authorizer)
        val viewModel = UnlockViewModel(appLock)

        authorizer.enqueue(AuthorizationResult.Cancelled)
        viewModel.onScreenShown()
        testScheduler.advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isWorking)
        assertNull(viewModel.uiState.value.error)
        assertTrue(appLock.state.value is VaultState.Locked)

        authorizer.enqueueAuthorizedWithReceivedCipher()
        viewModel.onUnlockClicked()
        testScheduler.advanceUntilIdle()
        assertTrue(appLock.state.value is VaultState.Unlocked)
    }

    @Test
    fun failedAuthorizationWithASystemMessageShowsTheSystemError() = runTest {
        val authorizer = FakeUserAuthorizer()
        val appLock = lockedAppLock(authorizer = authorizer)
        val viewModel = UnlockViewModel(appLock)

        authorizer.enqueue(AuthorizationResult.Failed(1, "Hardware unavailable"))
        viewModel.onScreenShown()
        testScheduler.advanceUntilIdle()

        assertEquals(AppLockError.System("Hardware unavailable"), viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.isWorking)
        assertTrue(appLock.state.value is VaultState.Locked)
    }

    @Test
    fun failedAuthorizationWithoutAMessageShowsTheGenericError() = runTest {
        val authorizer = FakeUserAuthorizer()
        val appLock = lockedAppLock(authorizer = authorizer)
        val viewModel = UnlockViewModel(appLock)

        authorizer.enqueue(AuthorizationResult.Failed(2, ""))
        viewModel.onScreenShown()
        testScheduler.advanceUntilIdle()

        assertEquals(AppLockError.Generic, viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.isWorking)
        assertTrue(appLock.state.value is VaultState.Locked)
    }

    @Test
    fun aClickWhileTheAuthorizationIsPendingIsIgnored() = runTest {
        val authorizer = FakeUserAuthorizer()
        val appLock = lockedAppLock(authorizer = authorizer)
        val viewModel = UnlockViewModel(appLock)
        val callsBefore = authorizer.callCount

        val gate = authorizer.holdNextCall()
        authorizer.enqueueAuthorizedWithReceivedCipher()
        viewModel.onScreenShown()
        // The authorization is suspended at the gate; the button must not start a second one.
        viewModel.onUnlockClicked()
        testScheduler.advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isWorking)
        assertEquals(callsBefore + 1, authorizer.callCount)
        assertTrue(appLock.state.value is VaultState.Locked)

        gate.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertTrue(appLock.state.value is VaultState.Unlocked)
    }
}
