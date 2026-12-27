package com.index.app.data.sync

import android.accounts.Account
import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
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
import kotlinx.serialization.Serializable
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest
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
    suspend fun authorize(accountEmail: String?, activity: Activity? = null): DriveAuthResult
    suspend fun handleConsentIntent(
        data: Intent?,
        fallbackEmail: String?,
        resultCode: Int = Activity.RESULT_OK,
        activity: Activity? = null,
    ): DriveAuthResult
    suspend fun revokeAccess(accountEmail: String?): Result<Unit>
}

class PlayServicesDriveAuthClient(
    context: Context,
    private val httpClient: OkHttpClient = HttpClientFactory.okHttpClient,
) : DriveAuthProvider {

    private val appContext: Context = context.applicationContext
    private val appAuthClient: AuthorizationClient = Identity.getAuthorizationClient(appContext)
    @Volatile
    private var lastAccessToken: String? = null

    private fun clientFor(activity: Activity?): AuthorizationClient =
        if (activity != null) Identity.getAuthorizationClient(activity) else appAuthClient

    override suspend fun authorize(accountEmail: String?, activity: Activity?): DriveAuthResult {
        val builder = AuthorizationRequest.builder()
            .setRequestedScopes(REQUESTED_SCOPES)
        if (!accountEmail.isNullOrBlank()) {
            builder.setAccount(Account(accountEmail, GOOGLE_ACCOUNT_TYPE))
        }
        return try {
            val result = clientFor(activity).authorize(builder.build()).awaitTask()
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

    override suspend fun handleConsentIntent(
        data: Intent?,
        fallbackEmail: String?,
        resultCode: Int,
        activity: Activity?,
    ): DriveAuthResult {
        if (data == null) {
            return DriveAuthResult.Error(
                message = "Google Drive sign-in was cancelled (resultCode=$resultCode, no status data). " +
                    getSigningInfoSummary(),
                needsReauth = false,
            )
        }
        return try {
            // Always parse intent data — Play Services embeds the real Status even on RESULT_CANCELED.
            val result = clientFor(activity).getAuthorizationResultFromIntent(data)
            val token = result.accessToken
            if (token.isNullOrBlank()) {
                DriveAuthResult.Error(
                    "Google Drive did not return an access token (resultCode=$resultCode).",
                    needsReauth = true,
                )
            } else {
                lastAccessToken = token
                val email = fetchAccountEmail(token) ?: fallbackEmail?.takeIf { it.isNotBlank() }
                DriveAuthResult.Authorized(accessToken = token, accountEmail = email)
            }
        } catch (e: ApiException) {
            DriveAuthResult.Error(
                message = formatApiException(e, resultCode = resultCode),
                needsReauth = true,
            )
        } catch (e: Exception) {
            DriveAuthResult.Error(
                message = "${e.message ?: "Failed to complete Google Drive authorization."} (resultCode=$resultCode)",
                needsReauth = true,
            )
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
        fetchEmailFromDriveAbout(accessToken)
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

    private fun formatApiException(e: ApiException, resultCode: Int? = null): String {
        val statusMsg = e.statusMessage?.takeIf { it.isNotBlank() }
        val resultSuffix = if (resultCode != null) ", resultCode=$resultCode" else ""
        val base = when (e.statusCode) {
            10 -> "Google OAuth misconfigured (code 10${resultSuffix}${statusMsg?.let { ": $it" } ?: ""})."
            16 -> "Google Drive authorization canceled (code 16${resultSuffix}${statusMsg?.let { ": $it" } ?: ""})."
            else -> "Google Play Services auth error (code ${e.statusCode}${resultSuffix}${statusMsg?.let { ": $it" } ?: ""})."
        }
        return if (e.statusCode in DIAGNOSTIC_ERROR_CODES) {
            "$base\n${getSigningInfoSummary()}"
        } else {
            base
        }
    }

    private fun getSigningInfoSummary(): String = runCatching {
        val pkgName = appContext.packageName
        val pm = appContext.packageManager
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pm.getPackageInfo(pkgName, PackageManager.GET_SIGNING_CERTIFICATES)
            val signingInfo = info.signingInfo
            if (signingInfo == null) {
                emptyArray()
            } else if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkgName, PackageManager.GET_SIGNATURES).signatures ?: emptyArray()
        }
        val sha1 = signatures.firstOrNull()?.toByteArray()?.let { bytes ->
            MessageDigest.getInstance("SHA-1").digest(bytes)
                .joinToString(":") { "%02X".format(it) }
        } ?: "unknown"
        "Package: $pkgName\nApp SHA-1: $sha1"
    }.getOrElse { "Package: ${appContext.packageName} (SHA-1 unavailable)" }

    @Serializable
    private data class DriveAboutResponse(
        val user: DriveUser? = null,
    )

    @Serializable
    private data class DriveUser(
        val emailAddress: String? = null,
    )

    companion object {
        const val DRIVE_APP_DATA_SCOPE = "https://www.googleapis.com/auth/drive.appdata"
        const val GOOGLE_ACCOUNT_TYPE = "com.google"

        private val DIAGNOSTIC_ERROR_CODES = setOf(8, 10, 16, 12500, 28444)

        val REQUESTED_SCOPES: List<Scope> = listOf(
            Scope(DRIVE_APP_DATA_SCOPE),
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
