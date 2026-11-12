package io.github.qzkasomaluo.pigyai.feature.settings.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.qzkasomaluo.pigyai.R
import io.github.qzkasomaluo.pigyai.core.designsystem.theme.PigyTheme
import io.github.qzkasomaluo.pigyai.core.security.keystore.KeyProtection
import io.github.qzkasomaluo.pigyai.core.settings.AutoLockTimeout

/** The display text for one auto-lock choice; kept in the UI layer, not on the enum. */
@StringRes
private fun AutoLockTimeout.labelRes(): Int = when (this) {
    AutoLockTimeout.Immediately -> R.string.settings_auto_lock_immediately
    AutoLockTimeout.ThirtySeconds -> R.string.settings_auto_lock_30_seconds
    AutoLockTimeout.OneMinute -> R.string.settings_auto_lock_1_minute
    AutoLockTimeout.FiveMinutes -> R.string.settings_auto_lock_5_minutes
}

/** The display text for where the key lives; kept in the UI layer, not on the enum. */
@StringRes
private fun KeyProtection.labelRes(): Int = when (this) {
    KeyProtection.StrongBox -> R.string.settings_key_protection_strongbox
    KeyProtection.TrustedEnvironment -> R.string.settings_key_protection_tee
    KeyProtection.Software -> R.string.settings_key_protection_software
    KeyProtection.Unknown -> R.string.settings_key_protection_unknown
}

/**
 * The settings screen: auto-lock timeout, screenshot protection, a manual lock, and read-only
 * facts about the key and the app. Stateless; the route wires it to [SettingsViewModel].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onAutoLockTimeoutSelected: (AutoLockTimeout) -> Unit,
    onScreenshotProtectionChanged: (Boolean) -> Unit,
    onLockNowClicked: () -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAutoLockDialog by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.navigate_back),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .verticalScroll(rememberScrollState()),
        ) {
            SettingsSectionHeader(stringResource(R.string.settings_section_security))
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_auto_lock)) },
                supportingContent = { Text(stringResource(R.string.settings_auto_lock_summary)) },
                trailingContent = { Text(stringResource(uiState.autoLockTimeout.labelRes())) },
                modifier = Modifier.clickable { showAutoLockDialog = true },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_screenshot_protection)) },
                supportingContent = {
                    Text(stringResource(R.string.settings_screenshot_protection_summary))
                },
                trailingContent = {
                    // The row toggles; the switch only displays the state (Material 3 pattern).
                    Switch(checked = uiState.screenshotProtection, onCheckedChange = null)
                },
                modifier = Modifier.clickable {
                    onScreenshotProtectionChanged(!uiState.screenshotProtection)
                },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_lock_now)) },
                modifier = Modifier.clickable(onClick = onLockNowClicked),
            )
            SettingsSectionHeader(stringResource(R.string.settings_section_about))
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_key_protection)) },
                supportingContent = { Text(stringResource(R.string.settings_key_protection_summary)) },
                trailingContent = {
                    Text(uiState.keyProtection?.let { stringResource(it.labelRes()) } ?: "")
                },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_version)) },
                trailingContent = { Text(uiState.versionName) },
            )
        }
    }

    if (showAutoLockDialog) {
        AlertDialog(
            onDismissRequest = { showAutoLockDialog = false },
            title = { Text(stringResource(R.string.settings_auto_lock)) },
            text = {
                Column {
                    AutoLockTimeout.entries.forEach { timeout ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = timeout == uiState.autoLockTimeout,
                                    role = Role.RadioButton,
                                    onClick = {
                                        onAutoLockTimeoutSelected(timeout)
                                        showAutoLockDialog = false
                                    },
                                )
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = timeout == uiState.autoLockTimeout,
                                onClick = null,
                            )
                            Text(
                                text = stringResource(timeout.labelRes()),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {},
        )
    }
}

@Composable
private fun SettingsSectionHeader(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 16.dp, top = 24.dp, end = 16.dp, bottom = 8.dp),
    )
}

/** Wires the screen to [SettingsViewModel]; the back arrow pops the shell's back stack. */
@Composable
fun SettingsRoute(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    SettingsScreen(
        uiState = uiState,
        onAutoLockTimeoutSelected = viewModel::onAutoLockTimeoutSelected,
        onScreenshotProtectionChanged = viewModel::onScreenshotProtectionChanged,
        onLockNowClicked = viewModel::onLockNowClicked,
        onNavigateBack = onNavigateBack,
        modifier = modifier,
    )
}

@Preview(name = "Light")
@Composable
private fun SettingsLightPreview() {
    PigyTheme(darkTheme = false) {
        SettingsScreen(
            uiState = SettingsUiState(
                autoLockTimeout = AutoLockTimeout.OneMinute,
                screenshotProtection = true,
                keyProtection = KeyProtection.Software,
                versionName = "0.1.0",
            ),
            onAutoLockTimeoutSelected = {},
            onScreenshotProtectionChanged = {},
            onLockNowClicked = {},
            onNavigateBack = {},
        )
    }
}

@Preview(name = "Dark")
@Composable
private fun SettingsDarkPreview() {
    PigyTheme(darkTheme = true) {
        SettingsScreen(
            uiState = SettingsUiState(
                autoLockTimeout = AutoLockTimeout.ThirtySeconds,
                screenshotProtection = false,
                keyProtection = KeyProtection.StrongBox,
                versionName = "0.1.0",
            ),
            onAutoLockTimeoutSelected = {},
            onScreenshotProtectionChanged = {},
            onLockNowClicked = {},
            onNavigateBack = {},
        )
    }
}

@Preview(name = "Light, protection still loading")
@Composable
private fun SettingsLoadingLightPreview() {
    PigyTheme(darkTheme = false) {
        SettingsScreen(
            uiState = SettingsUiState(versionName = "0.1.0"),
            onAutoLockTimeoutSelected = {},
            onScreenshotProtectionChanged = {},
            onLockNowClicked = {},
            onNavigateBack = {},
        )
    }
}
