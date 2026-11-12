package io.github.qzkasomaluo.pigyai.core.settings.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.qzkasomaluo.pigyai.core.di.IoDispatcher
import io.github.qzkasomaluo.pigyai.core.settings.DataStoreSettingsRepository
import io.github.qzkasomaluo.pigyai.core.settings.SettingsRepository
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob

@Module
@InstallIn(SingletonComponent::class)
object SettingsModule {

    @Provides
    @Singleton
    fun providePreferencesDataStore(
        @ApplicationContext context: Context,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ): DataStore<Preferences> = PreferenceDataStoreFactory.create(
        // The DataStore owns this scope and cancels it when the store is closed; the IO
        // dispatcher keeps file access off the main thread.
        scope = CoroutineScope(SupervisorJob() + ioDispatcher),
    ) {
        context.preferencesDataStoreFile("settings")
    }

    @Provides
    @Singleton
    fun provideSettingsRepository(dataStore: DataStore<Preferences>): SettingsRepository =
        DataStoreSettingsRepository(dataStore)
}
