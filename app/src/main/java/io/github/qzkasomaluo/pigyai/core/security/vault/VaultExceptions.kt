package io.github.qzkasomaluo.pigyai.core.security.vault

import kotlinx.coroutines.CancellationException

/** The operation is not allowed in the current state. */
class VaultStateException(message: String) : IllegalStateException(message)

/** The vault can no longer be unlocked; the state is now Invalidated. */
class VaultInvalidatedException(cause: Throwable? = null) :
    Exception("The vault can no longer be unlocked", cause)

/** The operation failed and the state did not change. */
class VaultOperationException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * The session ended. A CancellationException on purpose: work that was still using the session
 * when the vault locked is cancelled quietly instead of crashing.
 */
class VaultLockedException : CancellationException("The vault is locked")
