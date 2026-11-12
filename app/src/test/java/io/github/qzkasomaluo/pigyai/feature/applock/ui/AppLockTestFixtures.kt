package io.github.qzkasomaluo.pigyai.feature.applock.ui

import io.github.qzkasomaluo.pigyai.core.security.applock.AppLock
import io.github.qzkasomaluo.pigyai.core.security.applock.AppLockResult
import io.github.qzkasomaluo.pigyai.core.security.testing.FakeKeyEncryptionKey
import io.github.qzkasomaluo.pigyai.core.security.testing.FakeUserAuthorizer
import io.github.qzkasomaluo.pigyai.core.security.testing.InMemoryWrappedKeyStorage
import io.github.qzkasomaluo.pigyai.core.security.testing.RecordingVaultDataWiper
import io.github.qzkasomaluo.pigyai.core.security.vault.DefaultVault
import java.security.SecureRandom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope

/**
 * Shared harness for the app-lock ViewModel tests: a real [AppLock] on a real [DefaultVault]
 * with the existing fakes. The vault's IO work runs on the `runTest` scheduler; Dispatchers.Main
 * is replaced by [MainDispatcherRule] so `viewModelScope` works.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun TestScope.newAppLock(
    kek: FakeKeyEncryptionKey = FakeKeyEncryptionKey(),
    storage: InMemoryWrappedKeyStorage = InMemoryWrappedKeyStorage(),
    wiper: RecordingVaultDataWiper = RecordingVaultDataWiper(),
    authorizer: FakeUserAuthorizer = FakeUserAuthorizer(),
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

internal suspend fun AppLock.setUpSuccessfully(authorizer: FakeUserAuthorizer) {
    authorizer.enqueueAuthorizedWithReceivedCipher()
    check(setUp() == AppLockResult.Success)
}
