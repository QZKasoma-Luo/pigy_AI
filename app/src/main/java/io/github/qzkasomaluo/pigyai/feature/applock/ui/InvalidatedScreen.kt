package io.github.qzkasomaluo.pigyai.feature.applock.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.qzkasomaluo.pigyai.R
import io.github.qzkasomaluo.pigyai.core.designsystem.theme.PigyTheme

/**
 * Shown when the vault key was destroyed and the data can no longer be decrypted; the only way
 * forward is a destructive reset. This screen lives outside the app shell, so it applies the
 * system-bar insets itself.
 */
@Composable
fun InvalidatedScreen(
    uiState: InvalidatedUiState,
    onEraseClick: () -> Unit,
    onEraseDismiss: () -> Unit,
    onEraseConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_lock),
                contentDescription = null,
                modifier = Modifier.size(56.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.invalidated_title),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.invalidated_message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            uiState.error?.let { error ->
                Spacer(modifier = Modifier.height(16.dp))
                AppLockErrorText(error)
            }
            Spacer(modifier = Modifier.height(24.dp))
            Button(onClick = onEraseClick, enabled = !uiState.isWorking) {
                if (uiState.isWorking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current,
                    )
                } else {
                    Text(stringResource(R.string.invalidated_erase))
                }
            }
        }
    }

    if (uiState.showConfirmation) {
        AlertDialog(
            onDismissRequest = onEraseDismiss,
            title = { Text(stringResource(R.string.invalidated_confirm_title)) },
            text = { Text(stringResource(R.string.invalidated_confirm_message)) },
            confirmButton = {
                TextButton(onClick = onEraseConfirm) {
                    Text(stringResource(R.string.invalidated_confirm_erase))
                }
            },
            dismissButton = {
                TextButton(onClick = onEraseDismiss) {
                    Text(stringResource(R.string.invalidated_confirm_cancel))
                }
            },
        )
    }
}

/** Wires the screen to [InvalidatedViewModel]. */
@Composable
fun InvalidatedRoute(
    modifier: Modifier = Modifier,
    viewModel: InvalidatedViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    InvalidatedScreen(
        uiState = uiState,
        onEraseClick = viewModel::onEraseClicked,
        onEraseDismiss = viewModel::onEraseDismissed,
        onEraseConfirm = viewModel::onEraseConfirmed,
        modifier = modifier,
    )
}

@Preview(name = "Light")
@Composable
private fun InvalidatedLightPreview() {
    PigyTheme(darkTheme = false) {
        InvalidatedScreen(
            uiState = InvalidatedUiState(),
            onEraseClick = {},
            onEraseDismiss = {},
            onEraseConfirm = {},
        )
    }
}

@Preview(name = "Dark")
@Composable
private fun InvalidatedDarkPreview() {
    PigyTheme(darkTheme = true) {
        InvalidatedScreen(
            uiState = InvalidatedUiState(),
            onEraseClick = {},
            onEraseDismiss = {},
            onEraseConfirm = {},
        )
    }
}

@Preview(name = "Light, confirmation")
@Composable
private fun InvalidatedConfirmationLightPreview() {
    PigyTheme(darkTheme = false) {
        InvalidatedScreen(
            uiState = InvalidatedUiState(showConfirmation = true),
            onEraseClick = {},
            onEraseDismiss = {},
            onEraseConfirm = {},
        )
    }
}

@Preview(name = "Dark, confirmation")
@Composable
private fun InvalidatedConfirmationDarkPreview() {
    PigyTheme(darkTheme = true) {
        InvalidatedScreen(
            uiState = InvalidatedUiState(showConfirmation = true),
            onEraseClick = {},
            onEraseDismiss = {},
            onEraseConfirm = {},
        )
    }
}

@Preview(name = "Light, working")
@Composable
private fun InvalidatedWorkingLightPreview() {
    PigyTheme(darkTheme = false) {
        InvalidatedScreen(
            uiState = InvalidatedUiState(isWorking = true),
            onEraseClick = {},
            onEraseDismiss = {},
            onEraseConfirm = {},
        )
    }
}

@Preview(name = "Dark, working")
@Composable
private fun InvalidatedWorkingDarkPreview() {
    PigyTheme(darkTheme = true) {
        InvalidatedScreen(
            uiState = InvalidatedUiState(isWorking = true),
            onEraseClick = {},
            onEraseDismiss = {},
            onEraseConfirm = {},
        )
    }
}

@Preview(name = "Light, error")
@Composable
private fun InvalidatedErrorLightPreview() {
    PigyTheme(darkTheme = false) {
        InvalidatedScreen(
            uiState = InvalidatedUiState(error = AppLockError.Generic),
            onEraseClick = {},
            onEraseDismiss = {},
            onEraseConfirm = {},
        )
    }
}

@Preview(name = "Dark, error")
@Composable
private fun InvalidatedErrorDarkPreview() {
    PigyTheme(darkTheme = true) {
        InvalidatedScreen(
            uiState = InvalidatedUiState(error = AppLockError.Generic),
            onEraseClick = {},
            onEraseDismiss = {},
            onEraseConfirm = {},
        )
    }
}
