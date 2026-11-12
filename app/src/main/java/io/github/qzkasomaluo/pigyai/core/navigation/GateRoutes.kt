package io.github.qzkasomaluo.pigyai.core.navigation

import io.github.qzkasomaluo.pigyai.core.security.vault.VaultState
import kotlinx.serialization.Serializable

@Serializable
data object LoadingRoute

@Serializable
data object OnboardingRoute

@Serializable
data object UnlockRoute

@Serializable
data object InvalidatedRoute

@Serializable
data object SessionRoute

/**
 * The only destination the root graph may show for this vault state. The gate in
 * [io.github.qzkasomaluo.pigyai.ui.PigyRoot] navigates to this route whenever the state
 * changes, so no destination can outlive the state it belongs to.
 */
fun VaultState.gateRoute(): Any = when (this) {
    VaultState.Loading -> LoadingRoute
    VaultState.Uninitialized -> OnboardingRoute
    VaultState.Locked -> UnlockRoute
    is VaultState.Unlocked -> SessionRoute
    VaultState.Invalidated -> InvalidatedRoute
}
