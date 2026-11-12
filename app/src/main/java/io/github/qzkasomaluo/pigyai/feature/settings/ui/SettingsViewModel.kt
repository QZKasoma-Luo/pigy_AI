package io.github.qzkasomaluo.pigyai.feature.settings.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.qzkasomaluo.pigyai.core.appinfo.AppInfo
import io.github.qzkasomaluo.pigyai.core.di.IoDispatcher
import io.github.qzkasomaluo.pigyai.core.security.applock.AppLock
import io.github.qzkasomaluo.pigyai.core.security.keystore.KeyEncryptionKey
import io.github.qzkasomaluo.pigyai.core.security.keystore.KeyProtection
import io.github.qzkasomaluo.pigyai.core.settings.AutoLockTimeout
import io.github.qzkasomaluo.pigyai.core.settings.SettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val autoLockTimeout: AutoLockTimeout = AutoLockTimeout.OneMinute,
    val screenshotProtection: Boolean = true,
    /** null until the (blocking) protection lookup has finished. */
    val keyProtection: KeyProtection? = null,
    val versionName: String = "",
)

/**
 * The settings screen: the two stored app-lock settings, the manual lock, and read-only facts
 * (where the key lives, the version). Changes are written to the repository and flow back into
 * the state; the screen never edits state directly.
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val appLock: AppLock,
    keyEncryptionKey: KeyEncryptionKey,
    appInfo: AppInfo,
    @IoDispatcher ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState(versionName = appInfo.versionName))
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            settings.security.collect { security ->
                _uiState.update {
                    it.copy(
                        autoLockTimeout = security.autoLockTimeout,
                        screenshotProtection = security.screenshotProtection,
                    )
                }
            }
        }
        viewModelScope.launch(ioDispatcher) {
            // The protection lookup is a blocking Keystore call: read it once, off the main
            // thread. A failure to find out shows as Unknown instead of crashing the screen.
            val protection = try {
                keyEncryptionKey.protection()
            } catch (_: Exception) {
                KeyProtection.Unknown
            }
            _uiState.update { it.copy(keyProtection = protection) }
        }
    }

    fun onAutoLockTimeoutSelected(timeout: AutoLockTimeout) {
        viewModelScope.launch {
            // The repository's flow reflects the change; the dialog only forwards the choice.
            settings.setAutoLockTimeout(timeout)
        }
    }

    fun onScreenshotProtectionChanged(enabled: Boolean) {
        viewModelScope.launch {
            settings.setScreenshotProtection(enabled)
        }
    }

    /** Locks at once; the root gate pops the whole session (this screen included). */
    fun onLockNowClicked() {
        appLock.lock()
    }
}
