package com.index.app.domain.model

import com.index.app.data.remote.HttpClientFactory
import kotlinx.serialization.encodeToString
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Helper for managing per-item completion history (watch dates for Movies/TV and finish dates
 * for Books) stored in the nullable `completedDatesJson` column as a sorted JSON array of
 * epoch-millisecond timestamps.
 *
 * Legacy items where `completedDatesJson` is null fall back cleanly to the single primary
 * timestamp column (`finishedAtEpochMs` / `watchedAtEpochMs`).
 */
object CompletionHistoryHelper {

    fun decodeDates(rawJson: String?): List<Long> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return runCatching {
            HttpClientFactory.json.decodeFromString<List<Long>>(rawJson)
        }.getOrDefault(emptyList())
            .filter { it > 0L }
            .sorted()
    }

    fun encodeDates(dates: List<Long>): String? {
        val clean = dates.filter { it > 0L }.sorted()
        return if (clean.isEmpty()) null else HttpClientFactory.json.encodeToString(clean)
    }

    fun effectiveDates(
        completedDatesJson: String?,
        primaryDateEpochMs: Long?,
    ): List<Long> {
        if (!completedDatesJson.isNullOrBlank()) {
            return decodeDates(completedDatesJson)
        }
        return listOfNotNull(primaryDateEpochMs?.takeIf { it > 0L })
    }

    fun completionCount(
        completedDatesJson: String?,
        primaryDateEpochMs: Long?,
        isCompletedShelf: Boolean,
    ): Int {
        val count = effectiveDates(completedDatesJson, primaryDateEpochMs).size
        return if (count > 0) count else if (isCompletedShelf) 1 else 0
    }

    fun addCompletionDate(
        existingJson: String?,
        existingPrimaryDate: Long?,
        newDateEpochMs: Long,
    ): Pair<String?, Long?> {
        val updated = effectiveDates(existingJson, existingPrimaryDate).toMutableList()
        if (newDateEpochMs > 0L) {
            updated.add(newDateEpochMs)
        }
        val sorted = updated.sorted()
        return encodeDates(sorted) to sorted.lastOrNull()
    }

    fun recordCompletionIfNewDay(
        existingJson: String?,
        existingPrimaryDate: Long?,
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Pair<String?, Long?> {
        val existing = effectiveDates(existingJson, existingPrimaryDate)
        if (nowEpochMs <= 0L) {
            return encodeDates(existing) to existing.lastOrNull()
        }
        val targetDay = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
        val hasSameDay = existing.any { ts ->
            Instant.ofEpochMilli(ts).atZone(zoneId).toLocalDate() == targetDay
        }
        if (hasSameDay) {
            return encodeDates(existing) to existing.lastOrNull()
        }
        val updated = (existing + nowEpochMs).sorted()
        return encodeDates(updated) to updated.lastOrNull()
    }

    fun removeCompletionDateAt(
        existingJson: String?,
        existingPrimaryDate: Long?,
        indexInAscendingList: Int,
    ): Pair<String?, Long?> {
        val remaining = effectiveDates(existingJson, existingPrimaryDate).toMutableList()
        if (indexInAscendingList in remaining.indices) {
            remaining.removeAt(indexInAscendingList)
        }
        return encodeDates(remaining) to remaining.lastOrNull()
    }

    fun updateLatestDate(
        existingJson: String?,
        existingPrimaryDate: Long?,
        newLatestDateEpochMs: Long?,
    ): Pair<String?, Long?> {
        val existing = effectiveDates(existingJson, existingPrimaryDate).toMutableList()
        if (newLatestDateEpochMs == null || newLatestDateEpochMs <= 0L) {
            if (existing.isNotEmpty()) {
                existing.removeAt(existing.lastIndex)
            }
            return encodeDates(existing) to existing.lastOrNull()
        }
        if (existing.isEmpty()) {
            existing.add(newLatestDateEpochMs)
        } else {
            existing[existing.lastIndex] = newLatestDateEpochMs
        }
        val sorted = existing.sorted()
        return encodeDates(sorted) to sorted.lastOrNull()
    }

    fun mergeDatesByDay(
        dateLists: List<List<Long>>,
        zoneId: ZoneId = ZoneOffset.UTC,
    ): Pair<String?, Long?> {
        val byDay = mutableMapOf<LocalDate, Long>()
        for (list in dateLists) {
            for (ts in list) {
                if (ts <= 0L) continue
                val day = runCatching {
                    Instant.ofEpochMilli(ts).atZone(zoneId).toLocalDate()
                }.getOrNull() ?: continue
                val existing = byDay[day]
                if (existing == null || ts > existing) {
                    byDay[day] = ts
                }
            }
        }
        val merged = byDay.values.sorted()
        return encodeDates(merged) to merged.lastOrNull()
    }
}
