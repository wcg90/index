package com.index.app.data.sync

import com.index.app.data.remote.HttpClientFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder

data class RemoteSnapshotFile(
    val fileId: String,
    val headRevisionId: String?,
    val modifiedTime: String?,
    val snapshot: CloudSyncSnapshot,
)

sealed class RemoteFetchResult {
    data class Found(val file: RemoteSnapshotFile) : RemoteFetchResult()
    data object NotFound : RemoteFetchResult()
    data class AuthError(val message: String) : RemoteFetchResult()
    data class NetworkError(val message: String) : RemoteFetchResult()
}

sealed class RemoteUploadResult {
    data class Success(
        val fileId: String,
        val headRevisionId: String?,
    ) : RemoteUploadResult()

    data class Conflict(val message: String) : RemoteUploadResult()
    data class AuthError(val message: String) : RemoteUploadResult()
    data class NetworkError(val message: String) : RemoteUploadResult()
}

interface CloudSyncRemoteStore {
    suspend fun fetchSnapshot(
        accessToken: String,
        cachedFileId: String?,
    ): RemoteFetchResult

    suspend fun uploadSnapshot(
        accessToken: String,
        snapshot: CloudSyncSnapshot,
        existingFileId: String?,
        expectedHeadRevisionId: String?,
    ): RemoteUploadResult
}

/**
 * Direct Google Drive v3 REST API client targeting `appDataFolder` over OkHttp.
 * Uses `headRevisionId` verification before PATCH uploads for optimistic concurrency.
 */
