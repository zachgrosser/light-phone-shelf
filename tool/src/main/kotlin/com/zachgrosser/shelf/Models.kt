package com.zachgrosser.shelf

import kotlinx.serialization.Serializable

@Serializable
data class Book(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val author: String = "",
    val genre: String = "",
    val year: String = "",
    val publisher: String = "",
    val pages: String = "",
    val isbn: String = "",
    val read: Boolean = false,
    // false means it's on the wishlist.
    val owned: Boolean = true,
    val notes: String = "",
    val addedAt: Long = 0,
)

// A book found on Open Library, before it's saved.
data class Candidate(
    val title: String,
    val subtitle: String = "",
    val author: String = "",
    val genre: String = "",
    val year: String = "",
    val publisher: String = "",
    val pages: String = "",
    val isbn: String = "",
) {
    fun toBook(id: String, owned: Boolean, addedAt: Long) = Book(
        id = id,
        title = title,
        subtitle = subtitle,
        author = author,
        genre = genre,
        year = year,
        publisher = publisher,
        pages = pages,
        isbn = isbn,
        owned = owned,
        addedAt = addedAt,
    )
}

enum class ShelfView(val title: String, val empty: String) {
    All("Shelf", "Your shelf is empty. Tap + to add a book by scanning its barcode or searching for it."),
    Unread("Unread", "No unread books."),
    Read("Read", "No books marked read yet. Open a book and turn on Read."),
    Wishlist("Wishlist", "Books you'd like to get go here. Tap +, find a book and choose Add to wishlist.");

    fun includes(book: Book): Boolean = when (this) {
        All -> book.owned
        Unread -> book.owned && !book.read
        Read -> book.owned && book.read
        Wishlist -> !book.owned
    }
}

private val LEADING_ARTICLE = Regex("^(the|a|an)\\s+", RegexOption.IGNORE_CASE)

fun sortKey(title: String): String = title.trim().replace(LEADING_ARTICLE, "").lowercase()

fun booksIn(view: ShelfView, books: List<Book>): List<Book> =
    books.filter(view::includes).sortedWith(compareBy({ sortKey(it.title) }, { it.author.lowercase() }))

fun describe(book: Book): String = listOfNotNull(
    book.author.ifBlank { null },
    when {
        !book.owned -> "Wishlist"
        book.read -> "Read"
        else -> null
    },
).joinToString(" · ")

fun sameBook(a: Book, title: String, author: String, isbn: String): Boolean {
    if (isbn.isNotEmpty() && a.isbn == isbn) return true
    return sortKey(a.title) == sortKey(title) && a.author.lowercase() == author.lowercase() && title.isNotBlank()
}

private val YEAR = Regex("\\b(1[0-9]{3}|20[0-9]{2})\\b")

// Open Library dates come as "2012", "March 2012", "2012-03-01" and so on.
fun yearOf(date: String?): String = date?.let { YEAR.find(it)?.value }.orEmpty()

// More than two names is usually an illustrator or translator list; keep it short.
fun joinAuthors(names: List<String>): String {
    val distinct = names.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    return when {
        distinct.size <= 2 -> distinct.joinToString(", ")
        else -> distinct.take(2).joinToString(", ") + " and others"
    }
}

// The statuses a list can switch a book between. Wishlist books keep their read flag.
enum class BookStatus(val label: String) {
    Unread("Unread"),
    Read("Read"),
    Wishlist("Wishlist"),
    WishlistRead("Wishlist, read");

    fun applyTo(book: Book): Book = when (this) {
        Unread -> book.copy(owned = true, read = false)
        Read -> book.copy(owned = true, read = true)
        Wishlist -> book.copy(owned = false, read = false)
        WishlistRead -> book.copy(owned = false, read = true)
    }

    companion object {
        fun of(book: Book): BookStatus = when {
            book.owned && book.read -> Read
            book.owned -> Unread
            book.read -> WishlistRead
            else -> Wishlist
        }
    }
}

enum class TagKind { Author, Genre }

private val AUTHOR_SEPARATORS = Regex("\\s*(,|;|&|\\band\\b)\\s*")
private val GENRE_SEPARATORS = Regex("\\s*[,;/]\\s*")

// "Neil Gaiman, Terry Pratchett" is two authors; "Fantasy, Children's" two genres.
fun tagsOf(book: Book, kind: TagKind): List<String> {
    val (text, separators) = when (kind) {
        TagKind.Author -> book.author to AUTHOR_SEPARATORS
        TagKind.Genre -> book.genre to GENRE_SEPARATORS
    }
    return text.split(separators)
        .map { it.trim() }
        .filter { it.isNotEmpty() && !(kind == TagKind.Author && it.equals("others", ignoreCase = true)) }
        .distinctBy { it.lowercase() }
}

fun booksWithTag(kind: TagKind, tag: String, books: List<Book>): List<Book> =
    books.filter { book -> tagsOf(book, kind).any { it.equals(tag, ignoreCase = true) } }
        .sortedWith(compareBy({ !it.owned }, { sortKey(it.title) }))
