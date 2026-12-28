package com.index.app

import com.index.app.domain.model.CompletionHistoryHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class CompletionHistoryHelperTest {

    private fun epochFor(date: String, hour: Int = 12): Long =
        LocalDate.parse(date).atTime(hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    @Test
    fun fallsBackToLegacyPrimaryDateWhenJsonIsNull() {
        val d1 = epochFor("2025-06-14")
        assertEquals(listOf(d1), CompletionHistoryHelper.effectiveDates(null, d1))
        assertEquals(1, CompletionHistoryHelper.completionCount(null, d1, isCompletedShelf = true))
        assertEquals(emptyList<Long>(), CompletionHistoryHelper.effectiveDates(null, null))
        assertEquals(1, CompletionHistoryHelper.completionCount(null, null, isCompletedShelf = true))
        assertEquals(0, CompletionHistoryHelper.completionCount(null, null, isCompletedShelf = false))
    }

    @Test
    fun addsRemovesAndSortsCompletionDates() {
        val d1 = epochFor("2024-03-01")
        val d2 = epochFor("2025-08-15")
        val d3 = epochFor("2026-12-27")

        val (jsonAfterFirstAdd, latest1) = CompletionHistoryHelper.addCompletionDate(null, d2, d1)
        assertEquals(listOf(d1, d2), CompletionHistoryHelper.decodeDates(jsonAfterFirstAdd))
        assertEquals(d2, latest1)

        val (jsonAfterSecondAdd, latest2) = CompletionHistoryHelper.addCompletionDate(jsonAfterFirstAdd, latest1, d3)
        assertEquals(listOf(d1, d2, d3), CompletionHistoryHelper.decodeDates(jsonAfterSecondAdd))
        assertEquals(d3, latest2)

        val (jsonAfterRemoveLast, latestAfterRemove) = CompletionHistoryHelper.removeCompletionDateAt(
            existingJson = jsonAfterSecondAdd,
            existingPrimaryDate = latest2,
            indexInAscendingList = 2,
        )
        assertEquals(listOf(d1, d2), CompletionHistoryHelper.decodeDates(jsonAfterRemoveLast))
        assertEquals(d2, latestAfterRemove)

        val (jsonEmpty, latestEmpty) = CompletionHistoryHelper.removeCompletionDateAt(
            existingJson = CompletionHistoryHelper.encodeDates(listOf(d1)),
            existingPrimaryDate = d1,
            indexInAscendingList = 0,
        )
        assertNull(jsonEmpty)
        assertNull(latestEmpty)
    }

    @Test
    fun recordCompletionIfNewDayPreventsSameDayDuplicateAndAppendsNewDay() {
        val morning = epochFor("2026-12-27", hour = 9)
        val evening = epochFor("2026-12-27", hour = 21)
        val nextDay = epochFor("2026-12-28", hour = 10)

        val (sameDayJson, sameDayLatest) = CompletionHistoryHelper.recordCompletionIfNewDay(
            existingJson = null,
            existingPrimaryDate = morning,
            nowEpochMs = evening,
            zoneId = ZoneOffset.UTC,
        )
        assertEquals(listOf(morning), CompletionHistoryHelper.decodeDates(sameDayJson))
        assertEquals(morning, sameDayLatest)

        val (nextDayJson, nextDayLatest) = CompletionHistoryHelper.recordCompletionIfNewDay(
            existingJson = sameDayJson,
            existingPrimaryDate = sameDayLatest,
            nowEpochMs = nextDay,
            zoneId = ZoneOffset.UTC,
        )
        assertEquals(listOf(morning, nextDay), CompletionHistoryHelper.decodeDates(nextDayJson))
        assertEquals(nextDay, nextDayLatest)
    }

    @Test
    fun updateLatestDateAndMergeDatesByDayWorkCleanly() {
        val d1 = epochFor("2024-01-10")
        val d2 = epochFor("2025-05-20")
        val d3 = epochFor("2026-07-04")
        val d2LaterSameDay = epochFor("2025-05-20", hour = 22)

        val existingJson = CompletionHistoryHelper.encodeDates(listOf(d1, d2))
        val (updatedJson, updatedLatest) = CompletionHistoryHelper.updateLatestDate(existingJson, d2, d3)
        assertEquals(listOf(d1, d3), CompletionHistoryHelper.decodeDates(updatedJson))
        assertEquals(d3, updatedLatest)

        val (clearedJson, clearedLatest) = CompletionHistoryHelper.updateLatestDate(updatedJson, updatedLatest, null)
        assertEquals(listOf(d1), CompletionHistoryHelper.decodeDates(clearedJson))
        assertEquals(d1, clearedLatest)

        val (mergedJson, mergedLatest) = CompletionHistoryHelper.mergeDatesByDay(
            listOf(listOf(d1, d2), listOf(d2LaterSameDay, d3)),
            zoneId = ZoneOffset.UTC,
        )
        assertEquals(listOf(d1, d2LaterSameDay, d3), CompletionHistoryHelper.decodeDates(mergedJson))
        assertEquals(d3, mergedLatest)
    }
}
