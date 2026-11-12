package io.github.qzkasomaluo.pigyai.feature.settings.ui

import io.github.qzkasomaluo.pigyai.core.appinfo.AppInfo
import io.github.qzkasomaluo.pigyai.core.security.applock.AppLock
import io.github.qzkasomaluo.pigyai.core.security.keystore.KeyProtection
import io.github.qzkasomaluo.pigyai.core.security.testing.FakeKeyEncryptionKey
import io.github.qzkasomaluo.pigyai.core.security.testing.FakeSettingsRepository
import io.github.qzkasomaluo.pigyai.core.security.testing.FakeUserAuthorizer
import io.github.qzkasomaluo.pigyai.core.security.testing.FakeVault
import io.github.qzkasomaluo.pigyai.core.security.vault.VaultState
import io.github.qzkasomaluo.pigyai.core.settings.AutoLockTimeout
import io.github.qzkasomaluo.pigyai.core.settings.SecuritySettings
import io.github.qzkasomaluo.pigyai.feature.applock.ui.MainDispatcherRule
import io.github.qzkasomaluo.pigyai.feature.applock.ui.newAppLockHarness
import io.github.qzkasomaluo.pigyai.feature.applock.ui.setUpSuccessfully
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun TestScope.newViewModel(
        settings: FakeSettingsRepository,
        appLock: AppLock,
        appInfo: AppInfo = AppInfo("9.9.9"),
    ): SettingsViewModel = SettingsViewModel(
        settings = settings,
        appLock = appLock,
        keyEncryptionKey = FakeKeyEncryptionKey(),
        appInfo = appInfo,
        ioDispatcher = StandardTestDispatcher(testScheduler),
    )

    /** An AppLock that never touches the vault; only the lock-now test uses the real one. */
    private fun detachedAppLock(): AppLock = AppLock(FakeVault(), FakeUserAuthorizer())

    @Test
    fun initialValuesComeFromTheRepository() = runTest {
        val settings = FakeSettingsRepository(
            SecuritySettings(
                autoLockTimeout = AutoLockTimeout.FiveMinutes,
                screenshotProtection = false,
            ),
        )
        val viewModel = newViewModel(settings, detachedAppLock())
        testScheduler.advanceUntilIdle()

        assertEquals(AutoLockTimeout.FiveMinutes, viewModel.uiState.value.autoLockTimeout)
        assertFalse(viewModel.uiState.value.screenshotProtection)
    }

    @Test
    fun changingTheAutoLockTimeoutIsWrittenToTheRepositoryAndReflected() = runTest {
        val settings = FakeSettingsRepository()
        val viewModel = newViewModel(settings, detachedAppLock())
        testScheduler.advanceUntilIdle()

        viewModel.onAutoLockTimeoutSelected(AutoLockTimeout.Immediately)
        testScheduler.advanceUntilIdle()

        assertEquals(AutoLockTimeout.Immediately, settings.security.first().autoLockTimeout)
        assertEquals(AutoLockTimeout.Immediately, viewModel.uiState.value.autoLockTimeout)
    }

    @Test
    fun changingTheScreenshotProtectionIsWrittenToTheRepositoryAndReflected() = runTest {
        val settings = FakeSettingsRepository()
        val viewModel = newViewModel(settings, detachedAppLock())
        testScheduler.advanceUntilIdle()

        viewModel.onScreenshotProtectionChanged(false)
        testScheduler.advanceUntilIdle()

        assertFalse(settings.security.first().screenshotProtection)
        assertFalse(viewModel.uiState.value.screenshotProtection)
    }

    @Test
    fun lockNowLocksTheVault() = runTest {
        val authorizer = FakeUserAuthorizer()
        val harness = newAppLockHarness(authorizer = authorizer)
        harness.appLock.setUpSuccessfully(authorizer)
        testScheduler.advanceUntilIdle()
        assertTrue(harness.vault.state.value is VaultState.Unlocked)

        val viewModel = newViewModel(FakeSettingsRepository(), harness.appLock)
        testScheduler.advanceUntilIdle()

        viewModel.onLockNowClicked()

        assertEquals(VaultState.Locked, harness.vault.state.value)
    }

    @Test
    fun keyProtectionIsNullUntilTheLookupFinishesAndThenTakesTheFakeValue() = runTest {
        val viewModel = newViewModel(FakeSettingsRepository(), detachedAppLock())

        assertNull(viewModel.uiState.value.keyProtection)

        testScheduler.advanceUntilIdle()

        assertEquals(KeyProtection.Software, viewModel.uiState.value.keyProtection)
    }

    @Test
    fun versionNameComesFromAppInfo() = runTest {
        val viewModel = newViewModel(
            FakeSettingsRepository(),
            detachedAppLock(),
            appInfo = AppInfo("0.1.0"),
        )

        assertEquals("0.1.0", viewModel.uiState.value.versionName)
    }
}
