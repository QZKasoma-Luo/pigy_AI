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

    private val _state = MutableStateFlow<VaultState>(VaultState.Locked)
    override val state: StateFlow<VaultState> = _state

    /** Sets the vault state; tests use it to simulate a session appearing or disappearing. */
    fun setState(state: VaultState) {
        _state.value = state
    }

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
