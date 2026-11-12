package io.github.qzkasomaluo.pigyai.core.security.applock

import io.github.qzkasomaluo.pigyai.core.security.auth.AuthPurpose
import io.github.qzkasomaluo.pigyai.core.security.auth.AuthorizationResult
import io.github.qzkasomaluo.pigyai.core.security.auth.UserAuthorizer
import io.github.qzkasomaluo.pigyai.core.security.keystore.DeviceNotSecureException
import io.github.qzkasomaluo.pigyai.core.security.vault.Vault
import io.github.qzkasomaluo.pigyai.core.security.vault.VaultInvalidatedException
import io.github.qzkasomaluo.pigyai.core.security.vault.VaultOperationException
import io.github.qzkasomaluo.pigyai.core.security.vault.VaultState
import io.github.qzkasomaluo.pigyai.core.security.vault.VaultStateException
import javax.crypto.Cipher
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow

sealed interface AppLockResult {
    data object Success : AppLockResult

    /** The user backed out of the system prompt. Nothing changed. */
    data object Cancelled : AppLockResult

    /** Setup is impossible until the device has a screen lock. */
    data object DeviceNotSecure : AppLockResult

    /** The vault can no longer be unlocked; only a reset helps. */
    data object Invalidated : AppLockResult

    /** [systemMessage] is the prompt's own error text when there is one. */
    data class Failed(val systemMessage: String?) : AppLockResult
}

/**
 * Coordinates the vault (keys) and the system prompt (user verification).
 *
 * [setUp], [unlock] and [reset] never throw anything except [CancellationException]: every
 * failure is mapped to an [AppLockResult] so the UI can react without try/catch.
 */
@Singleton
class AppLock @Inject constructor(
    private val vault: Vault,
    private val authorizer: UserAuthorizer,
) {

    val state: StateFlow<VaultState> = vault.state

    suspend fun setUp(): AppLockResult {
        val cipher = try {
            vault.beginSetup()
        } catch (e: CancellationException) {
            throw e
        } catch (e: DeviceNotSecureException) {
            return AppLockResult.DeviceNotSecure
        } catch (e: Exception) {
            return AppLockResult.Failed(null)
        }
        return when (val authorization = authorize(cipher, AuthPurpose.SetUp)) {
            is AuthorizationResult.Authorized ->
                try {
                    vault.completeSetup(authorization.cipher)
                    AppLockResult.Success
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLockResult.Failed(null)
                }
            AuthorizationResult.Cancelled -> AppLockResult.Cancelled
            is AuthorizationResult.Failed ->
                AppLockResult.Failed(authorization.message.ifEmpty { null })
        }
    }

    suspend fun unlock(): AppLockResult {
        val cipher = try {
            vault.beginUnlock()
        } catch (e: CancellationException) {
            throw e
        } catch (e: VaultInvalidatedException) {
            return AppLockResult.Invalidated
        } catch (e: VaultStateException) {
            // Unlocking an already unlocked vault succeeds; anything else is a plain failure.
            return if (vault.state.value is VaultState.Unlocked) {
                AppLockResult.Success
            } else {
                AppLockResult.Failed(null)
            }
        } catch (e: Exception) {
            return AppLockResult.Failed(null)
        }
        return when (val authorization = authorize(cipher, AuthPurpose.Unlock)) {
            is AuthorizationResult.Authorized ->
                try {
                    vault.completeUnlock(authorization.cipher)
                    AppLockResult.Success
                } catch (e: CancellationException) {
                    throw e
                } catch (e: VaultInvalidatedException) {
                    AppLockResult.Invalidated
                } catch (e: Exception) {
                    AppLockResult.Failed(null)
                }
            AuthorizationResult.Cancelled -> AppLockResult.Cancelled
            is AuthorizationResult.Failed ->
                AppLockResult.Failed(authorization.message.ifEmpty { null })
        }
    }

    fun lock() {
        vault.lock()
    }

    /** @return false when something could not be deleted. */
    suspend fun reset(): Boolean = try {
        vault.reset()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: VaultOperationException) {
        false
    } catch (e: Exception) {
        false
    }

    private suspend fun authorize(cipher: Cipher, purpose: AuthPurpose): AuthorizationResult =
        try {
            authorizer.authorize(cipher, purpose)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AuthorizationResult.Failed(-1, "")
        }
}
