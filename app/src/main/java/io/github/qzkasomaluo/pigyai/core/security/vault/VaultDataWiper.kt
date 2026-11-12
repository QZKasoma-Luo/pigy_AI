package io.github.qzkasomaluo.pigyai.core.security.vault

/** Deletes everything encrypted under the vault's keys. Called by Vault.reset(). */
fun interface VaultDataWiper { fun wipe() }
