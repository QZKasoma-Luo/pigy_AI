package io.github.qzkasomaluo.pigyai.core.security.testing

import io.github.qzkasomaluo.pigyai.core.security.auth.AuthPurpose
import io.github.qzkasomaluo.pigyai.core.security.auth.AuthorizationResult
import io.github.qzkasomaluo.pigyai.core.security.auth.UserAuthorizer
import javax.crypto.Cipher
import kotlinx.coroutines.CompletableDeferred

/**
 * Scripted [UserAuthorizer]: outcomes are consumed in order, the calls are recorded, and the
 * next call can be held suspended at a gate so a test can cancel the caller mid-authorisation.
 */
class FakeUserAuthorizer : UserAuthorizer {

    private val script = ArrayDeque<suspend (Cipher, AuthPurpose) -> AuthorizationResult>()
    private var gate: CompletableDeferred<Unit>? = null
    private val recordedPurposes = mutableListOf<AuthPurpose>()

    val callCount: Int get() = recordedPurposes.size
    val purposes: List<AuthPurpose> get() = recordedPurposes

    /** Queues a fixed outcome. */
    fun enqueue(result: AuthorizationResult) {
        enqueue { _, _ -> result }
    }

    /** Queues a success that hands back the very cipher it received. */
    fun enqueueAuthorizedWithReceivedCipher() {
        enqueue { cipher, _ -> AuthorizationResult.Authorized(cipher) }
    }

    /** Queues a scripted behaviour that receives the cipher and the purpose. */
    fun enqueue(block: suspend (Cipher, AuthPurpose) -> AuthorizationResult) {
        script.addLast(block)
    }

    /**
     * Makes the next call suspend at a gate until [CompletableDeferred.complete]; the test can
     * cancel the calling coroutine in between. [enqueue] first so an outcome exists after release.
     */
    fun holdNextCall(): CompletableDeferred<Unit> = CompletableDeferred<Unit>().also { gate = it }

    override suspend fun authorize(cipher: Cipher, purpose: AuthPurpose): AuthorizationResult {
        recordedPurposes += purpose
        gate?.await()
        val next = script.removeFirstOrNull()
        return next?.invoke(cipher, purpose) ?: AuthorizationResult.Cancelled
    }
}
