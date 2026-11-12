package io.github.qzkasomaluo.pigyai.feature.applock.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.qzkasomaluo.pigyai.core.security.applock.AppLock
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class InvalidatedUiState(
    val isWorking: Boolean = false,
    val showConfirmation: Boolean = false,
    val error: AppLockError? = null,
)

/**
 * Shown when the vault key was destroyed (the device's screen lock was removed or reset) and
 * the only way forward is erasing everything and starting over.
 */
@HiltViewModel
class InvalidatedViewModel @Inject constructor(
    private val appLock: AppLock,
) : ViewModel() {

    private val _uiState = MutableStateFlow(InvalidatedUiState())
    val uiState: StateFlow<InvalidatedUiState> = _uiState.asStateFlow()

    fun onEraseClicked() {
        _uiState.update { it.copy(showConfirmation = true) }
    }

    fun onEraseDismissed() {
        _uiState.update { it.copy(showConfirmation = false) }
    }

    fun onEraseConfirmed() {
        if (_uiState.value.isWorking) return
        _uiState.update { it.copy(showConfirmation = false, isWorking = true, error = null) }
        viewModelScope.launch {
            if (!appLock.reset()) {
                _uiState.update { it.copy(isWorking = false, error = AppLockError.Generic) }
            }
            // On success the gate navigates away; the working flag never shows again.
        }
    }
}
