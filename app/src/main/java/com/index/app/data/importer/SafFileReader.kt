package com.index.app.data.importer

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads content URIs safely, including virtual Google Drive documents (such as Google Sheets),
 * which throw `FileNotFoundException: File is virtual` when opened via `openInputStream` and
 * are exported via `openTypedAssetFileDescriptor` (typically as `.xlsx` or `text/csv`).
 */
object SafFileReader {

    const val XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    private val preferredFallbackMimes = listOf(
        "text/csv",
        "text/comma-separated-values",
        XLSX_MIME,
        "application/json",
        "text/plain",
    )

    suspend fun readText(context: Context, uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val (bytes, mime) = readRawWithMime(context, uri)
            if (mime?.contains("spreadsheetml", ignoreCase = true) == true ||
                XlsxToCsvConverter.isXlsxZip(bytes)
            ) {
                XlsxToCsvConverter.convert(bytes)
            } else {
                String(bytes, Charsets.UTF_8)
            }
        }
    }

    suspend fun readBytes(context: Context, uri: Uri): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching { readRawWithMime(context, uri).first }
    }

    private fun readRawWithMime(context: Context, uri: Uri): Pair<ByteArray, String?> {
        val resolver = context.contentResolver

        // 1. Standard non-virtual file path
        val directBytes = runCatching {
            resolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull()
        if (directBytes != null) {
            return directBytes to runCatching { resolver.getType(uri) }.getOrNull()
        }

        // 2. Virtual document path (e.g., Google Sheets exported as XLSX or CSV on the fly)
        val advertised = runCatching {
            resolver.getStreamTypes(uri, "*/*")?.toList().orEmpty()
        }.getOrDefault(emptyList())

        val prioritizedAdvertised = advertised.filter { mime ->
            mime.equals("text/csv", ignoreCase = true) ||
                mime.equals("text/comma-separated-values", ignoreCase = true) ||
                mime.equals(XLSX_MIME, ignoreCase = true) ||
                mime.equals("application/json", ignoreCase = true) ||
                mime.equals("text/plain", ignoreCase = true) ||
                mime.startsWith("text/", ignoreCase = true)
        }

        val candidates = (prioritizedAdvertised + preferredFallbackMimes).distinct()
        for (mime in candidates) {
            val exported = runCatching {
                resolver.openTypedAssetFileDescriptor(uri, mime, null)?.use { afd ->
                    afd.createInputStream().use { it.readBytes() }
                }
            }.getOrNull()
            if (exported != null && exported.isNotEmpty()) {
                return exported to mime
            }
        }

        val typesNote = if (advertised.isNotEmpty()) " (types: ${advertised.joinToString()})" else ""
        error(
            "Unable to read selected file$typesNote. If this is a Google Sheet, check your " +
                "network connection or choose File → Download → CSV in Google Sheets.",
        )
    }
}
