package com.zachgrosser.shelf

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// shelf.csv for the Tool Manager, and reading CSVs uploaded there (Shelf's own, or from a
// spreadsheet or another app).
object Csv {

    val HEADER = listOf("id", "title", "subtitle", "author", "genre", "year", "publisher", "pages", "isbn", "read", "wishlist", "notes", "added")

    private enum class Column(vararg val names: String) {
        Id("id"),
        Title("title", "book title", "name"),
        Subtitle("subtitle"),
        Author("author", "authors", "author(s)", "writer"),
        Genre("genre", "genres", "category", "categories"),
        Year("year", "year published", "original publication year", "published"),
        Publisher("publisher"),
        Pages("pages", "number of pages", "page count"),
        Isbn13("isbn13", "isbn-13", "isbn 13"),
        Isbn("isbn", "isbn10", "isbn-10"),
        Read("read"),
        Status("status", "exclusive shelf", "shelf"),
        Wishlist("wishlist"),
        Owned("owned"),
        Notes("notes", "note", "private notes"),
        Added("added", "date added"),
    }

    fun encode(books: List<Book>, zone: ZoneId = ZoneId.systemDefault()): String = buildString {
        appendRow(HEADER)
        booksIn(ShelfView.All, books).plus(booksIn(ShelfView.Wishlist, books)).forEach { book ->
            appendRow(
                listOf(
                    book.id, book.title, book.subtitle, book.author, book.genre, book.year,
                    book.publisher, book.pages, book.isbn,
                    if (book.read) "yes" else "no",
                    if (book.owned) "no" else "yes",
                    book.notes,
                    if (book.addedAt > 0) LocalDate.ofInstant(Instant.ofEpochMilli(book.addedAt), zone).toString() else "",
                ),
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
        val body = text.removePrefix("﻿")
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

    data class ImportResult(val books: List<Book>, val added: Int, val updated: Int, val skipped: Int)

    class NoTitleColumnException : Exception("The file has no Title column")

    // Rows update the book with the same id, ISBN, or title and author; others become new books.
    // Only columns that are in the file change, and nothing is ever removed.
    fun merge(existing: List<Book>, text: String, newId: () -> String, now: Long): ImportResult {
        val rows = parse(text)
        val header = rows.firstOrNull() ?: throw NoTitleColumnException()
        val columns = mutableMapOf<Column, Int>()
        header.forEachIndexed { index, name ->
            val key = name.trim().lowercase()
            Column.entries.firstOrNull { key in it.names }?.let { columns.putIfAbsent(it, index) }
        }
        if (Column.Title !in columns) throw NoTitleColumnException()

        val books = existing.toMutableList()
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
            val author = cell(Column.Author)
            val isbn = (cell(Column.Isbn13)?.ifEmpty { null } ?: cell(Column.Isbn))?.let { Isbn.normalize(it) ?: "" }
            val id = cell(Column.Id).orEmpty()
            val index = books.indexOfFirst { id.isNotEmpty() && it.id == id }
                .takeIf { it >= 0 }
                ?: books.indexOfFirst { sameBook(it, title, author.orEmpty(), isbn.orEmpty()) }

            // Keep the file's id when it's new to us, so a restored shelf.csv still matches later.
            val freshId = id.takeIf { it.isNotEmpty() && books.none { b -> b.id == it } } ?: newId()
            val base = if (index >= 0) books[index] else Book(id = freshId, title = title, addedAt = now)
            val book = base.copy(
                title = title,
                subtitle = cell(Column.Subtitle) ?: base.subtitle,
                author = author ?: base.author,
                genre = cell(Column.Genre) ?: base.genre,
                year = cell(Column.Year)?.let { yearOf(it).ifEmpty { it } } ?: base.year,
                publisher = cell(Column.Publisher) ?: base.publisher,
                pages = cell(Column.Pages) ?: base.pages,
                isbn = isbn ?: base.isbn,
                read = readOf(cell(Column.Read), cell(Column.Status)) ?: base.read,
                owned = cell(Column.Wishlist)?.let { yes(it)?.not() }
                    ?: cell(Column.Owned)?.let { yes(it) }
                    ?: base.owned,
                notes = cell(Column.Notes) ?: base.notes,
                addedAt = cell(Column.Added)?.let { addedAt(it, base.addedAt) } ?: base.addedAt,
            )
            if (index >= 0) {
                if (book != base) updated++
                books[index] = book
            } else {
                added++
                books.add(book)
            }
        }
        return ImportResult(books, added, updated, skipped)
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

    // The file only has the day, so keep the exact time we have when the day hasn't changed.
    private fun addedAt(value: String, current: Long): Long? {
        val zone = ZoneId.systemDefault()
        val date = DATE_FORMATS.firstNotNullOfOrNull { format ->
            runCatching { LocalDate.parse(value.trim(), format) }.getOrNull()
        } ?: return null
        if (current > 0 && LocalDate.ofInstant(Instant.ofEpochMilli(current), zone) == date) return current
        return date.atStartOfDay(zone).toInstant().toEpochMilli()
    }
}
