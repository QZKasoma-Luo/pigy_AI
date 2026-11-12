package io.github.qzkasomaluo.pigyai.feature.applock.ui

import io.github.qzkasomaluo.pigyai.core.security.applock.AppLock
import io.github.qzkasomaluo.pigyai.core.security.applock.AppLockResult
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InvalidatedViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    /**
     * An AppLock whose vault is Invalidated, as it is after the device's screen lock was
     * removed: the wrapped key is on disk, the KEK exists but is permanently invalidated, and
     * an unlock attempt has already discovered that.
     */
    private suspend fun TestScope.invalidatedAppLock(
        kek: FakeKeyEncryptionKey = FakeKeyEncryptionKey(),
        storage: InMemoryWrappedKeyStorage = InMemoryWrappedKeyStorage(),
        wiper: RecordingVaultDataWiper = RecordingVaultDataWiper(),
        authorizer: FakeUserAuthorizer = FakeUserAuthorizer(),
    ): AppLock {
        val appLock = newAppLock(kek, storage, wiper, authorizer)
        appLock.setUpSuccessfully(authorizer)
        appLock.lock()
        testScheduler.advanceUntilIdle()
        kek.invalidate()
        check(appLock.unlock() == AppLockResult.Invalidated)
        return appLock
    }

    @Test
    fun eraseClickShowsTheConfirmationAndDismissHidesIt() = runTest {
        val viewModel = InvalidatedViewModel(invalidatedAppLock())

        assertFalse(viewModel.uiState.value.showConfirmation)
        viewModel.onEraseClicked()
        assertTrue(viewModel.uiState.value.showConfirmation)
        viewModel.onEraseDismissed()
        assertFalse(viewModel.uiState.value.showConfirmation)
    }

    @Test
    fun confirmedEraseResetsTheVaultToUninitialized() = runTest {
        val appLock = invalidatedAppLock()
        val viewModel = InvalidatedViewModel(appLock)

        viewModel.onEraseClicked()
        viewModel.onEraseConfirmed()
        // The dialog closes immediately; the reset runs afterwards.
        assertFalse(viewModel.uiState.value.showConfirmation)

        testScheduler.advanceUntilIdle()
        assertTrue(appLock.state.value is VaultState.Uninitialized)
    }

    @Test
    fun aFailedResetShowsTheGenericErrorAndStopsWorking() = runTest {
        val wiper = RecordingVaultDataWiper()
        val appLock = invalidatedAppLock(wiper = wiper)
        val viewModel = InvalidatedViewModel(appLock)
        wiper.failNextWipe = true

        viewModel.onEraseConfirmed()
        testScheduler.advanceUntilIdle()

        assertEquals(AppLockError.Generic, viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.isWorking)
        assertFalse(viewModel.uiState.value.showConfirmation)
    }
}
