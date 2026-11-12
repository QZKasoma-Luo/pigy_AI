package io.github.qzkasomaluo.pigyai.feature.applock.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import io.github.qzkasomaluo.pigyai.R

/** What the app-lock screens show when an operation failed. */
sealed interface AppLockError {
    /** A failure with no usable system text; show the app's generic message. */
    data object Generic : AppLockError

    /** A failure with the system prompt's own text, shown as-is. */
    data class System(val message: String) : AppLockError
}

/** Renders an [AppLockError]: the system's text when there is one, the generic text otherwise. */
@Composable
internal fun AppLockErrorText(error: AppLockError, modifier: Modifier = Modifier) {
    Text(
        text = when (error) {
            AppLockError.Generic -> stringResource(R.string.applock_error_generic)
            is AppLockError.System -> error.message
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
        textAlign = TextAlign.Center,
        modifier = modifier,
    )
}
