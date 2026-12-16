package com.zachgrosser.shelf

import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

private fun day(year: Int, month: Int, day: Int) =
    LocalDate.of(year, month, day).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

class LendingTest {

    private val march = day(2026, 3, 14)
    private val october = day(2025, 10, 2)
    private val now = day(2026, 12, 16)

    private val books = listOf(
        Item("d", title = "Dune", creator = "Frank Herbert", lentTo = "Sam", lentSince = march),
        Item("p", title = "Piranesi", creator = "Susanna Clarke", lentTo = "Priya", lentSince = october),
        Item("h", title = "The Hobbit", creator = "J.R.R. Tolkien"),
        Item("w", title = "Gilead", owned = false),
    )

    @Test
    fun `lent out lists the longest loans first`() {
        assertEquals(listOf("p", "d"), itemsIn(ShelfView.LentOut, books).map { it.id })
        assertEquals("Lent out", ShelfView.LentOut.title(MediaType.Book))
        assertEquals("Records someone else has", ShelfView.LentOut.detail(MediaType.Vinyl))
    }

    @Test
    fun `says who has it and since when`() {
        assertEquals("Sam · since March", loanDetail(books[0], now))
        assertEquals("Priya · since October 2025", loanDetail(books[1], now))
        assertEquals("Sam, March 2026", loanValue(books[0]))
        assertEquals("Frank Herbert · Lent to Sam", describe(books[0]))
        assertEquals("19 books, 2 lent out, 1 on wishlist", libraryDetail(MediaType.Book, books + List(16) { Item("x$it", title = "Book $it") }))
    }

    @Test
    fun `names come back for the next loan`() {
        val record = Item("r", MediaType.Vinyl, "Blue", lentTo = "Priya", lentSince = march)
        val choices = pickChoices(PickKind.Person, books + record, people = listOf("Dad", "sam"))
        assertEquals(listOf("Dad", "sam", "Priya"), choices.map { it.name })
        assertEquals(listOf("", "Has 1 book", "Has 1 book, 1 record"), choices.map { it.detail })
    }
}

class PlacesTest {

    private val items = listOf(
        Item("a", title = "Beloved", location = "Attic, box 3"),
        Item("b", title = "Gilead", location = "attic, box 3 "),
        Item("v", MediaType.VHS, "The Princess Bride", location = "Attic, Box 3"),
        Item("r", MediaType.Vinyl, "Rumours", location = "Living room"),
        Item("n", title = "Dune"),
        Item("w", title = "Piranesi", owned = false, location = "Bedroom"),
    )

    @Test
    fun `places merge however they're typed and skip the wishlist`() {
        val places = placesOf(items)
        assertEquals(listOf("Attic, box 3", "Living room"), places.map { it.first })
        assertEquals("2 books, 1 VHS tape", countByType(places[0].second))
        assertTrue(inPlace(items[1], "ATTIC, BOX 3"))
        assertEquals(listOf("n"), items.filter { inPlace(it, null) }.map { it.id })
        assertEquals(listOf("Attic, box 3", "Living room"), pickChoices(PickKind.Place, items, emptyList()).map { it.name })
    }
}

class StackTest {

    private val now = day(2026, 12, 16)

    private val entries = listOf(
        StackEntry("1", StackLookup.Found(MediaType.Book, Candidate("Gilead", creator = "Marilynne Robinson"))),
        StackEntry("2", StackLookup.Found(MediaType.CD, Candidate("Blue", creator = "Joni Mitchell", code = "2"))),
        StackEntry("3", StackLookup.Found(MediaType.Book, Candidate("The Hobbit")), choice = null).let {
            it.copy(lookup = StackLookup.Found(MediaType.Book, Candidate("The Hobbit"), onShelf = Item("h", title = "The Hobbit")))
        },
        StackEntry("4", StackLookup.NotFound(MediaType.Book)),
        StackEntry("5"),
        StackEntry("6", StackLookup.Found(MediaType.Book, Candidate("Pachinko")), choice = false),
        StackEntry("7", StackLookup.Unsorted("Box set")),
        StackEntry("8", StackLookup.Found(MediaType.Book, Candidate("Dune")), addedId = "x"),
    )

