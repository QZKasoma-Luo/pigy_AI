package io.github.qzkasomaluo.pigyai.feature.applock.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.qzkasomaluo.pigyai.core.security.applock.AppLock
import io.github.qzkasomaluo.pigyai.core.security.applock.AppLockResult
import io.github.qzkasomaluo.pigyai.core.security.auth.DeviceSecurity
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class OnboardingUiState(
    val hasScreenLock: Boolean,
    val isWorking: Boolean = false,
    val error: AppLockError? = null,
)

/**
 * First-run setup. The screen re-checks the device's screen lock every time it comes back to
 * the foreground, because the user may have left for system settings and added or removed one.
 */
@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val appLock: AppLock,
    private val deviceSecurity: DeviceSecurity,
) : ViewModel() {

    private val _uiState =
        MutableStateFlow(OnboardingUiState(hasScreenLock = deviceSecurity.hasSecureLockScreen()))
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    fun onResume() {
        _uiState.update { it.copy(hasScreenLock = deviceSecurity.hasSecureLockScreen()) }
    }

    fun onSetUpClicked() {
        if (_uiState.value.isWorking) return
        _uiState.update { it.copy(isWorking = true, error = null) }
        viewModelScope.launch {
            _uiState.update {
                when (val result = appLock.setUp()) {
                    // The gate navigates away as soon as the state flips to Unlocked.
                    AppLockResult.Success -> it
                    AppLockResult.Cancelled -> it.copy(isWorking = false)
                    AppLockResult.DeviceNotSecure ->
                        it.copy(hasScreenLock = false, isWorking = false)
                    AppLockResult.Invalidated ->
                        it.copy(isWorking = false, error = AppLockError.Generic)
                    is AppLockResult.Failed -> it.copy(
                        isWorking = false,
                        error = result.systemMessage?.let(AppLockError::System)
                            ?: AppLockError.Generic,
                    )
                }
            }
        }
    }
}
