package io.github.qzkasomaluo.pigyai.core.navigation

import kotlinx.serialization.Serializable

/**
 * The settings screen. A destination of the shell's [androidx.navigation.NavHost] inside
 * [io.github.qzkasomaluo.pigyai.ui.PigyApp], so it lives inside the unlocked session: when the
 * vault locks, the session route is popped and the settings screen goes with it.
 */
@Serializable
data object SettingsRoute
