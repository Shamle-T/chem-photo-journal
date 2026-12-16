package com.shamle.chemphotojournal.data.drive

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import com.shamle.chemphotojournal.data.prefs.DrivePrefs
import com.shamle.chemphotojournal.data.prefs.DriveSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

sealed interface AuthOutcome {
    data class Granted(val accessToken: String) : AuthOutcome
    /** Google needs to show its consent / account picker. Launch with StartIntentSenderForResult. */
    data class NeedsUser(val pendingIntent: PendingIntent) : AuthOutcome
    data class Failed(val message: String, val configProblem: Boolean = false) : AuthOutcome
}

class DriveAuthException(message: String, val needsUser: Boolean = false) : Exception(message)

/**
 * Google Identity Services AuthorizationClient with the single `drive.file` scope.
 * Nothing in the app depends on this: when not connected, photos simply are not uploaded.
 */
@Singleton
class DriveAccount @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: DrivePrefs,
    private val http: DriveHttp,
) {
    companion object {
        const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
        const val SETUP_HINT = "OAuth client not configured — see docs/GOOGLE_DRIVE_SETUP.md"
    }

    val settings: Flow<DriveSettings> = prefs.settings

    private val client get() = Identity.getAuthorizationClient(context)

    private fun request(): AuthorizationRequest =
        AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DRIVE_FILE_SCOPE))).build()

    /** Silent when already granted; otherwise returns [AuthOutcome.NeedsUser]. */
    suspend fun authorize(): AuthOutcome {
        val outcome = try {
            toOutcome(client.authorize(request()).await())
        } catch (e: Exception) {
            failure(e)
        }
        if (outcome is AuthOutcome.Granted) onGranted(outcome.accessToken)
        return outcome
    }

    /** Result of the consent screen launched for [AuthOutcome.NeedsUser]. */
    suspend fun completeAuthorization(data: Intent?): AuthOutcome {
        if (data == null) return AuthOutcome.Failed("Google sign-in was cancelled")
        val outcome = try {
            toOutcome(client.getAuthorizationResultFromIntent(data))
        } catch (e: Exception) {
            failure(e)
        }
        if (outcome is AuthOutcome.Granted) onGranted(outcome.accessToken)
        return outcome
    }

    /** A valid access token for a background batch, or [DriveAuthException]. */
    suspend fun freshToken(): String = when (val o = authorize()) {
        is AuthOutcome.Granted -> o.accessToken
        is AuthOutcome.NeedsUser -> throw DriveAuthException("Reconnect Google Drive in Settings to continue uploading", needsUser = true)
        is AuthOutcome.Failed -> throw DriveAuthException(o.message)
    }

    /** Drops a token Drive rejected (401) so the next [authorize] mints a new one. */
    suspend fun invalidate(token: String) = withContext(Dispatchers.IO) {
        runCatching { GoogleAuthUtil.clearToken(context, token) }
        Unit
    }

    /** Revokes the grant (best effort) and forgets the account locally. Uploaded files stay on Drive. */
    suspend fun disconnect() {
        val token = runCatching {
            client.authorize(request()).await().takeIf { !it.hasResolution() }?.accessToken
        }.getOrNull()
        if (token != null) {
            withContext(Dispatchers.IO) { runCatching { http.revoke(token) } }
            invalidate(token)
        }
        prefs.clear()
    }

    private suspend fun onGranted(token: String) {
        val email = withContext(Dispatchers.IO) { runCatching { http.aboutEmail(token) }.getOrNull() }
        prefs.setConnected(email)
    }

    private fun toOutcome(result: AuthorizationResult): AuthOutcome {
        if (result.hasResolution()) {
            val pi = result.pendingIntent ?: return AuthOutcome.Failed("Google could not show the consent screen")
            return AuthOutcome.NeedsUser(pi)
        }
        val token = result.accessToken ?: return AuthOutcome.Failed("Google returned no access token")
        return AuthOutcome.Granted(token)
    }

    private fun failure(e: Exception): AuthOutcome.Failed {
        if (e is ApiException) {
            return when (e.statusCode) {
                CommonStatusCodes.DEVELOPER_ERROR -> AuthOutcome.Failed(SETUP_HINT, configProblem = true)
                CommonStatusCodes.CANCELED -> AuthOutcome.Failed("Google sign-in was cancelled")
                CommonStatusCodes.NETWORK_ERROR -> AuthOutcome.Failed("No connection to Google. Try again when online.")
                else -> AuthOutcome.Failed("Google authorization failed (code ${e.statusCode}). ${e.message.orEmpty()}".trim())
            }
        }
        return AuthOutcome.Failed(e.message ?: "Google authorization failed")
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWith(Result.failure(it)) }
    addOnCanceledListener { cont.cancel() }
}
