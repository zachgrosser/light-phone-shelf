package com.zachgrosser.shelf

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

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
        Item("1", title = "The Hobbit", creator = "J.R.R. Tolkien", genre = "Fantasy"),
        Item("2", title = "Project Hail Mary", creator = "Andy Weir", genre = "Science fiction", notes = "Lent to Sam"),
        Item("3", title = "Piranesi", creator = "Susanna Clarke", genre = "Fantasy", owned = false),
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
        val books = listOf(Item("1", title = "Les Misérables", creator = "Victor Hugo"))
        assertEquals(listOf("1"), Fuzzy.searchShelf("the miserables", books).map { it.id })
    }

    @Test
    fun `ranks Open Library results by what was typed`() {
        val results = listOf(
            Candidate("Hail Marry", creator = "Martha Keyes"),
            Candidate("Married Lovers", creator = "Flora Kidd"),
            Candidate("Project Hail Mary", creator = "Andy Weir"),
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
                creator = "J.R.R. Tolkien",
                genre = "Fantasy",
                year = "2012",
                publisher = "Mariner Books",
                length = "300",
                code = "9780547928227",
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
        assertEquals(Candidate("The Hobbit", creator = "J.R.R. Tolkien", genre = "Fantasy", year = "1937", length = "310"), results[0])
        assertEquals("Charles Dixon, Sean Deming and others", results[1].creator)
        assertEquals("Fantasy, Comics", results[1].genre)
    }

    @Test
    fun `fuzzy query covers each word longer than two letters`() {
        assertEquals("title:(projet~ OR hail~ OR marry~)", OpenLibraryApi.fuzzyTitleQuery("Projet Hail Marry"))
        assertNull(OpenLibraryApi.fuzzyTitleQuery("of"))
    }
}

class BarcodeTest {

    @Test
    fun `accepts UPC-A, EAN-13 and EAN-8 with good check digits`() {
        assertEquals("724385522925", Barcode.normalize("7 24385 52292 5"))
        assertEquals("4006381333931", Barcode.normalize("4006381333931"))
        assertEquals("96385074", Barcode.normalize("96385074"))
    }

    @Test
    fun `rejects bad check digits, letters and wrong lengths`() {
        assertNull(Barcode.normalize("724385522926"))
        assertNull(Barcode.normalize("72438552292X"))
        assertNull(Barcode.normalize("12345"))
    }

    @Test
    fun `a UPC-A is looked up with and without the leading zero`() {
        assertEquals(listOf("724385522925", "0724385522925"), Barcode.variants("724385522925"))
        assertEquals(listOf("0724385522925", "724385522925"), Barcode.variants("0724385522925"))
        assertEquals(listOf("4006381333931"), Barcode.variants("4006381333931"))
    }

    @Test
    fun `knows a book's barcode`() {
        assertTrue(Barcode.isIsbn("9780547928227"))
        assertFalse(Barcode.isIsbn("724385522925"))
    }
}

class MusicBrainzParsingTest {

    // Trimmed from a real answer to barcode:724385522925.
    private val releases = """{"count": 2, "releases": [
        {"id": "6a09", "title": "OK Computer", "date": "1997-07-01", "barcode": "724385522925",
         "artist-credit": [{"name": "Radiohead", "joinphrase": ""}],
         "release-group": {"id": "b1392450", "primary-type": "Album"},
         "label-info": [{"label": {"name": "Capitol Records"}}], "track-count": 12,
         "media": [{"format": "CD", "track-count": 12}]},
        {"id": "77aa", "title": "Bookends", "date": "1968",
         "artist-credit": [{"name": "Simon", "joinphrase": " & "}, {"name": "Garfunkel"}],
         "release-group": {"id": "c0ff"}, "media": [{"format": "12\" Vinyl"}]}
    ]}"""

    @Test
    fun `reads releases with their format`() {
        val parsed = MusicBrainzApi.parseReleases(releases)
        assertEquals(
            Candidate("OK Computer", creator = "Radiohead", year = "1997", publisher = "Capitol Records", length = "12", code = "724385522925", ref = "b1392450") to MediaType.CD,
            parsed[0],
        )
        assertEquals("Simon & Garfunkel", parsed[1].first.creator)
        assertEquals(MediaType.Vinyl, parsed[1].second)
    }

