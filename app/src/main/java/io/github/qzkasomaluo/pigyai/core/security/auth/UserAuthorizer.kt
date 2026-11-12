package io.github.qzkasomaluo.pigyai.core.security.auth

import javax.crypto.Cipher

enum class AuthPurpose { SetUp, Unlock }

sealed interface AuthorizationResult {
    /** The system verified the user; [cipher] now works for one operation. */
    data class Authorized(val cipher: Cipher) : AuthorizationResult

    /** The user dismissed the prompt, or the system cancelled it (for example the app left the foreground). */
    data object Cancelled : AuthorizationResult

    /** The prompt ended with an error. [message] is the system's localized text and may be shown. */
    data class Failed(val code: Int, val message: String) : AuthorizationResult
}

/** Asks the system to verify the user for one use of [Cipher]. */
interface UserAuthorizer {
    suspend fun authorize(cipher: Cipher, purpose: AuthPurpose): AuthorizationResult
}
