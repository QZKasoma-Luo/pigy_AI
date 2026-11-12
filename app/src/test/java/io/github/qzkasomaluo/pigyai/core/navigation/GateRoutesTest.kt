package io.github.qzkasomaluo.pigyai.core.navigation

import io.github.qzkasomaluo.pigyai.core.security.applock.AppLock
import io.github.qzkasomaluo.pigyai.core.security.testing.FakeKeyEncryptionKey
import io.github.qzkasomaluo.pigyai.core.security.testing.FakeUserAuthorizer
import io.github.qzkasomaluo.pigyai.core.security.testing.InMemoryWrappedKeyStorage
import io.github.qzkasomaluo.pigyai.core.security.testing.RecordingVaultDataWiper
import io.github.qzkasomaluo.pigyai.core.security.vault.DefaultVault
import io.github.qzkasomaluo.pigyai.core.security.vault.VaultState
import java.security.SecureRandom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GateRoutesTest {

    private suspend fun TestScope.unlockedState(): VaultState.Unlocked {
        val authorizer = FakeUserAuthorizer()
        val appLock = AppLock(
            DefaultVault(
                keyEncryptionKey = FakeKeyEncryptionKey(),
                storage = InMemoryWrappedKeyStorage(),
                dataWiper = RecordingVaultDataWiper(),
                secureRandom = SecureRandom(),
                ioDispatcher = StandardTestDispatcher(testScheduler),
                scope = CoroutineScope(StandardTestDispatcher(testScheduler)),
            ),
            authorizer,
        )
        authorizer.enqueueAuthorizedWithReceivedCipher()
        appLock.setUp()
        return appLock.state.value as VaultState.Unlocked
    }

    @Test
    fun loadingStateMapsToLoadingRoute() = runTest {
        assertEquals(LoadingRoute, VaultState.Loading.gateRoute())
    }

    @Test
    fun uninitializedStateMapsToOnboardingRoute() = runTest {
        assertEquals(OnboardingRoute, VaultState.Uninitialized.gateRoute())
    }

    @Test
    fun lockedStateMapsToUnlockRoute() = runTest {
        assertEquals(UnlockRoute, VaultState.Locked.gateRoute())
    }

    @Test
    fun unlockedStateMapsToSessionRoute() = runTest {
        assertEquals(SessionRoute, unlockedState().gateRoute())
    }

    @Test
    fun invalidatedStateMapsToInvalidatedRoute() = runTest {
        assertEquals(InvalidatedRoute, VaultState.Invalidated.gateRoute())
    }
}
