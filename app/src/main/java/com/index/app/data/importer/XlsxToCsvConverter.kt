package com.index.app.data.importer

import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Zero-dependency `.xlsx` -> RFC-4180 CSV converter for reading Google Sheets virtual exports
 * (`application/vnd.openxmlformats-officedocument.spreadsheetml.sheet`) and local `.xlsx` files.
 */
object XlsxToCsvConverter {

    private val wholeNumberFloatRegex = Regex("""^(-?\d+)\.0+$""")
    private val cellRefLettersRegex = Regex("""^([A-Za-z]+)""")

    fun isXlsxZip(bytes: ByteArray): Boolean {
        if (bytes.size < 4 || bytes[0] != 0x50.toByte() || bytes[1] != 0x4B.toByte()) return false
        return runCatching {
            ZipInputStream(bytes.inputStream()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (entry.name.startsWith("xl/worksheets/", ignoreCase = true)) {
                        return@use true
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
                false
            }
        }.getOrDefault(false)
    }

    fun convert(bytes: ByteArray): String {
        var sharedStringsXml: String? = null
        val worksheets = sortedMapOf<String, String>()

        ZipInputStream(bytes.inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val lower = entry.name.lowercase(Locale.ROOT)
                    when {
                        lower == "xl/sharedstrings.xml" -> {
                            sharedStringsXml = zip.bufferedReader(Charsets.UTF_8).readText()
                        }
                        lower.startsWith("xl/worksheets/sheet") && lower.endsWith(".xml") -> {
                            worksheets[entry.name] = zip.bufferedReader(Charsets.UTF_8).readText()
                        }
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }

        val sheetXml = worksheets["xl/worksheets/sheet1.xml"]
            ?: worksheets.values.firstOrNull()
            ?: error("No worksheet found inside XLSX file.")

        val sharedStrings = sharedStringsXml?.let { parseSharedStrings(it) }.orEmpty()
        val rows = parseWorksheetRows(sheetXml, sharedStrings)

        val maxCols = rows.maxOfOrNull { it.size } ?: 0
        if (maxCols == 0) return ""

        return buildString {
            for (row in rows) {
                if (row.none { it.isNotBlank() }) continue
                val padded = (0 until maxCols).joinToString(",") { col ->
                    CsvParser.escapeCell(row.getOrElse(col) { "" })
                }
                appendLine(padded)
            }
        }
    }

    private fun parseSharedStrings(xml: String): List<String> {
        val doc = newSafeDocumentBuilder().parse(InputSource(StringReader(xml.removePrefix("\uFEFF"))))
        val siNodes = doc.getElementsByTagName("si")
        val list = ArrayList<String>(siNodes.length)
        for (i in 0 until siNodes.length) {
            val node = siNodes.item(i)
            if (node.nodeType != Node.ELEMENT_NODE) continue
            val elem = node as Element
            val tNodes = elem.getElementsByTagName("t")
            val sb = StringBuilder()
            for (j in 0 until tNodes.length) {
                sb.append(tNodes.item(j)?.textContent.orEmpty())
            }
            list.add(sb.toString())
        }
        return list
    }

    private fun parseWorksheetRows(xml: String, sharedStrings: List<String>): List<List<String>> {
        val doc = newSafeDocumentBuilder().parse(InputSource(StringReader(xml.removePrefix("\uFEFF"))))
        val rowNodes = doc.getElementsByTagName("row")
        val parsedRows = mutableListOf<List<String>>()

        for (i in 0 until rowNodes.length) {
            val rowNode = rowNodes.item(i)
            if (rowNode.nodeType != Node.ELEMENT_NODE) continue
            val rowElem = rowNode as Element
            val cellMap = sortedMapOf<Int, String>()
            var nextCol = 0

            val cells = rowElem.getElementsByTagName("c")
            for (j in 0 until cells.length) {
                val cellNode = cells.item(j)
                if (cellNode.nodeType != Node.ELEMENT_NODE) continue
                val cellElem = cellNode as Element
                val ref = cellElem.getAttribute("r")
                val colIndex = if (ref.isNotBlank()) columnIndexFromRef(ref) else nextCol
                nextCol = colIndex + 1

                val value = extractCellValue(cellElem, sharedStrings)
                cellMap[colIndex] = value
            }

            if (cellMap.isNotEmpty()) {
                val maxIndex = cellMap.lastKey()
                val rowList = List(maxIndex + 1) { idx -> cellMap[idx].orEmpty() }
                parsedRows.add(rowList)
            }
        }
        return parsedRows
    }

    private fun extractCellValue(cellElem: Element, sharedStrings: List<String>): String {
        val type = cellElem.getAttribute("t")
        return when (type) {
            "s" -> {
                val rawIndex = firstChildText(cellElem, "v")?.trim()?.toIntOrNull()
                if (rawIndex != null) sharedStrings.getOrElse(rawIndex) { "" } else ""
            }
            "inlineStr" -> {
                val tNodes = cellElem.getElementsByTagName("t")
                val sb = StringBuilder()
                for (k in 0 until tNodes.length) {
                    sb.append(tNodes.item(k)?.textContent.orEmpty())
                }
                sb.toString()
            }
            "b" -> if (firstChildText(cellElem, "v")?.trim() == "1") "true" else "false"
            else -> {
                val raw = firstChildText(cellElem, "v")?.trim().orEmpty()
                val match = wholeNumberFloatRegex.matchEntire(raw)
                match?.groupValues?.get(1) ?: raw
            }
        }
    }

    private fun firstChildText(parent: Element, localName: String): String? {
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeType != Node.ELEMENT_NODE) continue
            val name = node.localName ?: node.nodeName.substringAfter(':')
            if (name == localName) {
                return node.textContent
            }
        }
        return null
    }

    internal fun columnIndexFromRef(cellRef: String): Int {
        val letters = cellRefLettersRegex.find(cellRef)?.groupValues?.get(1)?.uppercase(Locale.ROOT)
            ?: return 0
        var result = 0
        for (ch in letters) {
            result = result * 26 + (ch - 'A' + 1)
        }
        return (result - 1).coerceAtLeast(0)
    }

    private fun newSafeDocumentBuilder() = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        isExpandEntityReferences = false
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
    }.newDocumentBuilder()
}
