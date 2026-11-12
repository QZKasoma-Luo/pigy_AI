package io.github.qzkasomaluo.pigyai.core.security.storage

import io.github.qzkasomaluo.pigyai.core.security.vault.VaultDataWiper
import java.io.IOException

/**
 * Deletes the whole vault directory recursively. A silent partial deletion must not look like
 * success: if the root still exists afterwards, the wipe reports it.
 */
class VaultDirectoryWiper(private val paths: VaultPaths) : VaultDataWiper {
    override fun wipe() {
        paths.root.deleteRecursively()
        if (paths.root.exists()) {
            throw IOException("The vault directory could not be deleted")
        }
    }
}
