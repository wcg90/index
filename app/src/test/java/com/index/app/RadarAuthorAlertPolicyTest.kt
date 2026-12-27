package com.index.app

import com.index.app.data.radar.RadarSyncEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class RadarAuthorAlertPolicyTest {

    private val today = LocalDate.of(2026, 6, 15)

    @Test
    fun baselineCheck_oldRelease_doesNotAlert() {
        assertFalse(
            RadarSyncEngine.shouldAlertAuthorRelease(
                previousKnownTitle = null,
                latestTitle = "Old Backlist Book",
                releaseDate = "2020-05-01",
                today = today,
            ),
        )
    }

    @Test
    fun baselineCheck_recentReleaseWithin30Days_alerts() {
        assertTrue(
            RadarSyncEngine.shouldAlertAuthorRelease(
                previousKnownTitle = null,
                latestTitle = "Recent Book",
                releaseDate = "2026-06-01",
                today = today,
            ),
        )
    }

    @Test
    fun baselineCheck_upcomingRelease_alerts() {
        assertTrue(
            RadarSyncEngine.shouldAlertAuthorRelease(
                previousKnownTitle = null,
                latestTitle = "Upcoming Book",
                releaseDate = "2026-10-12",
                today = today,
            ),
        )
    }

    @Test
    fun baselineCheck_yearOnlyOrUnparseableDate_doesNotAlert() {
        assertFalse(
            RadarSyncEngine.shouldAlertAuthorRelease(
                previousKnownTitle = null,
                latestTitle = "Year Only Book",
                releaseDate = "2020",
                today = today,
            ),
        )
    }

    @Test
    fun existingBaseline_sameTitleDifferentCase_doesNotAlert() {
        assertFalse(
            RadarSyncEngine.shouldAlertAuthorRelease(
                previousKnownTitle = "Old Book",
                latestTitle = "  old book  ",
                releaseDate = "2026-06-01",
                today = today,
            ),
        )
    }

    @Test
    fun existingBaseline_newTitleWithDate_alerts() {
        assertTrue(
            RadarSyncEngine.shouldAlertAuthorRelease(
                previousKnownTitle = "Old Book",
                latestTitle = "Brand New Sequel",
                releaseDate = "2026-08-20",
                today = today,
            ),
        )
    }

    @Test
    fun missingDateOrBlankTitle_doesNotAlert() {
        assertFalse(
            RadarSyncEngine.shouldAlertAuthorRelease(
                previousKnownTitle = "Old Book",
                latestTitle = "New Book",
                releaseDate = null,
                today = today,
            ),
        )
        assertFalse(
            RadarSyncEngine.shouldAlertAuthorRelease(
                previousKnownTitle = "Old Book",
                latestTitle = "   ",
                releaseDate = "2026-08-20",
                today = today,
            ),
        )
    }

    @Test
    fun hardcoverBookUrl_formatsValidSlugAndRejectsBlank() {
        assertEquals(
            "https://hardcover.app/books/wind-and-truth",
            RadarSyncEngine.hardcoverBookUrl("wind-and-truth"),
        )
        assertNull(RadarSyncEngine.hardcoverBookUrl("   "))
        assertNull(RadarSyncEngine.hardcoverBookUrl(null))
    }
}
