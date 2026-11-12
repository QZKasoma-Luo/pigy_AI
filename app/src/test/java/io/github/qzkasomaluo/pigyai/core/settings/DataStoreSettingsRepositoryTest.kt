package io.github.qzkasomaluo.pigyai.core.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class DataStoreSettingsRepositoryTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun TestScope.newScope(): CoroutineScope =
        CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))

    private fun newRepository(file: File, scope: CoroutineScope): DataStoreSettingsRepository {
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) { file }
        return DataStoreSettingsRepository(dataStore)
    }

    @Test
    fun defaultsWhenNothingIsStored() = runTest {
        val scope = newScope()
        try {
            val repository = newRepository(folder.newFile("settings.preferences_pb"), scope)
            assertEquals(SecuritySettings(), repository.security.first())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun writtenValuesAreReadBack() = runTest {
        val scope = newScope()
        try {
            val repository = newRepository(folder.newFile("settings.preferences_pb"), scope)
            repository.setAutoLockTimeout(AutoLockTimeout.FiveMinutes)
            repository.setScreenshotProtection(false)

            assertEquals(
                SecuritySettings(AutoLockTimeout.FiveMinutes, screenshotProtection = false),
                repository.security.first(),
            )
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun aNewRepositoryOnTheSameFileReadsBackWrittenValues() = runTest {
        val file = folder.newFile("settings.preferences_pb")
        val firstScope = newScope()
        val first = newRepository(file, firstScope)
        first.setAutoLockTimeout(AutoLockTimeout.ThirtySeconds)
        // The first DataStore owns its scope: cancel it before creating the second one, so the
        // file is released and only one DataStore is active for it.
        firstScope.cancel()
        testScheduler.advanceUntilIdle()

        val secondScope = newScope()
        try {
            val second = newRepository(file, secondScope)
            assertEquals(AutoLockTimeout.ThirtySeconds, second.security.first().autoLockTimeout)
        } finally {
            secondScope.cancel()
        }
    }

    @Test
    fun anUnknownStoredEnumNameFallsBackToTheDefault() = runTest {
        val scope = newScope()
        try {
            val file = folder.newFile("settings.preferences_pb")
            val dataStore = PreferenceDataStoreFactory.create(scope = scope) { file }
            val repository = DataStoreSettingsRepository(dataStore)
            dataStore.edit { it[stringPreferencesKey("auto_lock_timeout")] = "NotATimeout" }

            assertEquals(AutoLockTimeout.OneMinute, repository.security.first().autoLockTimeout)
        } finally {
            scope.cancel()
        }
    }
}
