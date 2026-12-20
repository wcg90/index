package com.index.app

import com.index.app.data.remote.HardcoverClient
import com.index.app.data.remote.LibbyLinks
import com.index.app.data.remote.OverDriveClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OverDriveThunderParserTest {

    @Test
    fun matchesByIsbnAndSeparatesEbookAndAudiobook() {
        val json = """
            {
              "items": [
                {
                  "id": "5695889",
                  "title": "Project Hail Mary",
                  "firstCreatorName": "Andy Weir",
                  "type": { "id": "ebook", "name": "eBook" },
                  "isAvailable": true,
                  "availableCopies": 3,
                  "ownedCopies": 12,
                  "holdsCount": 0,
                  "formats": [
                    {
                      "id": "ebook-overdrive",
                      "identifiers": [{ "type": "ISBN", "value": "9780593135204" }]
                    }
                  ]
                },
                {
                  "id": "5695890",
                  "title": "Project Hail Mary",
                  "firstCreatorName": "Andy Weir",
                  "type": { "id": "audiobook", "name": "Audiobook" },
                  "isAvailable": false,
                  "availableCopies": 0,
                  "ownedCopies": 6,
                  "holdsCount": 14,
                  "estimatedWaitDays": 28,
                  "isbn": "9780593135204"
                },
                {
                  "id": "9999999",
                  "title": "Unrelated Book",
                  "firstCreatorName": "Someone Else",
                  "type": { "id": "ebook", "name": "eBook" },
                  "isAvailable": true,
                  "availableCopies": 5
                }
              ]
            }
        """.trimIndent()

        val result = OverDriveClient.parseThunderResponse(
            jsonBody = json,
            libraryKey = "gadd",
            targetIsbn13 = "9780593135204",
            targetTitle = "Project Hail Mary",
            targetAuthor = "Andy Weir",
            nowEpochMs = 1_700_000_000_000L,
        )

        assertNotNull(result.ebook)
        assertTrue(result.ebook?.isAvailable == true)
        assertEquals(3, result.ebook?.availableCopies)
        assertEquals("5695889", result.ebook?.overdriveId)

        assertNotNull(result.audiobook)
        assertFalse(result.audiobook?.isAvailable == true)
        assertEquals(14, result.audiobook?.holdsCount)
        assertEquals(28, result.audiobook?.estimatedWaitDays)
        assertEquals("5695890", result.audiobook?.overdriveId)

        assertEquals(
            "eBook: Available (3) · Audio: 14 holds (~28d)",
            OverDriveClient.formatStatusSummary(result),
        )
        assertEquals(
            "https://libbyapp.com/library/gadd/everything/page-1/5695889",
            LibbyLinks.titleUrl("gadd", "5695889"),
        )
    }

    @Test
    fun fallsBackToNormalizedTitleAndAuthorAndStripsBearerPrefix() {
        val json = """
            {
              "items": [
                {
                  "id": "111222",
                  "title": "Dune: Deluxe Edition",
                  "firstCreatorName": "Frank Herbert",
                  "type": { "id": "ebook" },
                  "isAvailable": false,
                  "availableCopies": 0,
                  "ownedCopies": 4,
                  "holdsCount": 2
                }
              ]
            }
        """.trimIndent()

        val result = OverDriveClient.parseThunderResponse(
            jsonBody = json,
            libraryKey = "afpls",
            targetIsbn13 = null,
            targetTitle = "Dune",
            targetAuthor = "Frank Herbert",
        )
        assertNotNull(result.ebook)
        assertEquals("111222", result.ebook?.overdriveId)
        assertEquals("https://libbyapp.com/library/afpls/everything/page-1/111222", LibbyLinks.titleUrl("afpls", "111222"))

        assertEquals("abc123token", HardcoverClient.normalizeToken("Bearer abc123token"))
        assertEquals("abc123token", HardcoverClient.normalizeToken("  bearer Bearer abc123token  "))
    }
}
