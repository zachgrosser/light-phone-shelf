package com.zachgrosser.shelf

// A CSV per library for the Tool Manager, and reading CSVs uploaded there (Shelf's own, or
// from a spreadsheet or another app).
object Csv {

    // author, publisher, pages for books; artist, label, tracks for music; director, studio,
    // minutes for video.
    fun header(type: MediaType): List<String> =
        listOf("id", "type", "title") + (if (type.isBook) listOf("subtitle") else emptyList()) +
            listOf(type.creator, "genre", "year", type.publisher, type.length, type.code).map { it.lowercase() } +
            listOfNotNull(type.done?.lowercase()) + listOf("wishlist", "notes", "acquired", "location", "lent to", "lent since")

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
        Read("read", "watched"),
        Status("status", "exclusive shelf", "shelf"),
        Wishlist("wishlist"),
        Owned("owned"),
        Notes("notes", "note", "private notes", "collection notes"),
        // Older Shelf files and Goodreads have the day it was added instead.
        Acquired("acquired", "year acquired", "added", "date added"),
        Location("location", "where", "shelf location", "place"),
        LentTo("lent to", "lent_to", "loaned to", "borrowed by", "borrower"),
        LentSince("lent since", "lent_since", "lent on", "loaned on", "date lent"),
    }

    fun encode(items: List<Item>, type: MediaType): String = buildString {
        appendRow(header(type))
        val ofType = items.filter { it.type == type }
        itemsIn(ShelfView.All, ofType).plus(itemsIn(ShelfView.Wishlist, ofType)).forEach { item ->
            appendRow(
                listOf(item.id, type.name, item.title) + (if (type.isBook) listOf(item.subtitle) else emptyList()) +
                    listOf(item.creator, item.genre, item.year, item.publisher, item.length, item.code) +
                    (if (type.hasDone) listOf(yesNo(item.read)) else emptyList()) +
                    listOf(yesNo(!item.owned), item.notes, if (item.owned) item.acquiredYear else "") +
                    listOf(item.location, item.lentTo, if (item.isLent && item.lentSince > 0) isoDate(item.lentSince) else ""),
            )
        }
    }

    private fun yesNo(value: Boolean) = if (value) "yes" else "no"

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
                if (type.isBook) Isbn.normalize(raw) ?: "" else Barcode.normalize(raw) ?: raw.filter { it.isDigit() }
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
                // Our own files write the year even when it's only the year it was added.
                acquired = cell(Column.Acquired)?.let { yearOf(it).ifEmpty { it } }
                    ?.takeIf { it != base.acquiredYear } ?: base.acquired,
            )
            val lentTo = cell(Column.LentTo) ?: base.lentTo
            val since = cell(Column.LentSince)?.let(::dateMillis)
            val loaned = item.copy(
                location = cell(Column.Location) ?: base.location,
                lentTo = lentTo,
                lentSince = when {
                    lentTo.isBlank() -> 0
                    since != null -> since
                    lentTo == base.lentTo && base.lentSince > 0 -> base.lentSince
                    else -> now
                },
            )
            if (index >= 0) {
                if (loaned != base) updated++
                items[index] = loaned
            } else {
                added++
                items.add(loaned)
            }
        }
        return ImportResult(items, added, updated, skipped)
    }

    private val DATE = Regex("(\\d{4})-(\\d{1,2})(?:-(\\d{1,2}))?")

    private fun isoDate(millis: Long): String =
        java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()

    // "2026-03-14" or "2026-03"; anything else isn't a date we can trust.
    private fun dateMillis(text: String): Long? {
        val match = DATE.find(text.trim()) ?: return null
        val (year, month, day) = match.destructured
        return runCatching {
            java.time.LocalDate.of(year.toInt(), month.toInt(), day.ifEmpty { "1" }.toInt())
                .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrNull()
    }

    private fun yes(value: String): Boolean? = when (value.trim().lowercase()) {
        "yes", "y", "true", "1", "x", "✓" -> true
        "no", "n", "false", "0", "" -> false
        else -> null
    }

    private fun readOf(read: String?, status: String?): Boolean? =
        read?.let { yes(it) } ?: when (status?.trim()?.lowercase()) {
            "read", "finished", "watched" -> true
            "unread", "to-read", "to read", "currently-reading", "reading", "unwatched" -> false
            else -> null
        }
}
