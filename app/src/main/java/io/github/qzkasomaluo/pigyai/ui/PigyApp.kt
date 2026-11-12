package io.github.qzkasomaluo.pigyai.ui

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.qzkasomaluo.pigyai.core.navigation.DocumentsRoute
import io.github.qzkasomaluo.pigyai.core.navigation.NotesRoute
import io.github.qzkasomaluo.pigyai.core.navigation.RemindersRoute
import io.github.qzkasomaluo.pigyai.core.navigation.SettingsRoute
import io.github.qzkasomaluo.pigyai.core.navigation.TopLevelDestination
import io.github.qzkasomaluo.pigyai.feature.documents.ui.DocumentsScreen
import io.github.qzkasomaluo.pigyai.feature.notes.ui.NotesScreen
import io.github.qzkasomaluo.pigyai.feature.reminders.ui.RemindersScreen
import io.github.qzkasomaluo.pigyai.feature.settings.ui.SettingsRoute as SettingsScreenRoute

/**
 * App shell: the bottom bar with the three tabs and the navigation graph behind it. The bottom
 * bar shows only on the three tabs; the settings screen is a destination of the same graph
 * (inside the session), so it disappears together with the session when the vault locks.
 */
@Composable
fun PigyApp(modifier: Modifier = Modifier) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    Scaffold(
        modifier = modifier,
        bottomBar = {
            val onTopLevelTab = TopLevelDestination.entries.any { destination ->
                currentDestination?.hierarchy
                    ?.any { it.hasRoute(destination.route::class) } == true
            }
            if (onTopLevelTab) {
                NavigationBar {
                    TopLevelDestination.entries.forEach { destination ->
                        NavigationBarItem(
                            selected = currentDestination?.hierarchy
                                ?.any { it.hasRoute(destination.route::class) } == true,
                            onClick = {
                                navController.navigate(destination.route) {
                                    // One copy of each tab; switching tabs keeps each tab's state.
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(painterResource(destination.iconRes), contentDescription = null) },
                            label = { Text(stringResource(destination.labelRes)) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = DocumentsRoute,
            // The shell applies the system-bar insets once; screens must not apply them again.
            modifier = Modifier.padding(innerPadding).consumeWindowInsets(innerPadding),
        ) {
            // launchSingleTop: a double tap on the gear must not stack two settings screens.
            val openSettings = { navController.navigate(SettingsRoute) { launchSingleTop = true } }
            composable<DocumentsRoute> { DocumentsScreen(onOpenSettings = openSettings) }
            composable<RemindersRoute> { RemindersScreen(onOpenSettings = openSettings) }
            composable<NotesRoute> { NotesScreen(onOpenSettings = openSettings) }
            composable<SettingsRoute> {
                SettingsScreenRoute(onNavigateBack = { navController.popBackStack() })
            }
        }
    }
}
