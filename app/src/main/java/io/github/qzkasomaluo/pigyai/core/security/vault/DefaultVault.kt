package io.github.qzkasomaluo.pigyai.core.security.vault

import io.github.qzkasomaluo.pigyai.core.security.crypto.EnvelopeFormatException
import io.github.qzkasomaluo.pigyai.core.security.crypto.KeyDerivation
import io.github.qzkasomaluo.pigyai.core.security.crypto.SecretBytes
import io.github.qzkasomaluo.pigyai.core.security.crypto.WrappedKeyEnvelope
import io.github.qzkasomaluo.pigyai.core.security.keystore.DeviceNotSecureException
import io.github.qzkasomaluo.pigyai.core.security.keystore.KeyEncryptionKey
import io.github.qzkasomaluo.pigyai.core.security.keystore.KeyInvalidatedException
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The state machine of the key hierarchy (see docs/SECURITY_DESIGN.md for the state diagram).
 *
 * Every public function except [lock] is serialised by one [Mutex]. Waiting for the mutex is
 * cancellable; once an operation starts, its whole body runs in `NonCancellable` on
 * [ioDispatcher], so a cancelled caller cannot leave a half-done transition behind. [lock] must be
 * synchronous so the UI can hide content before the first frame: it flips the state with a CAS
 * right away and queues the session for teardown, which runs on the IO dispatcher; every
 * Mutex-guarded operation drains that queue before it starts, so a new session only begins after
 * the previous one is fully closed.
 */
