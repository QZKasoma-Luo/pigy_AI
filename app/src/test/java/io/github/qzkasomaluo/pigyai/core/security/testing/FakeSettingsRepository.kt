package io.github.qzkasomaluo.pigyai.core.security.testing

import io.github.qzkasomaluo.pigyai.core.settings.AutoLockTimeout
import io.github.qzkasomaluo.pigyai.core.settings.SecuritySettings
import io.github.qzkasomaluo.pigyai.core.settings.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/** In-memory [SettingsRepository]; the current settings can be replaced with [set]. */
class FakeSettingsRepository(
    initial: SecuritySettings = SecuritySettings(),
) : SettingsRepository {

    private val _security = MutableStateFlow(initial)
    override val security: Flow<SecuritySettings> = _security

    fun set(settings: SecuritySettings) {
        _security.value = settings
    }

    override suspend fun setAutoLockTimeout(timeout: AutoLockTimeout) {
        _security.value = _security.value.copy(autoLockTimeout = timeout)
    }

    override suspend fun setScreenshotProtection(enabled: Boolean) {
        _security.value = _security.value.copy(screenshotProtection = enabled)
    }
}
