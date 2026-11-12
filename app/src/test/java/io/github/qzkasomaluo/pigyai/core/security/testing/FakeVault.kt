package io.github.qzkasomaluo.pigyai.core.security.testing

import io.github.qzkasomaluo.pigyai.core.security.vault.Vault
import io.github.qzkasomaluo.pigyai.core.security.vault.VaultState
import javax.crypto.Cipher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Counts [Vault.lock] calls; the other operations are not used by the AutoLock tests. */
class FakeVault : Vault {

    var lockCount = 0
        private set

    override val state: StateFlow<VaultState> = MutableStateFlow(VaultState.Locked)

    override fun lock() {
        lockCount++
    }

    override suspend fun beginSetup(): Cipher =
        throw UnsupportedOperationException("Not used by the AutoLock tests")

    override suspend fun completeSetup(authorized: Cipher): Unit =
        throw UnsupportedOperationException("Not used by the AutoLock tests")

    override suspend fun beginUnlock(): Cipher =
        throw UnsupportedOperationException("Not used by the AutoLock tests")

    override suspend fun completeUnlock(authorized: Cipher): Unit =
        throw UnsupportedOperationException("Not used by the AutoLock tests")

    override suspend fun reset(): Unit =
        throw UnsupportedOperationException("Not used by the AutoLock tests")
}
