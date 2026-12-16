package com.zachgrosser.shelf

import java.io.File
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
        Item("1", title = "The Hobbit", creator = "J.R.R. Tolkien", read = true),
        Item("2", title = "A Wizard of Earthsea", creator = "Ursula K. Le Guin"),
        Item("3", title = "Piranesi", creator = "Susanna Clarke", owned = false),
        Item("4", title = "Good Omens", creator = "Neil Gaiman & Terry Pratchett", genre = "Fantasy, Humor"),
    )

    @Test
    fun `views split the shelf from the wishlist`() {
        assertEquals(listOf("4", "1", "2"), itemsIn(ShelfView.All, books).map { it.id })
        assertEquals(listOf("4", "2"), itemsIn(ShelfView.Unread, books).map { it.id })
        assertEquals(listOf("1"), itemsIn(ShelfView.Read, books).map { it.id })
        assertEquals(listOf("3"), itemsIn(ShelfView.Wishlist, books).map { it.id })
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
        assertEquals(listOf("Neil Gaiman", "Terry Pratchett"), tagsOf(books[3], TagKind.Creator))
        assertEquals(listOf("Fantasy", "Humor"), tagsOf(books[3], TagKind.Genre))
        assertEquals(listOf("A", "B"), tagsOf(Item("x", title = "x", creator = "A, B and others"), TagKind.Creator))
    }

    @Test
    fun `a tag lists owned books before the wishlist`() {
        val fantasy = books.map { if (it.id == "3") it.copy(genre = "Fantasy") else it }
        assertEquals(listOf("4", "3"), itemsWithTag(MediaType.Book, TagKind.Genre, "fantasy", fantasy).map { it.id })
        assertEquals(listOf("4"), itemsWithTag(MediaType.Book, TagKind.Creator, "Terry Pratchett", books).map { it.id })
    }

    @Test
    fun `music has no read and unread`() {
        assertEquals(listOf(ShelfView.All, ShelfView.LentOut, ShelfView.Wishlist), ShelfView.of(MediaType.Vinyl))
        assertEquals(listOf(Status.Owned, Status.Wishlist), Status.choices(MediaType.CD))
        val record = Item("r", MediaType.Vinyl, "Rumours", creator = "Fleetwood Mac", read = true)
        assertEquals(Status.Owned, Status.of(record))
        assertEquals("Fleetwood Mac", describe(record))
        assertEquals("Records you'd like to get", ShelfView.Wishlist.detail(MediaType.Vinyl))
    }

    @Test
    fun `an artist stays whole`() {
        val record = Item("r", MediaType.CD, "Bookends", creator = "Simon & Garfunkel")
        assertEquals(listOf("Simon & Garfunkel"), tagsOf(record, TagKind.Creator))
    }

    @Test
    fun `directors split like authors`() {
        val film = Item("f", MediaType.DVD, "The Matrix", creator = "Lana Wachowski, Lilly Wachowski")
        assertEquals(listOf("Lana Wachowski", "Lilly Wachowski"), tagsOf(film, TagKind.Creator))
        assertEquals(listOf(Status.Unread, Status.Read, Status.Wishlist, Status.WishlistRead), Status.choices(MediaType.VHS))
    }

    @Test
    fun `tags stay inside one library`() {
        val all = books + Item("r", MediaType.CD, "The Hobbit soundtrack", genre = "Fantasy, Humor")
        assertEquals(listOf("4"), itemsWithTag(MediaType.Book, TagKind.Genre, "Humor", all).map { it.id })
        assertEquals(listOf("r"), itemsWithTag(MediaType.CD, TagKind.Genre, "Humor", all).map { it.id })
    }

    @Test
    fun `reads media types the way other apps write them`() {
        assertEquals(MediaType.Vinyl, MediaType.parse("2xLP, Album, RE"))
        assertEquals(MediaType.CD, MediaType.parse("CD, Album"))
        assertEquals(MediaType.Cassette, MediaType.parse("Cass, Album"))
        assertEquals(MediaType.Book, MediaType.parse("Paperback"))
        assertEquals(MediaType.CD, MediaType.parse("CD"))
        assertEquals(MediaType.BluRay, MediaType.parse("Blu-ray"))
        assertEquals(MediaType.DVD, MediaType.parse("DVD-Video"))
        assertEquals(MediaType.VHS, MediaType.parse("VHS"))
        assertEquals(null, MediaType.parse("Laserdisc"))
    }

    @Test
    fun `statuses round trip`() {
        val record = Item("r", MediaType.Vinyl, "Rumours")
        for (item in listOf(books[0], record)) {
            Status.choices(item.type).forEach { status -> assertEquals(status, Status.of(status.applyTo(item, 0))) }
        }
        assertFalse(Status.Wishlist.applyTo(books[0], 0).owned)
    }

    @Test
    fun `films are watched, music is neither`() {
        assertEquals(listOf(ShelfView.All, ShelfView.Unread, ShelfView.Read, ShelfView.LentOut, ShelfView.Wishlist), ShelfView.of(MediaType.VHS))
        assertEquals("Unwatched", ShelfView.Unread.title(MediaType.DVD))
        assertEquals("DVDs you own and have watched", ShelfView.Read.detail(MediaType.DVD))
        assertEquals("No VHS tapes marked watched yet. Open a VHS tape and turn on Watched.", ShelfView.Read.empty(MediaType.VHS))
        assertEquals("Wishlist, watched", Status.WishlistRead.label(MediaType.BluRay))
        assertEquals(listOf(ShelfView.All, ShelfView.LentOut, ShelfView.Wishlist), ShelfView.of(MediaType.CD))
        val film = Item("m", MediaType.DVD, "The Matrix", creator = "Lana Wachowski", read = true)
        assertEquals("Lana Wachowski · Watched", describe(film))
        assertEquals(Status.WishlistRead, Status.of(film.copy(owned = false)))
    }

    @Test
    fun `acquired is the year added until it's changed`() {
        val dec2025 = 1_765_411_200_000
        val added = Item("a", title = "Dune", addedAt = dec2025)
        assertEquals("2025", added.acquiredYear)
        assertEquals("1998", added.copy(acquired = "1998").acquiredYear)
        // Off the wishlist, it's acquired the year that happens, not the year it was wished for.
        val wished = Item("w", title = "Piranesi", owned = false, addedAt = dec2025)
        val bought = Status.Read.applyTo(wished, now = 1_790_000_000_000)
        assertTrue(bought.owned && bought.read)
        assertEquals("2026", bought.acquiredYear)
        assertEquals("1998", wished.copy(acquired = "1998").owning(1_790_000_000_000).acquired)
    }

    @Test
    fun `finds what's already on the shelf`() {
        val shelf = books + listOf(
            Item("m", MediaType.DVD, "The Matrix", creator = "Lana Wachowski, Lilly Wachowski", code = "085391163121"),
            Item("r", MediaType.Vinyl, "OK Computer", creator = "Radiohead"),
        )
        assertEquals("1", findOnShelf(shelf, MediaType.Book, "Hobbit", "j.r.r. tolkien", "")?.id)
        // Typed by hand, with no author.
        assertEquals("1", findOnShelf(shelf, MediaType.Book, "the hobbit", "", "")?.id)
        assertEquals("3", findOnShelf(shelf, MediaType.Book, "Piranesi", "Susanna Clarke", "")?.id)
        assertEquals(null, findOnShelf(shelf, MediaType.Book, "The Hobbit", "Someone Else", ""))
        assertEquals("m", findOnShelf(shelf, MediaType.DVD, "Something", "", "085391163121")?.id)
        // The same film on another format, but a barcode only counts in its own library.
        assertEquals("m", findOnShelf(shelf, MediaType.BluRay, "The Matrix", "", "")?.id)
        assertEquals(null, findOnShelf(shelf, MediaType.BluRay, "Something", "", "085391163121"))
        assertEquals("r", findOnShelf(shelf, MediaType.CD, "OK Computer", "Radiohead", "")?.id)
        assertEquals(null, findOnShelf(shelf, MediaType.Book, "OK Computer", "", ""))
        assertEquals(null, findOnShelf(shelf, MediaType.DVD, "OK Computer", "", ""))
    }

    @Test
    fun `says where it already is`() {
        val dune = Item("d", title = "Dune", acquired = "2019")
        assertEquals("You already have this in Books, acquired 2019.", alreadyOnShelf(MediaType.Book, dune))
        assertEquals("This is already on your Books wishlist.", alreadyOnShelf(MediaType.Book, dune.copy(owned = false)))
        assertEquals("You already have this as a DVD.", alreadyOnShelf(MediaType.BluRay, dune.copy(type = MediaType.DVD)))
    }
}

