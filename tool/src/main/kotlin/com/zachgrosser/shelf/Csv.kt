package com.zachgrosser.shelf

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// A CSV per library for the Tool Manager, and reading CSVs uploaded there (Shelf's own, or
// from a spreadsheet or another app).
object Csv {

    fun header(type: MediaType): List<String> = if (type.hasRead) {
        listOf("id", "type", "title", "subtitle", "author", "genre", "year", "publisher", "pages", "isbn", "read", "wishlist", "notes", "added")
    } else {
        // artist, label, tracks for music; director, studio, minutes for video.
        listOf("id", "type", "title", type.creator.lowercase(), "genre", "year", type.publisher.lowercase(), type.length.lowercase(), "barcode", "wishlist", "notes", "added")
    }

    private enum class Column(vararg val names: String) {
        Id("id"),
        Type("type", "format", "media", "media type"),
        Title("title", "book title", "album", "name"),
        Subtitle("subtitle"),
        Creator("author", "authors", "author(s)", "writer", "artist", "artists", "band", "director", "directors"),
        Genre("genre", "genres", "category", "categories", "style"),
        Year("year", "year published", "original publication year", "published", "released", "release year"),
        Publisher("publisher", "label", "record label", "studio"),
        Length("pages", "number of pages", "page count", "tracks", "track count", "minutes", "runtime", "running time"),
        Isbn13("isbn13", "isbn-13", "isbn 13"),
        Code("isbn", "isbn10", "isbn-10", "barcode", "upc", "ean"),
        Read("read"),
        Status("status", "exclusive shelf", "shelf"),
        Wishlist("wishlist"),
        Owned("owned"),
        Notes("notes", "note", "private notes", "collection notes"),
        Added("added", "date added"),
    }

    fun encode(items: List<Item>, type: MediaType, zone: ZoneId = ZoneId.systemDefault()): String = buildString {
        appendRow(header(type))
        val ofType = items.filter { it.type == type }
        itemsIn(ShelfView.All, ofType).plus(itemsIn(ShelfView.Wishlist, ofType)).forEach { item ->
            val added = if (item.addedAt > 0) LocalDate.ofInstant(Instant.ofEpochMilli(item.addedAt), zone).toString() else ""
            val wishlist = if (item.owned) "no" else "yes"
            appendRow(
                if (type.hasRead) {
                    listOf(
                        item.id, type.name, item.title, item.subtitle, item.creator, item.genre, item.year,
                        item.publisher, item.length, item.code, if (item.read) "yes" else "no", wishlist, item.notes, added,
                    )
                } else {
                    listOf(
                        item.id, type.name, item.title, item.creator, item.genre, item.year,
                        item.publisher, item.length, item.code, wishlist, item.notes, added,
                    )
                },
            )
        }
    }

    private fun StringBuilder.appendRow(cells: List<String>) {
        cells.joinTo(this, ",") { cell ->
            if (cell.any { it == ',' || it == '"' || it == '\n' || it == '\r' } || cell != cell.trim()) {
                "\"" + cell.replace("\"", "\"\"") + "\""
            } else {
                cell
            }
        }
        append("\r\n")
    }