class GoogleDriveAppDataClient(
    private val httpClient: OkHttpClient = HttpClientFactory.okHttpClient,
) : CloudSyncRemoteStore {

    override suspend fun fetchSnapshot(
        accessToken: String,
        cachedFileId: String?,
    ): RemoteFetchResult = withContext(Dispatchers.IO) {
        try {
            val metadata = if (!cachedFileId.isNullOrBlank()) {
                when (val direct = fetchFileMetadata(accessToken, cachedFileId)) {
                    is MetadataLookup.Found -> direct.file
                    MetadataLookup.NotFound -> {
                        when (val listed = findSyncFileMetadata(accessToken)) {
                            is MetadataLookup.Found -> listed.file
                            MetadataLookup.NotFound -> return@withContext RemoteFetchResult.NotFound
                            is MetadataLookup.AuthError -> return@withContext RemoteFetchResult.AuthError(listed.message)
                            is MetadataLookup.NetworkError -> return@withContext RemoteFetchResult.NetworkError(listed.message)
                        }
                    }
                    is MetadataLookup.AuthError -> return@withContext RemoteFetchResult.AuthError(direct.message)
                    is MetadataLookup.NetworkError -> return@withContext RemoteFetchResult.NetworkError(direct.message)
                }
            } else {
                when (val listed = findSyncFileMetadata(accessToken)) {
                    is MetadataLookup.Found -> listed.file
                    MetadataLookup.NotFound -> return@withContext RemoteFetchResult.NotFound
                    is MetadataLookup.AuthError -> return@withContext RemoteFetchResult.AuthError(listed.message)
                    is MetadataLookup.NetworkError -> return@withContext RemoteFetchResult.NetworkError(listed.message)
                }
            }

            downloadSnapshotContent(accessToken, metadata)
        } catch (e: IOException) {
            RemoteFetchResult.NetworkError(e.message ?: "Network error while reading Drive sync file.")
        } catch (e: Exception) {
            RemoteFetchResult.NetworkError(e.message ?: "Failed to read Drive sync file.")
        }
    }

    override suspend fun uploadSnapshot(
        accessToken: String,
        snapshot: CloudSyncSnapshot,
        existingFileId: String?,
        expectedHeadRevisionId: String?,
    ): RemoteUploadResult = withContext(Dispatchers.IO) {
        try {
            val payloadJson = CloudSyncJsonCodec.json.encodeToString(snapshot)
            if (existingFileId.isNullOrBlank()) {
                return@withContext createSnapshotFile(accessToken, payloadJson)
            }

            // Optimistic concurrency check: verify headRevisionId hasn't changed since fetch.
            when (val current = fetchFileMetadata(accessToken, existingFileId)) {
                MetadataLookup.NotFound -> {
                    return@withContext RemoteUploadResult.Conflict("Remote sync file was removed or replaced.")
                }
                is MetadataLookup.AuthError -> {
                    return@withContext RemoteUploadResult.AuthError(current.message)
                }
                is MetadataLookup.NetworkError -> {
                    return@withContext RemoteUploadResult.NetworkError(current.message)
                }
                is MetadataLookup.Found -> {
                    val remoteRev = current.file.headRevisionId
                    if (expectedHeadRevisionId != null && remoteRev != null && remoteRev != expectedHeadRevisionId) {
                        return@withContext RemoteUploadResult.Conflict("Remote sync file updated by another device.")
                    }
                }
            }

            patchSnapshotFile(accessToken, existingFileId, payloadJson)
        } catch (e: IOException) {
            RemoteUploadResult.NetworkError(e.message ?: "Network error while uploading to Drive.")
        } catch (e: Exception) {
            RemoteUploadResult.NetworkError(e.message ?: "Failed to upload sync file to Drive.")
        }
    }

    private sealed class MetadataLookup {
        data class Found(val file: DriveFileMetadata) : MetadataLookup()
        data object NotFound : MetadataLookup()
        data class AuthError(val message: String) : MetadataLookup()
        data class NetworkError(val message: String) : MetadataLookup()
    }

    private fun fetchFileMetadata(accessToken: String, fileId: String): MetadataLookup {
        val request = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files/$fileId?fields=id,headRevisionId,modifiedTime,trashed")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        httpClient.newCall(request).execute().use { response ->
            return when (response.code) {
                200 -> {
                    val body = response.body?.string().orEmpty()
                    val meta = CloudSyncJsonCodec.json.decodeFromString<DriveFileMetadata>(body)
                    if (meta.trashed == true) MetadataLookup.NotFound else MetadataLookup.Found(meta)
                }
                404 -> MetadataLookup.NotFound
                401, 403 -> MetadataLookup.AuthError("Google Drive authorization expired or denied (${response.code}).")
                else -> MetadataLookup.NetworkError("Drive metadata error (HTTP ${response.code}).")
            }
        }
    }

    private fun findSyncFileMetadata(accessToken: String): MetadataLookup {
        val query = URLEncoder.encode("name = '$SYNC_FILE_NAME' and trashed = false", Charsets.UTF_8.name())
        val url = "https://www.googleapis.com/drive/v3/files" +
            "?spaces=appDataFolder&q=$query&fields=files(id,headRevisionId,modifiedTime,trashed)" +
            "&orderBy=modifiedTime%20desc&pageSize=10"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        httpClient.newCall(request).execute().use { response ->
            return when (response.code) {
                200 -> {
                    val body = response.body?.string().orEmpty()
                    val list = CloudSyncJsonCodec.json.decodeFromString<DriveFileListResponse>(body)
                    val first = list.files.firstOrNull { it.trashed != true }
                    if (first != null) MetadataLookup.Found(first) else MetadataLookup.NotFound
                }
                401, 403 -> MetadataLookup.AuthError("Google Drive authorization expired or denied (${response.code}).")
                else -> MetadataLookup.NetworkError("Drive list error (HTTP ${response.code}).")
            }
        }
    }

    private fun downloadSnapshotContent(
        accessToken: String,
        metadata: DriveFileMetadata,
    ): RemoteFetchResult {
        val request = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files/${metadata.id}?alt=media")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        httpClient.newCall(request).execute().use { response ->
            return when (response.code) {
                200 -> {
                    val raw = response.body?.string().orEmpty()
                    val snapshot = if (raw.isBlank()) {
                        CloudSyncSnapshot()
                    } else {
                        CloudSyncJsonCodec.json.decodeFromString<CloudSyncSnapshot>(raw)
                    }
                    RemoteFetchResult.Found(
                        RemoteSnapshotFile(
                            fileId = metadata.id,
                            headRevisionId = metadata.headRevisionId,
                            modifiedTime = metadata.modifiedTime,
                            snapshot = snapshot,
                        ),
                    )
                }
                404 -> RemoteFetchResult.NotFound
                401, 403 -> RemoteFetchResult.AuthError("Google Drive authorization expired or denied (${response.code}).")
                else -> RemoteFetchResult.NetworkError("Drive download error (HTTP ${response.code}).")
            }
        }
    }

    private fun createSnapshotFile(
        accessToken: String,
        payloadJson: String,
    ): RemoteUploadResult {
        val metadataJson = CloudSyncJsonCodec.json.encodeToString(
            DriveCreateMetadata(
                name = SYNC_FILE_NAME,
                parents = listOf("appDataFolder"),
            ),
        )
        val multipartBody = MultipartBody.Builder()
            .setType("multipart/related".toMediaType())
            .addPart(metadataJson.toRequestBody(JSON_MEDIA_TYPE))
            .addPart(payloadJson.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val request = Request.Builder()
            .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,headRevisionId")
            .header("Authorization", "Bearer $accessToken")
            .post(multipartBody)
            .build()

        httpClient.newCall(request).execute().use { response ->
            return parseUploadResponse(response.code, response.body?.string().orEmpty())
        }
    }

    private fun patchSnapshotFile(
        accessToken: String,
        fileId: String,
        payloadJson: String,
    ): RemoteUploadResult {
        val request = Request.Builder()
            .url("https://www.googleapis.com/upload/drive/v3/files/$fileId?uploadType=media&fields=id,headRevisionId")
            .header("Authorization", "Bearer $accessToken")
            .patch(payloadJson.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        httpClient.newCall(request).execute().use { response ->
            return parseUploadResponse(response.code, response.body?.string().orEmpty())
        }
    }

    private fun parseUploadResponse(code: Int, body: String): RemoteUploadResult = when (code) {
        in 200..299 -> {
            val meta = CloudSyncJsonCodec.json.decodeFromString<DriveFileMetadata>(body)
            RemoteUploadResult.Success(fileId = meta.id, headRevisionId = meta.headRevisionId)
        }
        409, 412 -> RemoteUploadResult.Conflict("Remote Drive conflict (HTTP $code).")
        401, 403 -> RemoteUploadResult.AuthError("Google Drive authorization expired or denied ($code).")
        else -> RemoteUploadResult.NetworkError("Drive upload error (HTTP $code).")
    }

    @Serializable
    private data class DriveFileListResponse(
        val files: List<DriveFileMetadata> = emptyList(),
    )

    @Serializable
    private data class DriveFileMetadata(
        val id: String,
        val headRevisionId: String? = null,
        val modifiedTime: String? = null,
        val trashed: Boolean? = null,
    )

    @Serializable
    private data class DriveCreateMetadata(
        val name: String,
        val parents: List<String>,
    )

    companion object {
        const val SYNC_FILE_NAME = "index-cloud-sync-v1.json"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