class CsvTest {

    private var nextId = 0
    private val newId = { "new-${++nextId}" }

    @Test
    fun `exports and reads back everything`() {
        val books = listOf(
            Item("a", title = "The Hobbit", creator = "J.R.R. Tolkien", genre = "Fantasy", code = "9780547928227", read = true, notes = "Lent to Sam, \"soon\"\nback by May", acquired = "2019"),
            Item("b", title = "Piranesi", creator = "Susanna Clarke", owned = false),
        )
        val csv = Csv.encode(books, MediaType.Book)
        assertTrue(csv.startsWith("id,type,title,subtitle,author,genre,year,publisher,pages,isbn,read,wishlist,notes,acquired,location,lent to,lent since\r\n"))
        assertTrue("back by May\",2019,,,\r\n" in csv)
        val result = Csv.merge(emptyList(), csv, MediaType.Book, newId, now = 0)
        assertEquals(2, result.added)
        assertEquals(books.map { it.copy(addedAt = 0) }, result.items.map { it.copy(addedAt = 0) })
        assertEquals(listOf("a", "b"), result.items.map { it.id })
    }

    @Test
    fun `re-importing our own file changes nothing`() {
        val books = listOf(Item("a", title = "The Hobbit", creator = "J.R.R. Tolkien", read = true, addedAt = 1_765_455_678_000))
        val result = Csv.merge(books, Csv.encode(books, MediaType.Book), MediaType.Book, newId, now = 0)
        assertEquals(0, result.added)
        assertEquals(0, result.updated)
        assertEquals(books, result.items)
    }

