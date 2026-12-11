package com.zachgrosser.shelf

import java.io.File
import java.time.ZoneOffset
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class ModelsTest {

    private val books = listOf(
        Book("1", "The Hobbit", author = "J.R.R. Tolkien", read = true),
        Book("2", "A Wizard of Earthsea", author = "Ursula K. Le Guin"),
        Book("3", "Piranesi", author = "Susanna Clarke", owned = false),
        Book("4", "Good Omens", author = "Neil Gaiman & Terry Pratchett", genre = "Fantasy, Humor"),
    )

    @Test
    fun `views split the shelf from the wishlist`() {
        assertEquals(listOf("4", "1", "2"), booksIn(ShelfView.All, books).map { it.id })
        assertEquals(listOf("4", "2"), booksIn(ShelfView.Unread, books).map { it.id })
        assertEquals(listOf("1"), booksIn(ShelfView.Read, books).map { it.id })
        assertEquals(listOf("3"), booksIn(ShelfView.Wishlist, books).map { it.id })
    }

    @Test
    fun `sorting ignores leading articles`() {
        assertEquals("hobbit", sortKey("The Hobbit"))
        assertEquals("wizard of earthsea", sortKey("A Wizard of Earthsea"))
    }

    @Test
    fun `finds a year in Open Library dates`() {
        assertEquals("2012", yearOf("March 2012"))
        assertEquals("1937", yearOf("1937-09-21"))
        assertEquals("", yearOf("n.d."))
    }

    @Test
    fun `authors and genres split into tags`() {
        assertEquals(listOf("Neil Gaiman", "Terry Pratchett"), tagsOf(books[3], TagKind.Author))
        assertEquals(listOf("Fantasy", "Humor"), tagsOf(books[3], TagKind.Genre))
        assertEquals(listOf("A", "B"), tagsOf(Book("x", "x", author = "A, B and others"), TagKind.Author))
    }

    @Test
    fun `a tag lists owned books before the wishlist`() {
        val fantasy = books.map { if (it.id == "3") it.copy(genre = "Fantasy") else it }
        assertEquals(listOf("4", "3"), booksWithTag(TagKind.Genre, "fantasy", fantasy).map { it.id })
        assertEquals(listOf("4"), booksWithTag(TagKind.Author, "Terry Pratchett", books).map { it.id })
    }

    @Test
    fun `statuses round trip`() {
        BookStatus.entries.forEach { status ->
            assertEquals(status, BookStatus.of(status.applyTo(books[0])))
        }
        assertFalse(BookStatus.Wishlist.applyTo(books[0]).owned)
    }
}

class CsvTest {

    private var nextId = 0
    private val newId = { "new-${++nextId}" }

    @Test
    fun `exports and reads back everything`() {
        val books = listOf(
            Book("a", "The Hobbit", author = "J.R.R. Tolkien", genre = "Fantasy", isbn = "9780547928227", read = true, notes = "Lent to Sam, \"soon\"\nback by May", addedAt = 1_765_411_200_000),
            Book("b", "Piranesi", author = "Susanna Clarke", owned = false),
        )
        val csv = Csv.encode(books, ZoneOffset.UTC)
        assertTrue(csv.startsWith("id,title,subtitle,author,genre,year,publisher,pages,isbn,read,wishlist,notes,added\r\n"))
        assertTrue(",2025-12-11\r\n" in csv)
        val result = Csv.merge(emptyList(), csv, newId, now = 0)
        assertEquals(2, result.added)
        assertEquals(books.map { it.copy(addedAt = 0) }, result.books.map { it.copy(addedAt = 0) })
        assertEquals(listOf("a", "b"), result.books.map { it.id })
    }

    @Test
    fun `re-importing our own file changes nothing`() {
        val books = listOf(Book("a", "The Hobbit", author = "J.R.R. Tolkien", read = true, addedAt = 1_765_455_678_000))
        val result = Csv.merge(books, Csv.encode(books), newId, now = 0)
        assertEquals(0, result.added)
        assertEquals(0, result.updated)
        assertEquals(books, result.books)
    }

    @Test
    fun `edits made in a spreadsheet update the matching book`() {
        val books = listOf(Book("a", "The Hobbit", author = "J.R.R. Tolkien"))
        val csv = "id,title,author,read,notes\r\na,The Hobbit,J.R.R. Tolkien,yes,Signed copy\r\n"
        val result = Csv.merge(books, csv, newId, now = 0)
        assertEquals(1, result.updated)
        assertTrue(result.books.single().read)
        assertEquals("Signed copy", result.books.single().notes)
    }

