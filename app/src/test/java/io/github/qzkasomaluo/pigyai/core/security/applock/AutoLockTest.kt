package io.github.qzkasomaluo.pigyai.core.security.applock

import io.github.qzkasomaluo.pigyai.core.security.crypto.SecretBytes
import io.github.qzkasomaluo.pigyai.core.security.testing.FakeMonotonicClock
import io.github.qzkasomaluo.pigyai.core.security.testing.FakeSettingsRepository
import io.github.qzkasomaluo.pigyai.core.security.testing.FakeVault
import io.github.qzkasomaluo.pigyai.core.security.vault.VaultSession
import io.github.qzkasomaluo.pigyai.core.security.vault.VaultState
import io.github.qzkasomaluo.pigyai.core.settings.AutoLockTimeout
import io.github.qzkasomaluo.pigyai.core.settings.SecuritySettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AutoLockTest {

    private fun TestScope.newAutoLock(
        vault: FakeVault,
        settings: FakeSettingsRepository,
        clock: FakeMonotonicClock,
    ): AutoLock = AutoLock(
        vault = vault,
        settings = settings,
        clock = clock,
        // A plain scope on the test scheduler: the timer jobs must run when the scheduler
        // advances, and they must not be children of the test scope (they live forever).
        scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)),
    )

    private fun unlocked(): VaultState.Unlocked =
        VaultState.Unlocked(VaultSession(SecretBytes(ByteArray(32) { it.toByte() })))

    @Test
    fun locksOnlyAfterTheTimeoutHasElapsed() = runTest {
        val vault = FakeVault()
        val clock = FakeMonotonicClock()
        val autoLock = newAutoLock(vault, FakeSettingsRepository(), clock)
        testScheduler.runCurrent()
        vault.setState(unlocked())

        autoLock.onAppBackgrounded()
        clock.advanceBy(59_000)
        testScheduler.advanceTimeBy(59_000)
        assertEquals(0, vault.lockCount)

        clock.advanceBy(1_001)
        testScheduler.advanceTimeBy(1_001)
        assertEquals(1, vault.lockCount)

        testScheduler.advanceUntilIdle()
        assertEquals(1, vault.lockCount) // the timeout locks exactly once
    }

    @Test
    fun returningBeforeTheTimeoutCancelsTheTimer() = runTest {
        val vault = FakeVault()
        val clock = FakeMonotonicClock()
        val autoLock = newAutoLock(vault, FakeSettingsRepository(), clock)
        testScheduler.runCurrent()
        vault.setState(unlocked())

        autoLock.onAppBackgrounded()
        clock.advanceBy(10_000)
        testScheduler.advanceTimeBy(10_000)
        autoLock.onAppForegrounded()

        clock.advanceBy(600_000)
        testScheduler.advanceTimeBy(600_000)
        assertEquals(0, vault.lockCount)
    }

    @Test
    fun immediateTimeoutLocksSynchronouslyWhenBackgrounding() = runTest {
        val vault = FakeVault()
        val clock = FakeMonotonicClock()
        val settings = FakeSettingsRepository(SecuritySettings(AutoLockTimeout.Immediately))
        val autoLock = newAutoLock(vault, settings, clock)
        testScheduler.runCurrent() // deliver the settings to the collector
        vault.setState(unlocked())

        autoLock.onAppBackgrounded()
        // The scheduler has not advanced: the immediate lock already happened.
        assertEquals(1, vault.lockCount)

        testScheduler.advanceUntilIdle()
        assertEquals(1, vault.lockCount)
    }

    @Test
    fun foregroundLocksSynchronouslyWhenTheTimerNeverRan() = runTest {
        val vault = FakeVault()
        val clock = FakeMonotonicClock()
        val autoLock = newAutoLock(vault, FakeSettingsRepository(), clock)
        testScheduler.runCurrent()
        vault.setState(unlocked())

        autoLock.onAppBackgrounded()
        // The scheduler is not advanced: the timer coroutine never runs, but the clock has
        // already moved past the timeout (as if the process was frozen in the background).
        clock.advanceBy(120_000)
        autoLock.onAppForegrounded()
        assertEquals(1, vault.lockCount)
    }

    @Test
    fun foregroundWithoutABackgroundDoesNothing() = runTest {
        val vault = FakeVault()
        val autoLock = newAutoLock(vault, FakeSettingsRepository(), FakeMonotonicClock())
        testScheduler.runCurrent()

        autoLock.onAppForegrounded()
        assertEquals(0, vault.lockCount)

        testScheduler.advanceUntilIdle()
        assertEquals(0, vault.lockCount)
    }

    @Test
    fun fiveMinutesTimeoutDoesNotLockAfterSixtyOneSeconds() = runTest {
        val vault = FakeVault()
        val clock = FakeMonotonicClock()
        val settings = FakeSettingsRepository(SecuritySettings(AutoLockTimeout.FiveMinutes))
        val autoLock = newAutoLock(vault, settings, clock)
        testScheduler.runCurrent() // deliver the settings to the collector
        vault.setState(unlocked())

        autoLock.onAppBackgrounded()
        clock.advanceBy(61_000)
        testScheduler.advanceTimeBy(61_000)
        assertEquals(0, vault.lockCount)
    }

    // ---- Backgrounding with a locked vault (the system verification prompt) ----------------

    @Test
    fun immediateTimeoutDoesNotLockWhenTheVaultWasLockedWhileBackgrounding() = runTest {
        val vault = FakeVault()
        val clock = FakeMonotonicClock()
        val settings = FakeSettingsRepository(SecuritySettings(AutoLockTimeout.Immediately))
        val autoLock = newAutoLock(vault, settings, clock)
        testScheduler.runCurrent() // deliver the settings to the collector

        // The verification prompt covers the app while the vault is locked: ON_STOP arrives,
        // but there is no session to protect, so nothing is timed and nothing is locked.
        autoLock.onAppBackgrounded()
        assertEquals(0, vault.lockCount)

        // The verification finished in the background: the vault is Unlocked when the app
        // returns, so the return must not lock it again.
        vault.setState(unlocked())
        clock.advanceBy(10_000)
        autoLock.onAppForegrounded()
        assertEquals(0, vault.lockCount)
    }

    @Test
    fun timedOutBackgroundDoesNotLockWhenTheVaultWasLockedWhileBackgrounding() = runTest {
        val vault = FakeVault()
        val clock = FakeMonotonicClock()
        val autoLock = newAutoLock(vault, FakeSettingsRepository(), clock)
        testScheduler.runCurrent()

        autoLock.onAppBackgrounded() // Locked: not timed
        vault.setState(unlocked())
        clock.advanceBy(120_000)
        testScheduler.advanceTimeBy(120_000)
        autoLock.onAppForegrounded()
        assertEquals(0, vault.lockCount)
    }

    @Test
    fun backgroundingWithALockedVaultStartsNoTimer() = runTest {
        val vault = FakeVault()
        val clock = FakeMonotonicClock()
        val autoLock = newAutoLock(vault, FakeSettingsRepository(), clock)
        testScheduler.runCurrent()

        autoLock.onAppBackgrounded()
        clock.advanceBy(120_000)
        testScheduler.advanceTimeBy(120_000)
        assertEquals(0, vault.lockCount)
    }
}