    @Test
    fun `takes the two most voted genres`() {
        val body = """{"genres": [{"name": "britpop", "count": 1}, {"name": "alternative rock", "count": 28}, {"name": "art rock", "count": 15}]}"""
        assertEquals("Alternative rock, Art rock", MusicBrainzApi.parseGenres(body))
        assertEquals("", MusicBrainzApi.parseGenres("""{"genres": []}"""))
    }

    @Test
    fun `every word must match the album or artist, with typos from four letters`() {
        assertEquals(
            "(release:ok OR artist:ok) AND (release:computr OR artist:computr OR release:computr~ OR artist:computr~) AND format:*CD",
            MusicBrainzApi.searchQuery("OK Computr", MediaType.CD),
        )
        assertTrue(MusicBrainzApi.searchQuery("blue", MediaType.Vinyl)!!.endsWith("format:*Vinyl"))
        assertNull(MusicBrainzApi.searchQuery("  ", MediaType.Cassette))
        assertFalse("format:" in MusicBrainzApi.searchQuery("blue", null)!!)
    }
}

class WikidataTest {

    @Test
    fun `cleans shop titles and tries without the studio`() {
        assertEquals("Warner Brothers The Matrix", WikidataApi.cleanProductTitle("Warner Brothers The Matrix (DVD)"))
        assertEquals("The Matrix", WikidataApi.cleanProductTitle("The Matrix - Limited Edition Collector's Set"))
        assertEquals("Spirited Away", WikidataApi.cleanProductTitle("Spirited Away [Blu-ray + DVD]"))
        assertEquals(
            listOf("Warner Brothers The Matrix", "Brothers The Matrix", "The Matrix", "Matrix"),
            WikidataApi.titleAttempts("Warner Brothers The Matrix"),
        )
        assertEquals(listOf("Jaws"), WikidataApi.titleAttempts("Jaws"))
    }

    @Test
    fun `fuzzy search marks words from four letters`() {
        val query = WikidataApi.searchQuery("The Matrx", fuzzy = true)!!
        assertTrue(query.startsWith("the matrx~ haswbstatement:P57"))
        assertTrue("-haswbstatement:P31=Q7889" in query)
        assertTrue(WikidataApi.searchQuery("The Matrx", fuzzy = false)!!.startsWith("the matrx haswbstatement"))
    }

    @Test
    fun `reads search results in search order`() {
        val search = """{"query": {"search": [{"title": "Q83495"}, {"title": "Q189600"}]}}"""
        assertEquals(listOf("Q83495", "Q189600"), WikidataApi.parseSearchIds(search))
        val entities = """{"entities": {
            "Q189600": {"labels": {"en": {"value": "The Matrix Reloaded"}}, "descriptions": {"en": {"value": "2003 film by The Wachowskis"}}},
            "Q83495": {"labels": {"mul": {"value": "The Matrix"}}, "descriptions": {"en": {"value": "1999 American science fiction action film"}}}}}"""
        val results = WikidataApi.parseSummaries(entities, listOf("Q83495", "Q189600"))
        assertEquals(Candidate("The Matrix", about = "1999 American science fiction action film", ref = "Q83495"), results[0])
        assertEquals("The Matrix Reloaded", results[1].title)
    }