    @Test
    fun `columns missing from the file are left alone`() {
        val books = listOf(Book("a", "The Hobbit", author = "J.R.R. Tolkien", notes = "Keep me", genre = "Fantasy"))
        val result = Csv.merge(books, "Title,Author\nThe Hobbit,J.R.R. Tolkien\n", newId, now = 0)
        assertEquals("Keep me", result.books.single().notes)
        assertEquals("Fantasy", result.books.single().genre)
    }

    @Test
    fun `reads lists from other apps`() {
        // Shaped like a Goodreads export: ISBNs wrapped as ="…", and a shelf column.
        val csv = "Book Id,Title,Author,ISBN,ISBN13,My Rating,Exclusive Shelf,Private Notes\n" +
            "1,Piranesi,Susanna Clarke,\"=\"\"1635575636\"\"\",\"=\"\"9781635575637\"\"\",5,read,Loved it\n" +
            "2,Dune,Frank Herbert,,,0,to-read,\n"
        val result = Csv.merge(emptyList(), csv, newId, now = 7)
        assertEquals(2, result.added)
        val piranesi = result.books[0]
        assertEquals("9781635575637", piranesi.isbn)
        assertTrue(piranesi.read)
        assertEquals("Loved it", piranesi.notes)
        assertEquals(7, piranesi.addedAt)
        assertFalse(result.books[1].read)
    }

    @Test
    fun `matches by ISBN when there's no id`() {
        val books = listOf(Book("a", "Piranesi (Hardcover)", isbn = "9781635575637"))
        val result = Csv.merge(books, "title,isbn\nPiranesi,978-1-63557-563-7\n", newId, now = 0)
        assertEquals(0, result.added)
        assertEquals("Piranesi", result.books.single().title)
    }

    @Test
    fun `semicolons, a byte-order mark and blank rows are fine`() {
        val result = Csv.merge(emptyList(), "\uFEFFTitle;Wishlist\r\n\r\nDune;yes\r\n;no\r\n", newId, now = 0)
        assertEquals(1, result.added)
        assertEquals(1, result.skipped)
        assertFalse(result.books.single().owned)
    }

    @Test
    fun `a file without titles is refused`() {
        assertFailsWith<Csv.NoTitleColumnException> { Csv.merge(emptyList(), "author,isbn\nX,Y\n", newId, now = 0) }
        assertFailsWith<Csv.NoTitleColumnException> { Csv.merge(emptyList(), "", newId, now = 0) }
    }

    @Test
    fun `summary says what happened`() {
        assertEquals("Imported a.csv: 2 new, 1 updated.", importSummary("a.csv", Csv.ImportResult(emptyList(), 2, 1, 0)))
        assertEquals("Imported a.csv: nothing changed.", importSummary("a.csv", Csv.ImportResult(emptyList(), 0, 0, 0)))
    }
}

class ShelfStoreTest {

    private val dir: File = createTempDirectory("shelf-store").toFile()
    private val exported = mutableListOf<List<Book>>()
    private val store = ShelfStore(dir) { exported.add(it) }

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun `keeps books between launches and tells the export`() = runBlocking {
        val book = store.add(Candidate("The Hobbit", author = "J.R.R. Tolkien", genre = "Fantasy"), owned = true)
        store.edit(book.id) { it.copy(read = true, notes = "Lent to Sam") }
        val reloaded = ShelfStore(dir).books().single()
        assertTrue(reloaded.read)
        assertEquals("Lent to Sam", reloaded.notes)
        assertEquals("Fantasy", reloaded.genre)
        assertEquals(2, exported.size)
    }

    @Test
    fun `removes books`() = runBlocking {
        val book = store.addTitle("Dune")
        store.remove(book.id)
        assertEquals(emptyList(), store.books())
    }

    @Test
    fun `an unreadable file is kept, not overwritten`() = runBlocking {
        File(dir, "shelf.json").writeText("not json")
        assertEquals(emptyList(), store.books())
        store.addTitle("Dune")
        assertTrue(dir.listFiles()!!.any { it.name.startsWith("shelf-unreadable-") })
    }
}
