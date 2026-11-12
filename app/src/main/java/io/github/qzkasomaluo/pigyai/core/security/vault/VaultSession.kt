package io.github.qzkasomaluo.pigyai.core.security.vault

import io.github.qzkasomaluo.pigyai.core.security.crypto.KeyDerivation
import io.github.qzkasomaluo.pigyai.core.security.crypto.KeyPurpose
import io.github.qzkasomaluo.pigyai.core.security.crypto.SecretBytes

/** Identifies one kind of session resource. Declare instances as constants; lookup is by instance. */
class ResourceKey<T : AutoCloseable>(val name: String)

/**
 * One unlocked period. Owns the keys and everything opened with them.
 *
 * The session takes ownership of [masterKey]. Locking closes every registered resource in the
 * reverse order of creation and then destroys all derived keys and the master key.
 */
class VaultSession internal constructor(masterKey: SecretBytes) {
    private val lock = Any()
    private val master: SecretBytes = masterKey
    private val derivedKeys = mutableMapOf<KeyPurpose, SecretBytes>()
    private val resources = mutableListOf<Pair<ResourceKey<*>, AutoCloseable>>()
    private var open = true

    val isOpen: Boolean
        get() = synchronized(lock) { open }

    /**
     * The key for [purpose]; the same instance for the whole session.
     * Owned by the session: never destroy it.
     *
     * @throws VaultLockedException if the session is closed
     */
    fun key(purpose: KeyPurpose): SecretBytes = synchronized(lock) {
        checkOpen()
        derivedKeys.getOrPut(purpose) { KeyDerivation.derive(master, purpose) }
    }

    /**
     * Returns the resource for [key], creating it on first use. It is closed when the session ends.
     * If [create] throws, nothing is registered and the exception propagates unchanged.
     *
     * @throws VaultLockedException if the session is closed
     */
    fun <T : AutoCloseable> resource(key: ResourceKey<T>, create: (VaultSession) -> T): T =
        synchronized(lock) {
            checkOpen()
            resources.firstOrNull { it.first === key }?.let { existing ->
                @Suppress("UNCHECKED_CAST") // Safe: this key only ever stores values of its own T.
                return existing.second as T
            }
            val created = create(this)
            resources += key to created
            created
        }

    /**
     * Ends the session. Safe to call more than once. The session is marked closed first, then the
     * resources are closed in reverse creation order (a throwing close must not stop the others or
     * the key wipe), and finally every derived key and the master key are destroyed.
     */
    internal fun close() {
        val resourcesToClose: List<AutoCloseable>
        val keysToDestroy: List<SecretBytes>
        val masterToDestroy: SecretBytes?
        synchronized(lock) {
            if (!open) return
            open = false
            resourcesToClose = resources.map { it.second }.reversed()
            keysToDestroy = derivedKeys.values.toList()
            masterToDestroy = master
        }
        for (resource in resourcesToClose) {
            try {
                resource.close()
            } catch (_: Exception) {
                // A failing close must not keep the other resources open or the keys in memory.
            }
        }
        for (key in keysToDestroy) key.destroy()
        masterToDestroy?.destroy()
    }

    private fun checkOpen() {
        if (!open) throw VaultLockedException()
    }
}
