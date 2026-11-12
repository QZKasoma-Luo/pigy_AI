package io.github.qzkasomaluo.pigyai.core.settings

import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    val security: Flow<SecuritySettings>

    suspend fun setAutoLockTimeout(timeout: AutoLockTimeout)

    suspend fun setScreenshotProtection(enabled: Boolean)
}
