package io.github.qzkasomaluo.pigyai.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.qzkasomaluo.pigyai.core.navigation.InvalidatedRoute
import io.github.qzkasomaluo.pigyai.core.navigation.LoadingRoute
import io.github.qzkasomaluo.pigyai.core.navigation.OnboardingRoute
import io.github.qzkasomaluo.pigyai.core.navigation.SessionRoute
import io.github.qzkasomaluo.pigyai.core.navigation.UnlockRoute
import io.github.qzkasomaluo.pigyai.core.navigation.gateRoute
import io.github.qzkasomaluo.pigyai.core.security.vault.VaultState
import io.github.qzkasomaluo.pigyai.feature.applock.ui.InvalidatedRoute as InvalidatedScreenRoute
import io.github.qzkasomaluo.pigyai.feature.applock.ui.OnboardingRoute as OnboardingScreenRoute
import io.github.qzkasomaluo.pigyai.feature.applock.ui.UnlockRoute as UnlockScreenRoute

/**
 * The root navigation gate: the only destination the graph may show for a given [VaultState].
 *
 * The gate navigates instead of switching content in place: when the vault locks, SessionRoute
 * is popped from the back stack, so every ViewModel owned by it (including the nested shell's)
 * is cleared and the decrypted UI state they hold is released. Gate switches are abrupt, hence
 * no transition animations.
 */
@Composable
fun PigyRoot(vaultState: VaultState, modifier: Modifier = Modifier) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val target = vaultState.gateRoute()

    // Keyed on both the target and the current destination: this also re-navigates when the
    // stack was emptied (e.g. the user pressed back on a gate screen), so a gate can never be
    // left showing nothing.
    LaunchedEffect(target, currentDestination) {
        if (currentDestination?.hasRoute(target::class) == true) return@LaunchedEffect
        navController.navigate(target) {
            popUpTo(navController.graph.id) { inclusive = true }
            launchSingleTop = true
        }
    }

    NavHost(
        navController = navController,
        startDestination = LoadingRoute,
        modifier = modifier,
        enterTransition = { EnterTransition.None },
        exitTransition = { ExitTransition.None },
        popEnterTransition = { EnterTransition.None },
        popExitTransition = { ExitTransition.None },
    ) {
        composable<LoadingRoute> {
            Surface(modifier = Modifier.fillMaxSize()) {}
        }
        composable<OnboardingRoute> {
            OnboardingScreenRoute()
        }
        composable<UnlockRoute> {
            UnlockScreenRoute()
        }
        composable<InvalidatedRoute> {
            InvalidatedScreenRoute()
        }
        composable<SessionRoute> {
            // The guard cannot be omitted: at the instant the vault locks the content must leave
            // composition without waiting for the navigation above, and a back stack restored
            // after process death must not compose content while the vault is locked.
            if (vaultState is VaultState.Unlocked) {
                PigyApp()
            }
        }
    }
}
