package io.github.qzkasomaluo.pigyai.core.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/**
 * Preferences DataStore backing for [SettingsRepository]. The settings file lives outside the
 * vault directory and is plaintext on purpose: the values are not sensitive and the auto-lock
 * timeout must be readable before the vault is unlocked.
 */
class DataStoreSettingsRepository(
    private val dataStore: DataStore<Preferences>,
) : SettingsRepository {

    override val security: Flow<SecuritySettings> = dataStore.data
        .catch { exception ->
            // A broken settings file must never keep the app locked or crash it: fall back to
            // the defaults, which are safe (auto-lock on, screenshot protection on).
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { preferences ->
            SecuritySettings(
                autoLockTimeout = preferences[KEY_AUTO_LOCK_TIMEOUT]
                    ?.let { stored -> AutoLockTimeout.entries.firstOrNull { it.name == stored } }
                    ?: AutoLockTimeout.OneMinute,
                screenshotProtection = preferences[KEY_SCREENSHOT_PROTECTION] ?: true,
            )
        }

    override suspend fun setAutoLockTimeout(timeout: AutoLockTimeout) {
        dataStore.edit { it[KEY_AUTO_LOCK_TIMEOUT] = timeout.name }
    }

    override suspend fun setScreenshotProtection(enabled: Boolean) {
        dataStore.edit { it[KEY_SCREENSHOT_PROTECTION] = enabled }
    }

    private companion object {
        // The enum name is stored, not its ordinal: adding or reordering values keeps old files
        // readable, and unknown names fall back to the default.
        val KEY_AUTO_LOCK_TIMEOUT = stringPreferencesKey("auto_lock_timeout")
        val KEY_SCREENSHOT_PROTECTION = booleanPreferencesKey("screenshot_protection")
    }
}
