package com.zachgrosser.shelf

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class IsbnTest {

    @Test
    fun `accepts ISBN-13 with or without hyphens`() {
        assertEquals("9780547928227", Isbn.normalize("978-0-547-92822-7"))
        assertEquals("9780547928227", Isbn.normalize(" 9780547928227 "))
    }

    @Test
    fun `turns ISBN-10 into ISBN-13, including X check digits`() {
        assertEquals("9780547928227", Isbn.normalize("054792822X"))
        assertEquals("9780306406157", Isbn.normalize("0-306-40615-2"))
    }

    @Test
    fun `rejects bad check digits and wrong lengths`() {
        assertNull(Isbn.normalize("9780547928228"))
        assertNull(Isbn.normalize("0547928221"))
        assertNull(Isbn.normalize("12345"))
    }

    @Test
    fun `only book barcodes count`() {
        assertEquals("9780547928227", Isbn.fromBarcode("9780547928227"))
        // A valid EAN-13 for something that isn't a book.
        assertNull(Isbn.fromBarcode("4006381333931"))
    }
}

class GenresTest {

    @Test
    fun `picks genres out of Open Library subjects`() {
        assertEquals("Fantasy", Genres.from(listOf("Fantasy", "Arkenstone", "hobbits", "wizards")))
    }

    @Test
    fun `most mentioned genre comes first`() {
        val subjects = listOf("Science fiction", "Space flight, fiction", "Science fiction, general", "Humorous stories")
        assertEquals("Science fiction, Humor", Genres.from(subjects))
    }

    @Test
    fun `hyphenated science fiction isn't science`() {
        // Project Hail Mary's subjects, trimmed.
        val subjects = listOf(
            "hard science-fiction", "science-fiction", "hard sci-fi", "nyt:hardcover-fiction=2021-05-23",
            "Fiction, science fiction, action & adventure", "Fiction", "Astronauts", "Space flight",
            "FICTION / Science Fiction / Hard Science Fiction", "FICTION / Thrillers / Suspense", "Sci-Fi",
        )
        assertEquals("Science fiction, Thriller", Genres.from(subjects))
    }

    @Test
    fun `fiction only shows when nothing more specific does`() {
        assertEquals("Fiction", Genres.from(listOf("Fiction", "Novels", "Brothers, fiction")))
        assertEquals("Mystery", Genres.from(listOf("Fiction", "Detective and mystery stories")))
    }

    @Test
    fun `ignores criticism and library housekeeping`() {
        assertEquals("", Genres.from(listOf("English literature, history and criticism", "Accessible book", "nyt:hardcover-fiction=2008")))
    }

    @Test
    fun `words inside other words don't count`() {
        // "art" is in "party" and "martian".
        assertEquals("", Genres.from(listOf("Birthday party", "Martians")))
    }
}

class FuzzyTest {

    @Test
    fun `swapped letters count as one typo`() {
        assertEquals(1, Fuzzy.distance("tolkein", "tolkien"))
    }

    @Test
    fun `short words must match exactly or as a prefix`() {
        assertEquals(0.0, Fuzzy.wordScore("cat", "car"))
        assertEquals(0.9, Fuzzy.wordScore("hob", "hobbit"))
    }

    private val shelf = listOf(
        Book("1", "The Hobbit", author = "J.R.R. Tolkien", genre = "Fantasy"),
        Book("2", "Project Hail Mary", author = "Andy Weir", genre = "Science fiction", notes = "Lent to Sam"),
        Book("3", "Piranesi", author = "Susanna Clarke", genre = "Fantasy", owned = false),
    )

    @Test
    fun `finds books despite typos`() {
        assertEquals(listOf("1"), Fuzzy.searchShelf("hobit tolkein", shelf).map { it.id })
        assertEquals(listOf("2"), Fuzzy.searchShelf("projet hail", shelf).map { it.id })
    }

    @Test
    fun `searches genres and notes, and every word has to match`() {
        assertEquals(setOf("1", "3"), Fuzzy.searchShelf("fantasy", shelf).map { it.id }.toSet())
        assertEquals(listOf("2"), Fuzzy.searchShelf("sam", shelf).map { it.id })
        assertEquals(emptyList(), Fuzzy.searchShelf("fantasy weir", shelf))
    }

    @Test
    fun `accents and stop words don't get in the way`() {
        val books = listOf(Book("1", "Les Misérables", author = "Victor Hugo"))
        assertEquals(listOf("1"), Fuzzy.searchShelf("the miserables", books).map { it.id })
    }

    @Test
    fun `ranks Open Library results by what was typed`() {
        val results = listOf(
            Candidate("Hail Marry", author = "Martha Keyes"),
            Candidate("Married Lovers", author = "Flora Kidd"),
            Candidate("Project Hail Mary", author = "Andy Weir"),
        )
        assertEquals("Project Hail Mary", Fuzzy.rankCandidates("projet hail marry", results).first().title)
    }
}

class OpenLibraryParsingTest {

    @Test
    fun `reads a book by ISBN`() {
        val body = """{"ISBN:9780547928227": {"title": "The Hobbit", "authors": [{"name": "J.R.R. Tolkien"}], "publishers": [{"name": "Mariner Books"}], "publish_date": "2012", "number_of_pages": 300, "subjects": [{"name": "Fantasy"}, {"name": "Arkenstone"}, {"name": "hobbits"}]}}"""
        assertEquals(
            Candidate(
                title = "The Hobbit",
                author = "J.R.R. Tolkien",
                genre = "Fantasy",
                year = "2012",
                publisher = "Mariner Books",
                pages = "300",
                isbn = "9780547928227",
            ),
            OpenLibraryApi.parseBook(body, "9780547928227"),
        )
    }

    @Test
    fun `an unknown ISBN is an empty object`() {
        assertNull(OpenLibraryApi.parseBook("{}", "9780000000002"))
    }

    @Test
    fun `reads search results`() {
        val body = """{"numFound": 718, "docs": [{"author_name": ["J.R.R. Tolkien"], "first_publish_year": 1937, "number_of_pages_median": 310, "title": "The Hobbit", "subject": ["Fantasy", "Arkenstone", "hobbits"]}, {"author_name": ["Charles Dixon", "Sean Deming", "J.R.R. Tolkien"], "first_publish_year": 1990, "title": "The Hobbit", "subject": ["Comic books, strips", "Children's fiction", "Fantasy fiction"]}, {"author_name": ["Nobody"]}]}"""
        val results = OpenLibraryApi.parseSearch(body)
        assertEquals(2, results.size)
        assertEquals(Candidate("The Hobbit", author = "J.R.R. Tolkien", genre = "Fantasy", year = "1937", pages = "310"), results[0])
        assertEquals("Charles Dixon, Sean Deming and others", results[1].author)
        assertEquals("Fantasy, Comics", results[1].genre)
    }

    @Test
    fun `fuzzy query covers each word longer than two letters`() {
        assertEquals("title:(projet~ OR hail~ OR marry~)", OpenLibraryApi.fuzzyTitleQuery("Projet Hail Marry"))
        assertNull(OpenLibraryApi.fuzzyTitleQuery("of"))
    }
}