class DefaultVault(
    private val keyEncryptionKey: KeyEncryptionKey,
    private val storage: WrappedKeyStorage,
    private val dataWiper: VaultDataWiper,
    private val secureRandom: SecureRandom,
    private val ioDispatcher: CoroutineDispatcher,
    private val scope: CoroutineScope,
) : Vault {

    private val mutex = Mutex()
    private val _state = MutableStateFlow<VaultState>(VaultState.Loading)
    override val state: StateFlow<VaultState> = _state.asStateFlow()

    /** Sessions that [lock] detached from the state and that still need their teardown. */
    private val pendingCloseLock = Any()
    private val pendingClose = ArrayDeque<VaultSession>()

    private var initialized = false
    private var pendingEnvelope: WrappedKeyEnvelope? = null

    init {
        scope.launch {
            mutex.withLock {
                withContext(NonCancellable + ioDispatcher) {
                    ensureInitialized()
                }
            }
        }
    }

    override suspend fun beginSetup(): Cipher = mutex.withLock {
        withContext(NonCancellable + ioDispatcher) {
            drainPendingSessions()
            ensureInitialized()
            requireState(VaultState.Uninitialized, "beginSetup")
            try {
                keyEncryptionKey.delete()
                keyEncryptionKey.create()
                keyEncryptionKey.newEncryptCipher()
            } catch (e: DeviceNotSecureException) {
                throw e
            } catch (e: Exception) {
                throw VaultOperationException("Setting up the key-encryption key failed", e)
            }
        }
    }

    override suspend fun completeSetup(authorized: Cipher) = mutex.withLock {
        withContext(NonCancellable + ioDispatcher) {
            drainPendingSessions()
            ensureInitialized()
            requireState(VaultState.Uninitialized, "completeSetup")
            val master = SecretBytes.random(KeyDerivation.KEY_SIZE_BYTES, secureRandom)
            try {
                val ciphertext = master.use { bytes ->
                    authorized.updateAAD(WrappedKeyEnvelope.associatedData())
                    authorized.doFinal(bytes)
                }
                val iv = authorized.iv
                    ?: throw VaultOperationException("The wrapping cipher produced no IV")
                storage.write(WrappedKeyEnvelope(iv, ciphertext).encode())
                pendingEnvelope = null
                _state.value = VaultState.Unlocked(VaultSession(master))
            } catch (e: VaultOperationException) {
                cleanupAfterFailedSetup(master)
                throw e
            } catch (e: Exception) {
                cleanupAfterFailedSetup(master)
                throw VaultOperationException("Wrapping and storing the master key failed", e)
            }
        }
    }

    override suspend fun beginUnlock(): Cipher = mutex.withLock {
        withContext(NonCancellable + ioDispatcher) {
            drainPendingSessions()
            ensureInitialized()
            when (val current = _state.value) {
                VaultState.Invalidated -> throw VaultInvalidatedException()
                VaultState.Locked -> Unit
                else -> throw VaultStateException("beginUnlock requires the vault to be locked")
            }
            // A storage failure is not proof that the data is gone: keep the state Locked and
            // let the caller retry. A missing or malformed envelope is, so it invalidates.
            val raw = try {
                storage.read()
            } catch (e: Exception) {
                throw VaultOperationException("Reading the wrapped key failed", e)
            }
            if (raw == null) {
                _state.value = VaultState.Invalidated
                throw VaultInvalidatedException()
            }
            val envelope = try {
                WrappedKeyEnvelope.decode(raw)
            } catch (e: EnvelopeFormatException) {
                _state.value = VaultState.Invalidated
                throw VaultInvalidatedException(e)
            }
            val cipher = try {
                keyEncryptionKey.newDecryptCipher(envelope.iv)
            } catch (e: KeyInvalidatedException) {
                _state.value = VaultState.Invalidated
                throw VaultInvalidatedException(e)
            } catch (e: Exception) {
                throw VaultOperationException("Preparing the unwrapping cipher failed", e)
            }
            pendingEnvelope = envelope
            cipher
        }
    }

    override suspend fun completeUnlock(authorized: Cipher) = mutex.withLock {
        withContext(NonCancellable + ioDispatcher) {
            drainPendingSessions()
            ensureInitialized()
            if (_state.value != VaultState.Locked) {
                throw VaultStateException("completeUnlock requires the vault to be locked")
            }
            val envelope = pendingEnvelope
                ?: throw VaultStateException("completeUnlock requires a preceding beginUnlock")
            try {
                val master: SecretBytes
                authorized.updateAAD(WrappedKeyEnvelope.associatedData())
                val plaintext = authorized.doFinal(envelope.ciphertext)
                try {
                    if (plaintext.size != KeyDerivation.KEY_SIZE_BYTES) {
                        throw VaultOperationException("The unwrapped master key has an unexpected size")
                    }
                    master = SecretBytes(plaintext)
                } finally {
                    plaintext.fill(0)
                }
                pendingEnvelope = null
                _state.value = VaultState.Unlocked(VaultSession(master))
            } catch (e: AEADBadTagException) {
                pendingEnvelope = null
                _state.value = VaultState.Invalidated
                throw VaultInvalidatedException(e)
            } catch (e: Exception) {
                pendingEnvelope = null
                throw if (e is VaultOperationException) {
                    e
                } else {
                    VaultOperationException("Unwrapping the master key failed", e)
                }
            }
        }
    }

    override fun lock() {
        while (true) {
            val current = _state.value
            if (current !is VaultState.Unlocked) return
            if (!_state.compareAndSet(current, VaultState.Locked)) continue
            synchronized(pendingCloseLock) { pendingClose.addLast(current.session) }
            scope.launch(ioDispatcher) {
                mutex.withLock {
                    withContext(NonCancellable + ioDispatcher) { drainPendingSessions() }
                }
            }
            return
        }
    }

    override suspend fun reset() {
        mutex.withLock {
            withContext(NonCancellable + ioDispatcher) {
                drainPendingSessions()
                ensureInitialized()
                lockCurrentSessionNow()
                pendingEnvelope = null
                var firstFailure: Exception? = null
                try {
                    storage.delete()
                } catch (e: Exception) {
                    firstFailure = e
                }
                try {
                    keyEncryptionKey.delete()
                } catch (e: Exception) {
                    if (firstFailure == null) firstFailure = e
                }
                try {
                    dataWiper.wipe()
                } catch (e: Exception) {
                    if (firstFailure == null) firstFailure = e
                }
                _state.value = VaultState.Uninitialized
                firstFailure?.let { throw VaultOperationException("Resetting the vault failed", it) }
            }
        }
    }

    private fun cleanupAfterFailedSetup(master: SecretBytes) {
        master.destroy()
        try {
            storage.delete()
        } catch (_: Exception) {
            // Cleanup failures must not hide the original failure.
        }
        try {
            keyEncryptionKey.delete()
        } catch (_: Exception) {
            // Cleanup failures must not hide the original failure.
        }
    }

    /** Sets Locked and closes the session in place; only called under the [Mutex]. */
    private fun lockCurrentSessionNow() {
        val current = _state.value
        if (current is VaultState.Unlocked) {
            _state.value = VaultState.Locked
            current.session.close()
        }
    }

    /** Closes every session [lock] queued; only called under the [Mutex]. [VaultSession.close] is idempotent. */
    private fun drainPendingSessions() {
        while (true) {
            val session = synchronized(pendingCloseLock) { pendingClose.removeFirstOrNull() } ?: return
            session.close()
        }
    }

    private fun ensureInitialized() {
        if (initialized) return
        val initial = readInitialState()
        initialized = true
        _state.value = initial
    }

    /**
     * Decides the state from the storage and the key. Never throws: a storage or key lookup
     * failure is not proof that the data is gone, so it falls back to Locked and lets the unlock
     * path (or a later [beginUnlock]) decide.
     */
    private fun readInitialState(): VaultState {
        val raw = try {
            storage.read()
        } catch (_: Exception) {
            return VaultState.Locked
        }
        if (raw == null) return VaultState.Uninitialized
        try {
            WrappedKeyEnvelope.decode(raw)
        } catch (_: EnvelopeFormatException) {
            return VaultState.Invalidated
        }
        val keyExists = try {
            keyEncryptionKey.exists()
        } catch (_: Exception) {
            return VaultState.Locked
        }
        return if (keyExists) VaultState.Locked else VaultState.Invalidated
    }

    private fun requireState(expected: VaultState, operation: String) {
        if (_state.value != expected) {
            throw VaultStateException("$operation is only allowed when the vault is $expected")
        }
    }
}