    @Test
    fun `edits made in a spreadsheet update the matching book`() {
        val books = listOf(Item("a", title = "The Hobbit", creator = "J.R.R. Tolkien"))
        val csv = "id,title,author,read,notes\r\na,The Hobbit,J.R.R. Tolkien,yes,Signed copy\r\n"
        val result = Csv.merge(books, csv, MediaType.Book, newId, now = 0)
        assertEquals(1, result.updated)
        assertTrue(result.items.single().read)
        assertEquals("Signed copy", result.items.single().notes)
    }

    @Test
    fun `columns missing from the file are left alone`() {
        val books = listOf(Item("a", title = "The Hobbit", creator = "J.R.R. Tolkien", notes = "Keep me", genre = "Fantasy"))
        val result = Csv.merge(books, "Title,Author\nThe Hobbit,J.R.R. Tolkien\n", MediaType.Book, newId, now = 0)
        assertEquals("Keep me", result.items.single().notes)
        assertEquals("Fantasy", result.items.single().genre)
    }

    @Test
    fun `reads lists from other apps`() {
        // Shaped like a Goodreads export: ISBNs wrapped as ="…", and a shelf column.
        val csv = "Book Id,Title,Author,ISBN,ISBN13,My Rating,Exclusive Shelf,Private Notes\n" +
            "1,Piranesi,Susanna Clarke,\"=\"\"1635575636\"\"\",\"=\"\"9781635575637\"\"\",5,read,Loved it\n" +
            "2,Dune,Frank Herbert,,,0,to-read,\n"
        val result = Csv.merge(emptyList(), csv, MediaType.Book, newId, now = 7)
        assertEquals(2, result.added)
        val piranesi = result.items[0]
        assertEquals("9781635575637", piranesi.code)
        assertTrue(piranesi.read)
        assertEquals("Loved it", piranesi.notes)
        assertEquals(7, piranesi.addedAt)
        assertFalse(result.items[1].read)
    }

    @Test
    fun `matches by ISBN when there's no id`() {
        val books = listOf(Item("a", title = "Piranesi (Hardcover)", code = "9781635575637"))
        val result = Csv.merge(books, "title,isbn\nPiranesi,978-1-63557-563-7\n", MediaType.Book, newId, now = 0)
        assertEquals(0, result.added)
        assertEquals("Piranesi", result.items.single().title)
    }

    @Test
    fun `semicolons, a byte-order mark and blank rows are fine`() {
        val result = Csv.merge(emptyList(), "\uFEFFTitle;Wishlist\r\n\r\nDune;yes\r\n;no\r\n", MediaType.Book, newId, now = 0)
        assertEquals(1, result.added)
        assertEquals(1, result.skipped)
        assertFalse(result.items.single().owned)
    }

    @Test
    fun `each library has its own file and columns`() {
        val items = listOf(
            Item("a", title = "The Hobbit", creator = "J.R.R. Tolkien"),
            Item("r", MediaType.Vinyl, "Rumours", creator = "Fleetwood Mac", publisher = "Warner Bros.", length = "11", code = "075992731310", owned = false),
        )
        val vinyl = Csv.encode(items, MediaType.Vinyl)
        assertEquals("id,type,title,artist,genre,year,label,tracks,barcode,wishlist,notes,acquired,location,lent to,lent since\r\nr,Vinyl,Rumours,Fleetwood Mac,,,Warner Bros.,11,075992731310,yes,,,,,\r\n", vinyl)
        assertFalse("Hobbit" in vinyl)
        // Read back into a shelf that has neither, under the wrong default: the type column wins.
        val result = Csv.merge(emptyList(), vinyl, MediaType.Book, newId, now = 0)
        assertEquals(items[1], result.items.single())
    }