    // RFC 4180, plus a byte-order mark, semicolons and bare line feeds from spreadsheet apps.
    fun parse(text: String): List<List<String>> {
        val body = text.removePrefix("\uFEFF")
        val firstLine = body.lineSequence().firstOrNull().orEmpty()
        val separator = if (firstLine.count { it == ';' } > firstLine.count { it == ',' }) ';' else ','
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < body.length) {
            val c = body[i]
            when {
                quoted && c == '"' && body.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                quoted && c == '"' -> quoted = false
                quoted -> cell.append(c)
                c == '"' && cell.isEmpty() -> quoted = true
                c == separator -> { row.add(cell.toString()); cell.clear() }
                c == '\r' || c == '\n' -> {
                    if (c == '\r' && body.getOrNull(i + 1) == '\n') i++
                    row.add(cell.toString()); cell.clear()
                    if (row.any { it.isNotBlank() }) rows.add(row)
                    row = mutableListOf()
                }
                else -> cell.append(c)
            }
            i++
        }
        row.add(cell.toString())
        if (row.any { it.isNotBlank() }) rows.add(row)
        return rows
    }

    data class ImportResult(val items: List<Item>, val added: Int, val updated: Int, val skipped: Int)

    class NoTitleColumnException : Exception("The file has no Title column")

    // Discogs adds "(2)" to tell artists with the same name apart.
    private val DISAMBIGUATION = Regex("\\s+\\(\\d+\\)$")

    // Each row's library comes from its Type or Format column, or else [defaultType]. Rows
    // update the item with the same id, code, or title and creator; others are added.
    // Only columns that are in the file change, and nothing is ever removed.
    fun merge(existing: List<Item>, text: String, defaultType: MediaType, newId: () -> String, now: Long): ImportResult {
        val rows = parse(text)
        val header = rows.firstOrNull() ?: throw NoTitleColumnException()
        val columns = mutableMapOf<Column, Int>()
        header.forEachIndexed { index, name ->
            val key = name.trim().lowercase()
            Column.entries.firstOrNull { key in it.names }?.let { columns.putIfAbsent(it, index) }
        }
        if (Column.Title !in columns) throw NoTitleColumnException()

        val items = existing.toMutableList()
        var added = 0
        var updated = 0
        var skipped = 0
        for (row in rows.drop(1)) {
            fun cell(column: Column): String? = columns[column]?.let { row.getOrNull(it)?.trim().orEmpty() }

            val title = cell(Column.Title).orEmpty()
            if (title.isEmpty()) {
                skipped++
                continue
            }
            val type = MediaType.parse(cell(Column.Type)) ?: defaultType
            val creator = cell(Column.Creator)?.replace(DISAMBIGUATION, "")
            val code = (cell(Column.Isbn13)?.ifEmpty { null } ?: cell(Column.Code))?.let { raw ->
                if (type.hasRead) Isbn.normalize(raw) ?: "" else Barcode.normalize(raw) ?: raw.filter { it.isDigit() }
            }
            val id = cell(Column.Id).orEmpty()
            val index = items.indexOfFirst { id.isNotEmpty() && it.id == id }
                .takeIf { it >= 0 }
                ?: items.indexOfFirst { sameItem(it, type, title, creator.orEmpty(), code.orEmpty()) }

            // Keep the file's id when it's new to us, so a restored file still matches later.
            val freshId = id.takeIf { it.isNotEmpty() && items.none { b -> b.id == it } } ?: newId()
            val base = if (index >= 0) items[index] else Item(id = freshId, type = type, title = title, addedAt = now)
            val item = base.copy(
                title = title,
                subtitle = cell(Column.Subtitle) ?: base.subtitle,
                creator = creator ?: base.creator,
                genre = cell(Column.Genre) ?: base.genre,
                year = cell(Column.Year)?.let { yearOf(it).ifEmpty { it } } ?: base.year,
                publisher = cell(Column.Publisher) ?: base.publisher,
                length = cell(Column.Length) ?: base.length,
                code = code ?: base.code,
                read = readOf(cell(Column.Read), cell(Column.Status)) ?: base.read,
                owned = cell(Column.Wishlist)?.let { yes(it)?.not() }
                    ?: cell(Column.Owned)?.let { yes(it) }
                    ?: base.owned,
                notes = cell(Column.Notes) ?: base.notes,
                addedAt = cell(Column.Added)?.let { addedAt(it, base.addedAt) } ?: base.addedAt,
            )
            if (index >= 0) {
                if (item != base) updated++
                items[index] = item
            } else {
                added++
                items.add(item)
            }
        }
        return ImportResult(items, added, updated, skipped)
    }

    private fun yes(value: String): Boolean? = when (value.trim().lowercase()) {
        "yes", "y", "true", "1", "x", "✓" -> true
        "no", "n", "false", "0", "" -> false
        else -> null
    }

    private fun readOf(read: String?, status: String?): Boolean? =
        read?.let { yes(it) } ?: when (status?.trim()?.lowercase()) {
            "read", "finished" -> true
            "unread", "to-read", "to read", "currently-reading", "reading" -> false
            else -> null
        }

    private val DATE_FORMATS = listOf("yyyy-MM-dd", "yyyy/MM/dd").map { DateTimeFormatter.ofPattern(it) }

    // The file only has the day (Discogs adds a time, which is dropped), so keep the exact
    // time we have when the day hasn't changed.
    private fun addedAt(value: String, current: Long): Long? {
        val zone = ZoneId.systemDefault()
        val day = value.trim().take(10)
        val date = DATE_FORMATS.firstNotNullOfOrNull { format ->
            runCatching { LocalDate.parse(day, format) }.getOrNull()
        } ?: return null
        if (current > 0 && LocalDate.ofInstant(Instant.ofEpochMilli(current), zone) == date) return current
        return date.atStartOfDay(zone).toInstant().toEpochMilli()
    }
}
