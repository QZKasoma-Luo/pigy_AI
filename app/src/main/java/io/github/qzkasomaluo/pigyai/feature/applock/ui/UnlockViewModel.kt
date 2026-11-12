package io.github.qzkasomaluo.pigyai.feature.applock.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.qzkasomaluo.pigyai.core.security.applock.AppLock
import io.github.qzkasomaluo.pigyai.core.security.applock.AppLockResult
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UnlockUiState(
    val isWorking: Boolean = false,
    val error: AppLockError? = null,
)

/**
 * Shows one verification per visit to the unlock screen: the automatic attempt happens only on
 * the first [onScreenShown]; after the user backs out, only the button starts a new attempt, so
 * the system prompt cannot pop up again by itself (e.g. on every resume).
 *
 * One exception: when the user locked the app themselves (Lock now), the first [onScreenShown]
 * consumes that mark and skips the automatic attempt, so the screen does not answer "you just
 * locked it" with an instant prompt. The button still unlocks.
 */
@HiltViewModel
class UnlockViewModel @Inject constructor(
    private val appLock: AppLock,
) : ViewModel() {

    private val _uiState = MutableStateFlow(UnlockUiState())
    val uiState: StateFlow<UnlockUiState> = _uiState.asStateFlow()

    private var screenShown = false

    fun onScreenShown() {
        if (screenShown) return
        screenShown = true
        if (appLock.consumeUserRequestedLock()) return
        unlock()
    }

    fun onUnlockClicked() {
        unlock()
    }

    private fun unlock() {
        if (_uiState.value.isWorking) return
        _uiState.update { it.copy(isWorking = true, error = null) }
        viewModelScope.launch {
            // The verification must run exactly once per attempt: MutableStateFlow.update is a
            // CAS loop that re-runs its lambda when the value changed meanwhile, so a suspend
            // call inside the lambda could start a second verification. Run it outside and
            // keep the lambda pure.
            val result = appLock.unlock()
            _uiState.update { state ->
                when (result) {
                    // The gate navigates away when the vault is Unlocked or Invalidated.
                    AppLockResult.Success, AppLockResult.Invalidated -> state
                    AppLockResult.Cancelled -> state.copy(isWorking = false)
                    AppLockResult.DeviceNotSecure ->
                        state.copy(isWorking = false, error = AppLockError.Generic)
                    is AppLockResult.Failed -> state.copy(
                        isWorking = false,
                        error = result.systemMessage?.let(AppLockError::System)
                            ?: AppLockError.Generic,
                    )
                }
            }
        }
    }
}
