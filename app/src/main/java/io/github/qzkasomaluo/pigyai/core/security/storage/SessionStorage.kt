package io.github.qzkasomaluo.pigyai.core.security.storage

import androidx.sqlite.SQLiteDriver
import io.github.qzkasomaluo.pigyai.core.security.crypto.KeyPurpose
import io.github.qzkasomaluo.pigyai.core.security.vault.ResourceKey
import io.github.qzkasomaluo.pigyai.core.security.vault.Vault
import io.github.qzkasomaluo.pigyai.core.security.vault.VaultLockedException
import io.github.qzkasomaluo.pigyai.core.security.vault.VaultSession
import io.github.qzkasomaluo.pigyai.core.security.vault.VaultState
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Entry point for features: storage that exists only while the vault is unlocked.
 *
 * Both accessors ask the current session for its resource, so the same session always returns the
 * same instance, and locking closes it through the session.
 */
@Singleton
class SessionStorage @Inject constructor(
    private val vault: Vault,
    private val paths: VaultPaths,
) {
    /** @throws VaultLockedException when the vault is not unlocked. */
    fun fileStore(): EncryptedFileStore = session().resource(FILE_STORE_KEY) { s ->
        EncryptedFileStore(paths.files, s.key(KeyPurpose.Files))
    }

    /** @throws VaultLockedException when the vault is not unlocked. */
    fun databaseDriver(): SQLiteDriver = session().resource(DATABASE_DRIVER_KEY) { s ->
        SessionDatabaseDriver(s.key(KeyPurpose.Database))
    }.driver

    private fun session(): VaultSession =
        (vault.state.value as? VaultState.Unlocked)?.session ?: throw VaultLockedException()

    private companion object {
        val FILE_STORE_KEY = ResourceKey<EncryptedFileStore>("fileStore")
        val DATABASE_DRIVER_KEY = ResourceKey<SessionDatabaseDriver>("databaseDriver")
    }
}
