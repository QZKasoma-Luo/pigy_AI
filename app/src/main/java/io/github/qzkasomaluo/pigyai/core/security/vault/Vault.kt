package io.github.qzkasomaluo.pigyai.core.security.vault

import javax.crypto.Cipher
import kotlinx.coroutines.flow.StateFlow

/**
 * The user-facing entry point of the key hierarchy: setup, unlock, lock and reset
 * (see docs/SECURITY_DESIGN.md for the state diagram).
 *
 * [beginSetup] and [beginUnlock] return a cipher that still needs the user's authorisation;
 * the caller shows the system prompt and hands the authorised cipher back to the matching
 * `complete*`. In unit tests the software key needs no authorisation, so the cipher is
 * handed back directly.
 */
interface Vault {
    val state: StateFlow<VaultState>

    suspend fun beginSetup(): Cipher

    suspend fun completeSetup(authorized: Cipher)

    suspend fun beginUnlock(): Cipher

    suspend fun completeUnlock(authorized: Cipher)

    /** Locks at once: the state is Locked when this returns. Teardown follows on the IO dispatcher. */
    fun lock()

    suspend fun reset()
}
