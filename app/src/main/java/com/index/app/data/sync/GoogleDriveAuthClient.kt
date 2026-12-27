package com.index.app.data.sync

import android.accounts.Account
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationClient
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import com.index.app.data.remote.HttpClientFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed class DriveAuthResult {
    data class Authorized(
        val accessToken: String,
        val accountEmail: String?,
    ) : DriveAuthResult()

    data class NeedsConsent(
        val pendingIntent: PendingIntent,
    ) : DriveAuthResult()

    data class Error(
        val message: String,
        val needsReauth: Boolean = false,
    ) : DriveAuthResult()
}

interface DriveAuthProvider {
    suspend fun authorize(accountEmail: String?): DriveAuthResult
    suspend fun handleConsentIntent(data: Intent?, fallbackEmail: String?): DriveAuthResult
    suspend fun revokeAccess(accountEmail: String?): Result<Unit>
}

class PlayServicesDriveAuthClient(
    context: Context,
    private val httpClient: OkHttpClient = HttpClientFactory.okHttpClient,
) : DriveAuthProvider {

    private val authClient: AuthorizationClient = Identity.getAuthorizationClient(context.applicationContext)
    @Volatile
    private var lastAccessToken: String? = null

    override suspend fun authorize(accountEmail: String?): DriveAuthResult {
        val builder = AuthorizationRequest.builder()
            .setRequestedScopes(REQUESTED_SCOPES)
        if (!accountEmail.isNullOrBlank()) {
            builder.setAccount(Account(accountEmail, GOOGLE_ACCOUNT_TYPE))
        }
        return try {
            val result = authClient.authorize(builder.build()).awaitTask()
            if (result.hasResolution()) {
                val pendingIntent = result.pendingIntent
                if (pendingIntent != null) {
                    DriveAuthResult.NeedsConsent(pendingIntent)
                } else {
                    DriveAuthResult.Error("Google Drive authorization requires user consent.", needsReauth = true)
                }
            } else {
                val token = result.accessToken
                if (token.isNullOrBlank()) {
                    DriveAuthResult.Error("Google Drive did not return an access token.", needsReauth = true)
                } else {
                    lastAccessToken = token
                    val email = accountEmail?.takeIf { it.isNotBlank() } ?: fetchAccountEmail(token)
                    DriveAuthResult.Authorized(accessToken = token, accountEmail = email)
                }
            }
        } catch (e: ApiException) {
            DriveAuthResult.Error(
                message = formatApiException(e),
                needsReauth = true,
            )
        } catch (e: Exception) {
            DriveAuthResult.Error(
                message = e.message ?: "Google Drive authorization failed.",
                needsReauth = false,
            )
        }
    }

    override suspend fun handleConsentIntent(data: Intent?, fallbackEmail: String?): DriveAuthResult {
        if (data == null) {
            return DriveAuthResult.Error("Google Drive sign-in was cancelled.", needsReauth = false)
        }
        return try {
            val result = authClient.getAuthorizationResultFromIntent(data)
            val token = result.accessToken
            if (token.isNullOrBlank()) {
                DriveAuthResult.Error("Google Drive did not return an access token.", needsReauth = true)
            } else {
                lastAccessToken = token
                val email = fetchAccountEmail(token) ?: fallbackEmail?.takeIf { it.isNotBlank() }
                DriveAuthResult.Authorized(accessToken = token, accountEmail = email)
            }
        } catch (e: ApiException) {
            DriveAuthResult.Error(formatApiException(e), needsReauth = true)
        } catch (e: Exception) {
            DriveAuthResult.Error(e.message ?: "Failed to complete Google Drive authorization.", needsReauth = true)
        }
    }

    override suspend fun revokeAccess(accountEmail: String?): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val token = lastAccessToken ?: return@runCatching
            lastAccessToken = null
            val body = FormBody.Builder().add("token", token).build()
            val request = Request.Builder()
                .url("https://oauth2.googleapis.com/revoke")
                .post(body)
                .build()
            httpClient.newCall(request).execute().close()
        }
    }

    private suspend fun fetchAccountEmail(accessToken: String): String? = withContext(Dispatchers.IO) {
        fetchEmailFromDriveAbout(accessToken) ?: fetchEmailFromUserInfo(accessToken)
    }

    private fun fetchEmailFromDriveAbout(accessToken: String): String? = runCatching {
        val request = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/about?fields=user(emailAddress)")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@runCatching null
            val body = response.body?.string().orEmpty()
            CloudSyncJsonCodec.json.decodeFromString<DriveAboutResponse>(body).user?.emailAddress
                ?.takeIf { it.isNotBlank() }
        }
    }.getOrNull()

    private fun fetchEmailFromUserInfo(accessToken: String): String? = runCatching {
        val request = Request.Builder()
            .url("https://www.googleapis.com/oauth2/v3/userinfo")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@runCatching null
            val body = response.body?.string().orEmpty()
            CloudSyncJsonCodec.json.decodeFromString<UserInfoResponse>(body).email
                ?.takeIf { it.isNotBlank() }
        }
    }.getOrNull()

    private fun formatApiException(e: ApiException): String = when (e.statusCode) {
        10 -> "Google OAuth misconfigured (check package name and SHA-1 in Cloud Console)."
        16 -> "Google Drive sign-in was cancelled."
        else -> e.message ?: "Google Play Services auth error (${e.statusCode})."
    }

    @Serializable
    private data class DriveAboutResponse(
        val user: DriveUser? = null,
    )

    @Serializable
    private data class DriveUser(
        val emailAddress: String? = null,
    )

    @Serializable
    private data class UserInfoResponse(
        val email: String? = null,
        @SerialName("email_verified") val emailVerified: Boolean? = null,
    )

    companion object {
        const val DRIVE_APP_DATA_SCOPE = "https://www.googleapis.com/auth/drive.appdata"
        const val EMAIL_SCOPE = "https://www.googleapis.com/auth/userinfo.email"
        const val GOOGLE_ACCOUNT_TYPE = "com.google"

        val REQUESTED_SCOPES: List<Scope> = listOf(
            Scope(DRIVE_APP_DATA_SCOPE),
            Scope(EMAIL_SCOPE),
        )
    }
}

private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { result ->
        if (cont.isActive) cont.resume(result)
    }
    addOnFailureListener { exception ->
        if (cont.isActive) cont.resumeWithException(exception)
    }
    addOnCanceledListener {
        if (cont.isActive) cont.cancel()
    }
}