    // Trimmed from wbgetentities for Q83495 and the items it points to.
    private val matrix = """{"entities": {"Q83495": {"labels": {"mul": {"value": "The Matrix"}}, "claims": {
        "P57": [{"mainsnak": {"datavalue": {"value": {"id": "Q9545711"}}}}, {"mainsnak": {"datavalue": {"value": {"id": "Q9544977"}}}}],
        "P136": [{"mainsnak": {"datavalue": {"value": {"id": "Q2484376"}}}}, {"mainsnak": {"datavalue": {"value": {"id": "Q24925"}}}}, {"mainsnak": {"datavalue": {"value": {"id": "Q188473"}}}}],
        "P272": [{"mainsnak": {"datavalue": {"value": {"id": "Q1400745"}}}}],
        "P577": [{"mainsnak": {"datavalue": {"value": {"time": "+1999-06-11T00:00:00Z"}}}}, {"mainsnak": {"datavalue": {"value": {"time": "+1999-03-31T00:00:00Z"}}}}],
        "P2047": [{"mainsnak": {"datavalue": {"value": {"amount": "+136", "unit": "http://www.wikidata.org/entity/Q7727"}}}}]}}}}"""
    private val labels = """{"entities": {
        "Q9545711": {"labels": {"en": {"value": "Lana Wachowski"}}}, "Q9544977": {"labels": {"en": {"value": "Lilly Wachowski"}}},
        "Q2484376": {"labels": {"en": {"value": "thriller film"}}}, "Q24925": {"labels": {"en": {"value": "science fiction film"}}},
        "Q188473": {"labels": {"en": {"value": "action film"}}}, "Q1400745": {"labels": {"en": {"value": "Village Roadshow Pictures"}}}}}"""

    @Test
    fun `reads a film's details`() {
        assertEquals(listOf("Q9545711", "Q9544977", "Q2484376", "Q24925", "Q188473", "Q1400745"), WikidataApi.referencedIds(matrix, "Q83495"))
        assertEquals(
            Candidate(
                "The Matrix", creator = "Lana Wachowski, Lilly Wachowski", genre = "Science fiction, Thriller",
                year = "1999", publisher = "Village Roadshow Pictures", length = "136", ref = "Q83495",
            ),
            WikidataApi.parseDetails(matrix, labels, "Q83495"),
        )
    }

    @Test
    fun `film genres keep the broadest two`() {
        assertEquals("Fantasy, Comedy", FilmGenres.from(listOf("fantasy film", "comedy film", "adventure film", "buddy film")))
        assertEquals("Sitcom, Mockumentary", FilmGenres.from(listOf("sitcom", "mockumentary")))
        assertEquals("Cyberpunk", FilmGenres.from(listOf("cyberpunk", "film noir")))
        assertEquals("", FilmGenres.from(emptyList()))
    }
}

class ShopTitleTest {

    @Test
    fun `finds the artist and album in shop titles`() {
        assertEquals("Best Coast" to "California Nights", MusicBrainzApi.albumOfProduct("Best Coast - California Nights - Music & Performance - Vinyl"))
        assertEquals("Cat Stevens" to "Tea For The Tillerman", MusicBrainzApi.albumOfProduct("Stevens, Cat - Tea For The Tillerman - Vinyl (limited Gatefold 2xlp)"))
        assertEquals("Minsk" to "Crash & The Draw", MusicBrainzApi.albumOfProduct("Minsk - Crash & The Draw - Vinyl"))
        assertEquals("" to "The Powers That B", MusicBrainzApi.albumOfProduct("The Powers That B [LP] [PA]"))
    }

    @Test
    fun `shop titles say which library`() {
        assertEquals(MediaType.Vinyl, MediaType.parse("Best Coast - California Nights - Music & Performance - Vinyl"))
        assertEquals(MediaType.Vinyl, MediaType.parse("The Powers That B [LP] [PA]"))
        assertEquals(MediaType.DVD, MediaType.parse("Warner Brothers The Matrix (DVD)"))
        assertEquals(MediaType.BluRay, MediaType.parse("Spirited Away [Blu-ray + DVD]"))
        assertEquals(null, MediaType.parse("Collector's Box Set Volume 2"))
    }

    @Test
    fun `reads UPCitemdb's answer`() {
        val body = """{"code":"OK","total":1,"items":[{"ean":"0602547166098","title":"Best Coast - California Nights - Music & Performance - Vinyl","category":"Electronics > Video"}]}"""
        assertEquals("Best Coast - California Nights - Music & Performance - Vinyl", UpcItemDb.parseTitle(body))
        assertNull(UpcItemDb.parseTitle("""{"code":"OK","total":0,"items":[]}"""))
    }
}
