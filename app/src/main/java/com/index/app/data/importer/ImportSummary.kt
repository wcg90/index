package com.index.app.data.importer

data class ImportSummary(
    val sourceName: String,
    val totalParsed: Int,
    val importedCount: Int,
    val duplicateCount: Int,
    val unmatchedCount: Int = 0,
    val failedCount: Int = 0,
) {
    fun toDisplayMessage(): String = buildString {
        append("$sourceName: imported $importedCount of $totalParsed")
        if (duplicateCount > 0) append(", $duplicateCount skipped as duplicates")
        if (unmatchedCount > 0) append(", $unmatchedCount unmatched on TMDB")
        if (failedCount > 0) append(", $failedCount failed")
        append(".")
    }
}
