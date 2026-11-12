package io.github.qzkasomaluo.pigyai.core.security.applock

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import io.github.qzkasomaluo.pigyai.core.di.ApplicationScope
import io.github.qzkasomaluo.pigyai.core.settings.AutoLockTimeout
import io.github.qzkasomaluo.pigyai.core.settings.SettingsRepository
import io.github.qzkasomaluo.pigyai.core.security.vault.Vault
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Locks the vault after the app has been in the background for the configured time.
 *
 * The timer runs in the application scope while the app is backgrounded. A backgrounded process
 * can be frozen so the timer coroutine never runs; on return to the foreground the elapsed time
 * is therefore checked again and [Vault.lock] is called synchronously, so the state is Locked
 * before the first frame can draw unlocked content.
 */
@Singleton
class AutoLock @Inject constructor(
    private val vault: Vault,
    settings: SettingsRepository,
    private val clock: MonotonicClock,
    @ApplicationScope private val scope: CoroutineScope,
) : DefaultLifecycleObserver {

    private var timeoutMillis = AutoLockTimeout.OneMinute.millis
    private var backgroundedAtMillis: Long? = null
    private var lockJob: Job? = null

    init {
        scope.launch {
            settings.security.collect { security ->
                timeoutMillis = security.autoLockTimeout.millis
            }
        }
    }

    override fun onStart(owner: LifecycleOwner) = onAppForegrounded()

    override fun onStop(owner: LifecycleOwner) = onAppBackgrounded()

    fun onAppBackgrounded() {
        backgroundedAtMillis = clock.elapsedRealtimeMillis()
        lockJob?.cancel()
        lockJob = null
        if (timeoutMillis == 0L) {
            vault.lock()
        } else {
            lockJob = scope.launch {
                delay(timeoutMillis)
                vault.lock()
            }
        }
    }

    fun onAppForegrounded() {
        lockJob?.cancel()
        lockJob = null
        val backgroundedAt = backgroundedAtMillis ?: return
        backgroundedAtMillis = null
        val elapsed = clock.elapsedRealtimeMillis() - backgroundedAt
        if (elapsed >= timeoutMillis) {
            vault.lock()
        }
    }
}
