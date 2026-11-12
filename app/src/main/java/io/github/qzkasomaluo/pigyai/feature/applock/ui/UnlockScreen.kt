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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
 * The locked door: the app shows this while the vault is locked. This screen lives outside the
 * app shell, so it applies the system-bar insets itself.
 */
@Composable
fun UnlockScreen(
    uiState: UnlockUiState,
    onUnlockClick: () -> Unit,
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
                text = stringResource(R.string.unlock_title),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
            )
            uiState.error?.let { error ->
                Spacer(modifier = Modifier.height(16.dp))
                AppLockErrorText(error)
            }
            Spacer(modifier = Modifier.height(24.dp))
            Button(onClick = onUnlockClick, enabled = !uiState.isWorking) {
                if (uiState.isWorking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current,
                    )
                } else {
                    Text(stringResource(R.string.unlock_action))
                }
            }
        }
    }
}

/** Wires the screen to [UnlockViewModel] and triggers the single automatic attempt. */
@Composable
fun UnlockRoute(
    modifier: Modifier = Modifier,
    viewModel: UnlockViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    // One automatic verification per visit to this screen. Deliberately not on resume: after
    // the user cancels the system prompt it must not pop back up by itself.
    LaunchedEffect(Unit) {
        viewModel.onScreenShown()
    }

    UnlockScreen(
        uiState = uiState,
        onUnlockClick = viewModel::onUnlockClicked,
        modifier = modifier,
    )
}

@Preview(name = "Light")
@Composable
private fun UnlockLightPreview() {
    PigyTheme(darkTheme = false) {
        UnlockScreen(uiState = UnlockUiState(), onUnlockClick = {})
    }
}

@Preview(name = "Dark")
@Composable
private fun UnlockDarkPreview() {
    PigyTheme(darkTheme = true) {
        UnlockScreen(uiState = UnlockUiState(), onUnlockClick = {})
    }
}

@Preview(name = "Light, working")
@Composable
private fun UnlockWorkingLightPreview() {
    PigyTheme(darkTheme = false) {
        UnlockScreen(uiState = UnlockUiState(isWorking = true), onUnlockClick = {})
    }
}

@Preview(name = "Dark, working")
@Composable
private fun UnlockWorkingDarkPreview() {
    PigyTheme(darkTheme = true) {
        UnlockScreen(uiState = UnlockUiState(isWorking = true), onUnlockClick = {})
    }
}

@Preview(name = "Light, system error")
@Composable
private fun UnlockErrorLightPreview() {
    PigyTheme(darkTheme = false) {
        UnlockScreen(
            uiState = UnlockUiState(error = AppLockError.System("Hardware unavailable")),
            onUnlockClick = {},
        )
    }
}

@Preview(name = "Dark, system error")
@Composable
private fun UnlockErrorDarkPreview() {
    PigyTheme(darkTheme = true) {
        UnlockScreen(
            uiState = UnlockUiState(error = AppLockError.System("Hardware unavailable")),
            onUnlockClick = {},
        )
    }
}

@Preview(name = "Light, generic error")
@Composable
private fun UnlockGenericErrorLightPreview() {
    PigyTheme(darkTheme = false) {
        UnlockScreen(uiState = UnlockUiState(error = AppLockError.Generic), onUnlockClick = {})
    }
}

@Preview(name = "Dark, generic error")
@Composable
private fun UnlockGenericErrorDarkPreview() {
    PigyTheme(darkTheme = true) {
        UnlockScreen(uiState = UnlockUiState(error = AppLockError.Generic), onUnlockClick = {})
    }
}
