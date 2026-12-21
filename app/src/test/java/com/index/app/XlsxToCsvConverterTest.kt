package com.index.app

import com.index.app.data.importer.BulkTitleParser
import com.index.app.data.importer.XlsxToCsvConverter
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchShelf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class XlsxToCsvConverterTest {

    @Test
    fun convertsSparseXlsxWithSharedStringsNumbersAndCommasIntoAlignedCsv() {
        val sharedStringsXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <si><t>title</t></si>
              <si><t>year</t></si>
              <si><t>media_type</t></si>
              <si><t>source</t></si>
              <si><t>tmdb_id</t></si>
              <si><t>status</t></si>
              <si><t>Crystal Lake</t></si>
              <si><t>TV</t></si>
              <si><t>Google TV Watchlist</t></si>
              <si><t>watchlist</t></si>
              <si><t>Cape Fear</t></si>
              <si><t>Sofa Export</t></si>
              <si><t>finished</t></si>
              <si><t>Hello, World</t></si>
              <si><t>MOVIE</t></si>
            </sst>
        """.trimIndent()

        // Row 2 has sparse blank cells B2 (year) and E2 (tmdb_id).
        // Row 3 has numeric tmdb_id as float "277439.0".
        // Row 4 has a comma inside the title.
        val sheet1Xml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="s"><v>0</v></c>
                  <c r="B1" t="s"><v>1</v></c>
                  <c r="C1" t="s"><v>2</v></c>
                  <c r="D1" t="s"><v>3</v></c>
                  <c r="E1" t="s"><v>4</v></c>
                  <c r="F1" t="s"><v>5</v></c>
                </row>
                <row r="2">
                  <c r="A2" t="s"><v>6</v></c>
                  <c r="C2" t="s"><v>7</v></c>
                  <c r="D2" t="s"><v>8</v></c>
                  <c r="F2" t="s"><v>9</v></c>
                </row>
                <row r="3">
                  <c r="A3" t="s"><v>10</v></c>
                  <c r="C3" t="s"><v>7</v></c>
                  <c r="D3" t="s"><v>11</v></c>
                  <c r="E3"><v>277439.0</v></c>
                  <c r="F3" t="s"><v>12</v></c>
                </row>
                <row r="4">
                  <c r="A4" t="inlineStr"><is><t>Hello, World</t></is></c>
                  <c r="B4"><v>2026.0</v></c>
                  <c r="C4" t="s"><v>14</v></c>
                  <c r="D4" t="s"><v>8</v></c>
                  <c r="F4" t="s"><v>9</v></c>
                </row>
              </sheetData>
            </worksheet>
        """.trimIndent()

        val bytes = buildZip(
            mapOf(
                "xl/sharedStrings.xml" to sharedStringsXml,
                "xl/worksheets/sheet1.xml" to sheet1Xml,
            ),
        )

        assertTrue(XlsxToCsvConverter.isXlsxZip(bytes))
        val csv = XlsxToCsvConverter.convert(bytes)
        val parsed = BulkTitleParser.parseAuto(csv)

        assertEquals(3, parsed.size)

        assertEquals("Crystal Lake", parsed[0].title)
        assertNull(parsed[0].year)
        assertEquals(MediaType.TV, parsed[0].mediaTypeHint)
        assertTrue(parsed[0].onGoogleTv)
        assertEquals(WatchShelf.WATCHLIST, parsed[0].shelf)

        assertEquals("Cape Fear", parsed[1].title)
        assertEquals(MediaType.TV, parsed[1].mediaTypeHint)
        assertEquals(277439, parsed[1].tmdbId)
        assertEquals(WatchShelf.WATCHED, parsed[1].shelf)
        assertFalse(parsed[1].onGoogleTv)

        assertEquals("Hello, World", parsed[2].title)
        assertEquals(2026, parsed[2].year)
        assertEquals(MediaType.MOVIE, parsed[2].mediaTypeHint)
        assertTrue(parsed[2].onGoogleTv)
    }

    private fun buildZip(files: Map<String, String>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zip ->
            files.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return bos.toByteArray()
    }
}