    @Test
    fun `the review sorts scans into groups`() {
        val groups = groupStack(entries)
        assertEquals(listOf("5"), groups.looking.map { it.code })
        assertEquals(listOf("1", "2"), groups.new.map { it.code })
        assertEquals(listOf("3"), groups.have.map { it.code })
        assertEquals(listOf("4", "7"), groups.missing.map { it.code })
        assertEquals(listOf("6"), groups.leftOut.map { it.code })
        assertEquals(listOf("8"), groups.added.map { it.code })
        // Adding a duplicate anyway moves it to New.
        assertEquals(listOf("1", "2", "3"), groupStack(entries.map { if (it.code == "3") it.copy(choice = true) else it }).new.map { it.code })
    }

    @Test
    fun `one place and year for the whole stack`() {
        var n = 0
        val shelf = stackItems(entries, owned = true, where = " Bedroom shelf ", acquired = "2025", now = now) { "id${n++}" }
        assertEquals(listOf("Gilead", "Blue"), shelf.map { it.title })
        assertEquals(listOf(MediaType.Book, MediaType.CD), shelf.map { it.type })
        assertTrue(shelf.all { it.location == "Bedroom shelf" && it.acquired == "2025" && it.owned })
        val wished = stackItems(entries, owned = false, where = "Bedroom shelf", acquired = "", now = now) { "w" }
        assertTrue(wished.all { !it.owned && it.location.isEmpty() && it.acquired.isEmpty() })
        assertEquals("2026", stackItems(entries, owned = true, where = "", acquired = "", now = now) { "y" }.first().acquired)
    }

    @Test
    fun `scan titles and details`() {
        assertEquals("Scan a stack", scanTitle(emptyList()))
        assertEquals("8 scanned", scanTitle(entries))
        assertEquals("Looking up…", entryTitle(entries[4]))
        assertEquals("CD · Joni Mitchell", entryDetail(entries[1]))
        assertEquals("Already in Books", entryDetail(entries[2]))
        assertEquals("Box set", entryTitle(entries[6]))
    }
}

class LoanCsvTest {

    private val march = day(2026, 3, 14)

    @Test
    fun `location and loans go out and come back`() {
        val item = Item("a", title = "Dune", acquired = "2019", location = "Attic, box 3", lentTo = "Sam", lentSince = march)
        val csv = Csv.encode(listOf(item), MediaType.Book)
        assertTrue(",2019,\"Attic, box 3\",Sam,2026-03-14\r\n" in csv)
        assertEquals(item, Csv.merge(emptyList(), csv, MediaType.Book, { "n" }, now = 0).items.single())
    }

    @Test
    fun `loans from a spreadsheet`() {
        val csv = "title,where,borrowed by,date lent\nDune,Hall,Sam,2026-03\nGilead,,Priya,\nPiranesi,,,\n"
        val items = Csv.merge(emptyList(), csv, MediaType.Book, { "n" }, now = 99).items
        assertEquals("Hall", items[0].location)
        assertEquals(day(2026, 3, 1), items[0].lentSince)
        assertEquals(99, items[1].lentSince)
        assertFalse(items[2].isLent)
        assertEquals(0, items[2].lentSince)
        // Clearing the column brings it home.
        val back = Csv.merge(items, "title,lent to\nDune,\n", MediaType.Book, { "n" }, now = 0).items[0]
        assertFalse(back.isLent)
        assertEquals(0, back.lentSince)
    }
}

class PeopleStoreTest {

    private val dir: File = createTempDirectory("shelf-people").toFile()
    private val store = ShelfStore(dir)

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun `lending remembers the name, newest first, after it comes back`() = runBlocking {
        val dune = store.add(Candidate("Dune"), MediaType.Book, owned = true)
        store.lend(dune.id, "Sam", 5)
        store.lend(dune.id, " Priya ", 6)
        store.edit(dune.id) { it.copy(lentTo = "", lentSince = 0) }
        store.lend(dune.id, "sam", 7)
        assertEquals(listOf("sam", "Priya"), ShelfStore(dir).people())
        assertEquals("sam", store.items().single().lentTo)
        assertEquals(7, store.items().single().lentSince)
    }
}
