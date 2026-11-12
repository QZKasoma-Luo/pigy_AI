package io.github.qzkasomaluo.pigyai.core.security.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.qzkasomaluo.pigyai.core.di.ApplicationScope
import io.github.qzkasomaluo.pigyai.core.di.IoDispatcher
import io.github.qzkasomaluo.pigyai.core.security.keystore.AndroidKeystoreKeyEncryptionKey
import io.github.qzkasomaluo.pigyai.core.security.keystore.KeyEncryptionKey
import io.github.qzkasomaluo.pigyai.core.security.storage.VaultDirectoryWiper
import io.github.qzkasomaluo.pigyai.core.security.storage.VaultPaths
import io.github.qzkasomaluo.pigyai.core.security.vault.DefaultVault
import io.github.qzkasomaluo.pigyai.core.security.vault.FileWrappedKeyStorage
import io.github.qzkasomaluo.pigyai.core.security.vault.Vault
import java.security.SecureRandom
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope

@Module
@InstallIn(SingletonComponent::class)
object SecurityModule {

    @Provides
    @Singleton
    fun provideVaultPaths(@ApplicationContext context: Context): VaultPaths =
        VaultPaths(context.filesDir)

    @Provides
    @Singleton
    fun provideKeyEncryptionKey(@ApplicationContext context: Context): KeyEncryptionKey =
        AndroidKeystoreKeyEncryptionKey(context)

    @Provides
    @Singleton
    fun provideVault(
        keyEncryptionKey: KeyEncryptionKey,
        paths: VaultPaths,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
        @ApplicationScope scope: CoroutineScope,
    ): Vault = DefaultVault(
        keyEncryptionKey = keyEncryptionKey,
        storage = FileWrappedKeyStorage(paths.wrappedKey),
        dataWiper = VaultDirectoryWiper(paths),
        secureRandom = SecureRandom(),
        ioDispatcher = ioDispatcher,
        scope = scope,
    )
}
