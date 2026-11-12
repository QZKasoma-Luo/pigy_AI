package io.github.qzkasomaluo.pigyai.feature.applock.ui

import io.github.qzkasomaluo.pigyai.core.security.auth.AuthorizationResult
import io.github.qzkasomaluo.pigyai.core.security.auth.DeviceSecurity
import io.github.qzkasomaluo.pigyai.core.security.testing.FakeKeyEncryptionKey
import io.github.qzkasomaluo.pigyai.core.security.testing.FakeUserAuthorizer
import io.github.qzkasomaluo.pigyai.core.security.vault.VaultState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun withoutASecureScreenLockHasScreenLockIsFalse() = runTest {
        val viewModel = OnboardingViewModel(newAppLock(), DeviceSecurity { false })

        assertFalse(viewModel.uiState.value.hasScreenLock)
    }

    @Test
    fun onResumeReReadsWhetherTheDeviceHasAScreenLock() = runTest {
        var secure = false
        val viewModel = OnboardingViewModel(newAppLock(), DeviceSecurity { secure })

        assertFalse(viewModel.uiState.value.hasScreenLock)

        secure = true
        viewModel.onResume()
        assertTrue(viewModel.uiState.value.hasScreenLock)
    }

    @Test
    fun setUpSuccessUnlocksTheVault() = runTest {
        val authorizer = FakeUserAuthorizer()
        val appLock = newAppLock(authorizer = authorizer)
        val viewModel = OnboardingViewModel(appLock, DeviceSecurity { true })

        authorizer.enqueueAuthorizedWithReceivedCipher()
        viewModel.onSetUpClicked()
        testScheduler.advanceUntilIdle()

        assertTrue(appLock.state.value is VaultState.Unlocked)
    }

    @Test
    fun cancelledSetUpLeavesTheScreenClickableWithoutError() = runTest {
        val authorizer = FakeUserAuthorizer()
        val appLock = newAppLock(authorizer = authorizer)
        val viewModel = OnboardingViewModel(appLock, DeviceSecurity { true })

        authorizer.enqueue(AuthorizationResult.Cancelled)
        viewModel.onSetUpClicked()
        testScheduler.advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isWorking)
        assertNull(viewModel.uiState.value.error)
        assertTrue(viewModel.uiState.value.hasScreenLock)
        assertTrue(appLock.state.value is VaultState.Uninitialized)
    }

    @Test
    fun deviceNotSecureTurnsTheScreenIntoTheNoScreenLockVariant() = runTest {
        val kek = FakeKeyEncryptionKey().apply { noSecureLock = true }
        val appLock = newAppLock(kek = kek)
        val viewModel = OnboardingViewModel(appLock, DeviceSecurity { true })

        viewModel.onSetUpClicked()
        testScheduler.advanceUntilIdle()

        assertFalse(viewModel.uiState.value.hasScreenLock)
        assertFalse(viewModel.uiState.value.isWorking)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun failedSetUpWithASystemMessageShowsTheSystemError() = runTest {
        val authorizer = FakeUserAuthorizer()
        val appLock = newAppLock(authorizer = authorizer)
        val viewModel = OnboardingViewModel(appLock, DeviceSecurity { true })

        authorizer.enqueue(AuthorizationResult.Failed(1, "Hardware unavailable"))
        viewModel.onSetUpClicked()
        testScheduler.advanceUntilIdle()

        assertEquals(AppLockError.System("Hardware unavailable"), viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.isWorking)
        assertTrue(viewModel.uiState.value.hasScreenLock)
    }

    @Test
    fun failedSetUpWithoutAMessageShowsTheGenericError() = runTest {
        val authorizer = FakeUserAuthorizer()
        val appLock = newAppLock(authorizer = authorizer)
        val viewModel = OnboardingViewModel(appLock, DeviceSecurity { true })

        authorizer.enqueue(AuthorizationResult.Failed(2, ""))
        viewModel.onSetUpClicked()
        testScheduler.advanceUntilIdle()

        assertEquals(AppLockError.Generic, viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.isWorking)
    }

    @Test
    fun setUpRunsOnlyOnceWhenTheScreenLockStateChangesWhileAuthorizationIsPending() = runTest {
        val authorizer = FakeUserAuthorizer()
        val appLock = newAppLock(authorizer = authorizer)
        var secure = true
        val viewModel = OnboardingViewModel(appLock, DeviceSecurity { secure })

        val gate = authorizer.holdNextCall()
        authorizer.enqueueAuthorizedWithReceivedCipher()
        viewModel.onSetUpClicked()
        testScheduler.advanceUntilIdle()
        // The authorization is suspended at the gate; the screen-lock state changes meanwhile,
        // as it would when the user comes back from system settings while the prompt is up.
        assertTrue(viewModel.uiState.value.isWorking)

        secure = false
        viewModel.onResume()

        gate.complete(Unit)
        testScheduler.advanceUntilIdle()

        assertEquals(1, authorizer.callCount)
        assertTrue(appLock.state.value is VaultState.Unlocked)
        assertNull(viewModel.uiState.value.error)
    }
}
