package io.github.qzkasomaluo.pigyai.core.security.vault

sealed interface VaultState {
    data object Loading : VaultState          // initial state not read from disk yet
    data object Uninitialized : VaultState    // no vault: first-run setup
    data object Locked : VaultState
    data class Unlocked(val session: VaultSession) : VaultState
    data object Invalidated : VaultState      // the data can no longer be decrypted; only reset() helps
}