    @Test
    fun `video files name their columns for film`() {
        assertEquals(
            listOf("id", "type", "title", "director", "genre", "year", "studio", "minutes", "barcode", "watched", "wishlist", "notes", "acquired", "location", "lent to", "lent since"),
            Csv.header(MediaType.BluRay),
        )
        val film = Item("m", MediaType.BluRay, "The Matrix", creator = "Lana Wachowski, Lilly Wachowski", length = "136")
        assertEquals(film, Csv.merge(emptyList(), Csv.encode(listOf(film), MediaType.BluRay), MediaType.Book, newId, now = 0).items.single())
        assertEquals(MediaType.BluRay, LibraryFiles.typeFromName("blu-rays.csv"))
        assertEquals(MediaType.DVD, LibraryFiles.typeFromName("dvds.csv"))
    }

    @Test
    fun `reads a Discogs collection`() {
        val csv = "Catalog#,Artist,Title,Label,Format,Rating,Released,release_id,CollectionFolder,Date Added,Collection Notes\n" +
            "BSK 3010,Fleetwood Mac,Rumours,Warner Bros. Records,\"LP, Album\",5,1977,123,Uncategorized,2024-01-15 10:22:33,Gatefold\n" +
            "TOCP-8261,Nirvana (2),Nevermind,DGC,\"CD, Album\",,1991,456,Uncategorized,2024-02-01 09:00:00,\n"
        val result = Csv.merge(emptyList(), csv, MediaType.Book, newId, now = 0)
        val (rumours, nevermind) = result.items
        assertEquals(MediaType.Vinyl, rumours.type)
        assertEquals("Warner Bros. Records", rumours.publisher)
        assertEquals("Gatefold", rumours.notes)
        assertEquals("2024", rumours.acquired)
        assertEquals(MediaType.CD, nevermind.type)
        assertEquals("Nirvana", nevermind.creator)
    }

    @Test
    fun `rows without a type go to the file's library`() {
        assertEquals(MediaType.CD, LibraryFiles.typeFromName("cds.csv"))
        assertEquals(MediaType.Vinyl, LibraryFiles.typeFromName("My records.csv"))
        assertEquals(MediaType.Cassette, LibraryFiles.typeFromName("tapes.csv"))
        assertEquals(MediaType.Book, LibraryFiles.typeFromName("goodreads_library_export.csv"))
        val result = Csv.merge(emptyList(), "title,artist\nBlue,Joni Mitchell\n", MediaType.Vinyl, newId, now = 0)
        assertEquals(MediaType.Vinyl, result.items.single().type)
    }

    @Test
    fun `the same title in two libraries is two items`() {
        val items = listOf(Item("a", title = "Rumours", creator = "Fleetwood Mac"))
        val result = Csv.merge(items, "title,artist,type\nRumours,Fleetwood Mac,CD\n", MediaType.Book, newId, now = 0)
        assertEquals(1, result.added)
        assertEquals(listOf(MediaType.Book, MediaType.CD), result.items.map { it.type })
    }

    @Test
    fun `a file without titles is refused`() {
        assertFailsWith<Csv.NoTitleColumnException> { Csv.merge(emptyList(), "author,isbn\nX,Y\n", MediaType.Book, newId, now = 0) }
        assertFailsWith<Csv.NoTitleColumnException> { Csv.merge(emptyList(), "", MediaType.Book, newId, now = 0) }
    }

    @Test
    fun `summary says what happened`() {
        assertEquals("Imported a.csv: 2 new, 1 updated.", importSummary("a.csv", Csv.ImportResult(emptyList(), 2, 1, 0)))
        assertEquals("Imported a.csv: nothing changed.", importSummary("a.csv", Csv.ImportResult(emptyList(), 0, 0, 0)))
    }
}

class ShelfStoreTest {

    private val dir: File = createTempDirectory("shelf-store").toFile()
    private val exported = mutableListOf<List<Item>>()
    private val store = ShelfStore(dir) { exported.add(it) }

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun `keeps books between launches and tells the export`() = runBlocking {
        val item = store.add(Candidate("The Hobbit", creator = "J.R.R. Tolkien", genre = "Fantasy"), MediaType.Book, owned = true)
        store.edit(item.id) { it.copy(read = true, notes = "Lent to Sam") }
        val reloaded = ShelfStore(dir).items().single()
        assertTrue(reloaded.read)
        assertEquals("Lent to Sam", reloaded.notes)
        assertEquals("Fantasy", reloaded.genre)
        assertEquals(2, exported.size)
    }

    @Test
    fun `removes books`() = runBlocking {
        val item = store.add(Candidate("Dune"), MediaType.Book, owned = true)
        store.remove(item.id)
        assertEquals(emptyList(), store.items())
    }

    @Test
    fun `an unreadable file is kept, not overwritten`() = runBlocking {
        File(dir, "shelf.json").writeText("not json")
        assertEquals(emptyList(), store.items())
        store.add(Candidate("Dune"), MediaType.Book, owned = true)
        assertTrue(dir.listFiles()!!.any { it.name.startsWith("shelf-unreadable-") })
    }
}
