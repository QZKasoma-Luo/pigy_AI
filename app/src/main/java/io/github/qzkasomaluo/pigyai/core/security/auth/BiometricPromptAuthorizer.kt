package io.github.qzkasomaluo.pigyai.core.security.auth

import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import io.github.qzkasomaluo.pigyai.R
import javax.crypto.Cipher
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Runs the platform [BiometricPrompt] (not AndroidX) against an application [Context]. AndroidX
 * Biometric itself works this way internally; with minSdk 30 none of its compatibility code
 * applies, and it would add the deprecated `USE_FINGERPRINT` permission to the manifest.
 *
 * The prompt accepts either a Class 3 biometric or the device credential, matching the
 * authentication policy of the vault key (see docs/SECURITY_DESIGN.md). When the device
 * credential is allowed, setting a negative button makes the platform's
 * [BiometricPrompt.Builder.build] throw an IllegalArgumentException, so none is set.
 */
class BiometricPromptAuthorizer(
    private val context: Context,
    private val mainDispatcher: CoroutineDispatcher,
) : UserAuthorizer {

    override suspend fun authorize(cipher: Cipher, purpose: AuthPurpose): AuthorizationResult =
        withContext(mainDispatcher) {
            suspendCancellableCoroutine { continuation ->
                // Cancelling the coroutine cancels the system prompt; the prompt's own
                // BIOMETRIC_ERROR_CANCELED callback then sees an inactive continuation and does
                // nothing, so the CancellationException propagates to the caller.
                val cancellationSignal = CancellationSignal()
                continuation.invokeOnCancellation { cancellationSignal.cancel() }

                val callback = object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        if (!continuation.isActive) return
                        continuation.resume(
                            AuthorizationResult.Authorized(result.cryptoObject?.cipher ?: cipher),
                        )
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        if (!continuation.isActive) return
                        when (errorCode) {
                            BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED,
                            BiometricPrompt.BIOMETRIC_ERROR_CANCELED,
                            -> continuation.resume(AuthorizationResult.Cancelled)
                            else -> continuation.resume(
                                AuthorizationResult.Failed(errorCode, errString.toString()),
                            )
                        }
                    }

                    override fun onAuthenticationFailed() {
                        // A fingerprint that did not match is not a terminal state: the prompt
                        // stays up and the user can try again.
                    }
                }

                try {
                    BiometricPrompt.Builder(context)
                        .setTitle(context.getString(titleRes(purpose)))
                        .setSubtitle(context.getString(subtitleRes(purpose)))
                        .setAllowedAuthenticators(ALLOWED_AUTHENTICATORS)
                        .build()
                        .authenticate(
                            BiometricPrompt.CryptoObject(cipher),
                            cancellationSignal,
                            context.mainExecutor,
                            callback,
                        )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // A synchronous failure (e.g. the prompt could not be built) must not crash
                    // the caller; surface it as a failed authorisation without a message.
                    if (continuation.isActive) {
                        continuation.resume(AuthorizationResult.Failed(-1, ""))
                    }
                }
            }
        }

    private fun titleRes(purpose: AuthPurpose): Int = when (purpose) {
        AuthPurpose.SetUp -> R.string.auth_prompt_setup_title
        AuthPurpose.Unlock -> R.string.auth_prompt_unlock_title
    }

    private fun subtitleRes(purpose: AuthPurpose): Int = when (purpose) {
        AuthPurpose.SetUp -> R.string.auth_prompt_setup_subtitle
        AuthPurpose.Unlock -> R.string.auth_prompt_unlock_subtitle
    }

    private companion object {
        val ALLOWED_AUTHENTICATORS =
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
    }
}
