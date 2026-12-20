package com.index.app.data.importer

/**
 * RFC-4180 CSV parser supporting UTF-8 BOM, quoted fields, escaped double-quotes,
 * and embedded newlines inside quoted values.
 */
object CsvParser {

    fun parse(content: String): List<Map<String, String>> {
        val rows = parseRows(content)
        if (rows.isEmpty()) return emptyList()

        val headers = rows.first().map { it.trim() }
        return rows.drop(1)
            .filter { row -> row.any { it.isNotBlank() } }
            .map { row ->
                buildMap {
                    headers.forEachIndexed { index, header ->
                        if (header.isNotEmpty()) {
                            put(header, row.getOrElse(index) { "" }.trim())
                        }
                    }
                }
            }
    }

    fun parseRows(rawContent: String): List<List<String>> {
        val content = rawContent.removePrefix("\uFEFF")
        if (content.isBlank()) return emptyList()

        val rows = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0

        while (i < content.length) {
            val ch = content[i]
            when {
                inQuotes -> {
                    if (ch == '"') {
                        if (i + 1 < content.length && content[i + 1] == '"') {
                            field.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        field.append(ch)
                    }
                }
                ch == '"' -> inQuotes = true
                ch == ',' -> {
                    currentRow.add(field.toString())
                    field.setLength(0)
                }
                ch == '\r' -> {
                    if (i + 1 < content.length && content[i + 1] == '\n') {
                        i++
                    }
                    currentRow.add(field.toString())
                    field.setLength(0)
                    rows.add(currentRow.toList())
                    currentRow.clear()
                }
                ch == '\n' -> {
                    currentRow.add(field.toString())
                    field.setLength(0)
                    rows.add(currentRow.toList())
                    currentRow.clear()
                }
                else -> field.append(ch)
            }
            i++
        }

        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(field.toString())
            rows.add(currentRow.toList())
        }

        return rows
    }

    fun escapeCell(value: String): String {
        val needsQuoting = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (needsQuoting) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }
    }
}
