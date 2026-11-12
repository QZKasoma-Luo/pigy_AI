package io.github.qzkasomaluo.pigyai.core.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import io.github.qzkasomaluo.pigyai.R
import kotlinx.serialization.Serializable

@Serializable
data object DocumentsRoute

@Serializable
data object RemindersRoute

@Serializable
data object NotesRoute

/** The tabs of the bottom bar, in display order. */
enum class TopLevelDestination(
    val route: Any,
    @StringRes val labelRes: Int,
    @DrawableRes val iconRes: Int,
) {
    Documents(DocumentsRoute, R.string.tab_documents, R.drawable.ic_description),
    Reminders(RemindersRoute, R.string.tab_reminders, R.drawable.ic_alarm),
    Notes(NotesRoute, R.string.tab_notes, R.drawable.ic_sticky_note_2),
}
