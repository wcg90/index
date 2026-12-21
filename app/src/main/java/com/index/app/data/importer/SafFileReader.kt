package com.index.app.data.importer

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads content URIs safely, including virtual Google Drive documents (such as Google Sheets),
 * which throw `FileNotFoundException: File is virtual` when opened via `openInputStream`.
 */
object SafFileReader {

    private val preferredFallbackMimes = listOf(
        "text/csv",
        "text/comma-separated-values",
        "application/json",
        "text/plain",
    )

    suspend fun readText(context: Context, uri: Uri): Result<String> =
        readBytes(context, uri).map { String(it, Charsets.UTF_8) }

    suspend fun readBytes(context: Context, uri: Uri): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver

            // 1. Standard non-virtual file path
            val directBytes = runCatching {
                resolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()
            if (directBytes != null) {
                return@runCatching directBytes
            }

            // 2. Virtual document path (e.g., Google Sheets exported as CSV on the fly)
            val advertised = runCatching {
                resolver.getStreamTypes(uri, "*/*")?.toList().orEmpty()
            }.getOrDefault(emptyList())

            val matchingAdvertised = advertised.filter { mime ->
                mime.equals("text/csv", ignoreCase = true) ||
                    mime.equals("text/comma-separated-values", ignoreCase = true) ||
                    mime.equals("application/json", ignoreCase = true) ||
                    mime.equals("text/plain", ignoreCase = true) ||
                    mime.startsWith("text/", ignoreCase = true)
            }

            val candidates = (matchingAdvertised + preferredFallbackMimes).distinct()
            for (mime in candidates) {
                val exported = runCatching {
                    resolver.openTypedAssetFileDescriptor(uri, mime, null)?.use { afd ->
                        afd.createInputStream().use { it.readBytes() }
                    }
                }.getOrNull()
                if (exported != null && exported.isNotEmpty()) {
                    return@runCatching exported
                }
            }

            error(
                "Unable to read selected file (if it is a Google Sheet, check your network " +
                    "connection or download it as CSV first).",
            )
        }
    }
}
