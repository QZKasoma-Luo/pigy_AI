package io.github.qzkasomaluo.pigyai.feature.applock.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.provider.Settings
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.qzkasomaluo.pigyai.R
import io.github.qzkasomaluo.pigyai.core.designsystem.theme.PigyTheme

/**
 * First-run setup. With a screen lock present it explains the lock and offers to set it up;
 * without one it sends the user to system settings first. This screen lives outside the app
 * shell, so it applies the system-bar insets itself.
 */
@Composable
fun OnboardingScreen(
    uiState: OnboardingUiState,
    onSetUpClick: () -> Unit,
    onOpenSettingsClick: () -> Unit,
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
                text = stringResource(
                    if (uiState.hasScreenLock) {
                        R.string.onboarding_title
                    } else {
                        R.string.onboarding_no_screen_lock_title
                    },
                ),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(
                    if (uiState.hasScreenLock) {
                        R.string.onboarding_message
                    } else {
                        R.string.onboarding_no_screen_lock_message
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            uiState.error?.let { error ->
                Spacer(modifier = Modifier.height(16.dp))
                AppLockErrorText(error)
            }
            Spacer(modifier = Modifier.height(24.dp))
            if (uiState.hasScreenLock) {
                Button(onClick = onSetUpClick, enabled = !uiState.isWorking) {
                    if (uiState.isWorking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = LocalContentColor.current,
                        )
                    } else {
                        Text(stringResource(R.string.onboarding_set_up))
                    }
                }
            } else {
                Button(onClick = onOpenSettingsClick) {
                    Text(stringResource(R.string.onboarding_open_settings))
                }
            }
        }
    }
}

/** Wires the screen to [OnboardingViewModel] and the resume lifecycle. */
@Composable
fun OnboardingRoute(
    modifier: Modifier = Modifier,
    viewModel: OnboardingViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    // Re-check the screen lock every time the screen returns to the foreground: the user may
    // have left for system settings and added or removed one there.
    LifecycleResumeEffect(Unit) {
        viewModel.onResume()
        onPauseOrDispose { }
    }

    val openSettings: () -> Unit = {
        val enroll = Intent(Settings.ACTION_BIOMETRIC_ENROLL).putExtra(
            Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED,
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL,
        )
        try {
            context.startActivity(enroll)
        } catch (_: ActivityNotFoundException) {
            context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
        }
    }

    OnboardingScreen(
        uiState = uiState,
        onSetUpClick = viewModel::onSetUpClicked,
        onOpenSettingsClick = openSettings,
        modifier = modifier,
    )
}

@Preview(name = "Light")
@Composable
private fun OnboardingLightPreview() {
    PigyTheme(darkTheme = false) {
        OnboardingScreen(
            uiState = OnboardingUiState(hasScreenLock = true),
            onSetUpClick = {},
            onOpenSettingsClick = {},
        )
    }
}

@Preview(name = "Dark")
@Composable
private fun OnboardingDarkPreview() {
    PigyTheme(darkTheme = true) {
        OnboardingScreen(
            uiState = OnboardingUiState(hasScreenLock = true),
            onSetUpClick = {},
            onOpenSettingsClick = {},
        )
    }
}

@Preview(name = "Light, no screen lock")
@Composable
private fun OnboardingNoScreenLockLightPreview() {
    PigyTheme(darkTheme = false) {
        OnboardingScreen(
            uiState = OnboardingUiState(hasScreenLock = false),
            onSetUpClick = {},
            onOpenSettingsClick = {},
        )
    }
}

@Preview(name = "Dark, no screen lock")
@Composable
private fun OnboardingNoScreenLockDarkPreview() {
    PigyTheme(darkTheme = true) {
        OnboardingScreen(
            uiState = OnboardingUiState(hasScreenLock = false),
            onSetUpClick = {},
            onOpenSettingsClick = {},
        )
    }
}

@Preview(name = "Light, working")
@Composable
private fun OnboardingWorkingLightPreview() {
    PigyTheme(darkTheme = false) {
        OnboardingScreen(
            uiState = OnboardingUiState(hasScreenLock = true, isWorking = true),
            onSetUpClick = {},
            onOpenSettingsClick = {},
        )
    }
}

@Preview(name = "Dark, working")
@Composable
private fun OnboardingWorkingDarkPreview() {
    PigyTheme(darkTheme = true) {
        OnboardingScreen(
            uiState = OnboardingUiState(hasScreenLock = true, isWorking = true),
            onSetUpClick = {},
            onOpenSettingsClick = {},
        )
    }
}

@Preview(name = "Light, system error")
@Composable
private fun OnboardingErrorLightPreview() {
    PigyTheme(darkTheme = false) {
        OnboardingScreen(
            uiState = OnboardingUiState(
                hasScreenLock = true,
                error = AppLockError.System("Hardware unavailable"),
            ),
            onSetUpClick = {},
            onOpenSettingsClick = {},
        )
    }
}

@Preview(name = "Dark, system error")
@Composable
private fun OnboardingErrorDarkPreview() {
    PigyTheme(darkTheme = true) {
        OnboardingScreen(
            uiState = OnboardingUiState(
                hasScreenLock = true,
                error = AppLockError.System("Hardware unavailable"),
            ),
            onSetUpClick = {},
            onOpenSettingsClick = {},
        )
    }
}
