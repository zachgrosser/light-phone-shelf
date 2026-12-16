package com.zachgrosser.shelf

import kotlinx.serialization.Serializable

// Each type is its own library. Music and video share the book fields under other names:
// the artist or director is the creator, the label or studio the publisher, tracks or
// minutes the length, and the barcode the code.
enum class MediaType(
    val title: String,
    val noun: String,
    val nouns: String,
    val creator: String,
    val publisher: String,
    val length: String,
    val code: String,
    val released: String,
    val fileName: String,
) {
    Book("Books", "book", "books", "Author", "Publisher", "Pages", "ISBN", "Published", "books.csv"),
    CD("CDs", "CD", "CDs", "Artist", "Label", "Tracks", "Barcode", "Released", "cds.csv"),
    Cassette("Cassettes", "cassette", "cassettes", "Artist", "Label", "Tracks", "Barcode", "Released", "cassettes.csv"),
    Vinyl("Vinyl", "record", "records", "Artist", "Label", "Tracks", "Barcode", "Released", "vinyl.csv"),
    DVD("DVDs", "DVD", "DVDs", "Director", "Studio", "Minutes", "Barcode", "Released", "dvds.csv"),
    BluRay("Blu-rays", "Blu-ray", "Blu-rays", "Director", "Studio", "Minutes", "Barcode", "Released", "blu-rays.csv"),
    VHS("VHS", "VHS tape", "VHS tapes", "Director", "Studio", "Minutes", "Barcode", "Released", "vhs.csv");

    val isBook: Boolean get() = this == Book

    val isMusic: Boolean get() = this == CD || this == Cassette || this == Vinyl

    // Books are read and films watched. Music is just owned or wished for.
    val done: String? get() = when {
        isBook -> "Read"
        isMusic -> null
        else -> "Watched"
    }

    val hasDone: Boolean get() = done != null

    val notDone: String get() = if (isBook) "Unread" else "Unwatched"

    val heading: String get() = noun.replaceFirstChar { it.uppercase() }

    fun count(n: Int) = if (n == 1) "1 $noun" else "$n $nouns"

    companion object {
        private val WORDS = Regex("[^a-z0-9]+")
        private val MULTIPLE = Regex("^[0-9]+x")

        // "CD", "Cassette", Discogs formats like "2xLP, Album", LibraryThing's "Book" and so on.
        fun parse(text: String?): MediaType? {
            val words = text.orEmpty().lowercase().split(WORDS).map { it.replace(MULTIPLE, "") }.toSet()
            return when {
                words.any { it in setOf("vhs", "videocassette", "videotape") } -> VHS
                words.any { it in setOf("bluray", "blu", "bd") } -> BluRay
                words.any { it in setOf("dvd", "dvds") } -> DVD
                words.any { it in setOf("cassette", "cassettes", "cass", "tape", "tapes") } -> Cassette
                words.any { it in setOf("cd", "cds", "cdr") } -> CD
                words.any { it in setOf("vinyl", "lp", "lps", "record", "records") } -> Vinyl
                words.any { it in setOf("book", "books", "hardcover", "paperback", "ebook") } -> Book
                else -> null
            }
        }
    }
}

@Serializable
data class Item(
    val id: String,
    val type: MediaType = MediaType.Book,
    val title: String,
    val subtitle: String = "",
    val creator: String = "",
    val genre: String = "",
    val year: String = "",
    val publisher: String = "",
    val length: String = "",
    val code: String = "",
    // Read for books, watched for films.
    val read: Boolean = false,
    // false means it's on the wishlist.
    val owned: Boolean = true,
    val notes: String = "",
    val addedAt: Long = 0,
    // The year it joined the library. Empty means the year it was added to Shelf.
    val acquired: String = "",
    // Who has it, and since when (millis). Empty when it's at home.
    val lentTo: String = "",
    val lentSince: Long = 0,
    // Where it's kept, in the owner's own words: "Attic, box 3".
    val location: String = "",
) {
    val isLent: Boolean get() = lentTo.isNotBlank()

    val acquiredYear: String
        get() = acquired.ifEmpty { if (addedAt > 0) yearAt(addedAt) else "" }

    // Coming off the wishlist: acquired this year, unless it already says otherwise.
    fun owning(now: Long): Item =
        if (owned) this else copy(owned = true, acquired = acquired.ifEmpty { yearAt(now) })
}

// Something found in a catalog, before it's saved. [ref] is the catalog's own id, for filling
// in details later, and [about] a line for the search results that isn't kept.
data class Candidate(
    val title: String,
    val subtitle: String = "",
    val creator: String = "",
    val genre: String = "",
    val year: String = "",
    val publisher: String = "",
    val length: String = "",
    val code: String = "",
    val ref: String = "",
    val about: String = "",
) {
    fun toItem(id: String, type: MediaType, owned: Boolean, addedAt: Long, acquired: String = "") = Item(
        id = id,
        type = type,
        title = title,
        subtitle = subtitle,
        creator = creator,
        genre = genre,
        year = year,
        publisher = publisher,
        length = length,
        code = code,
        owned = owned,
        addedAt = addedAt,
        acquired = acquired,
    )
}

enum class ShelfView {
    All, Unread, Read, LentOut, Wishlist;

    fun title(type: MediaType) = when (this) {
        All -> type.title
        Unread -> type.notDone
        Read -> type.done ?: name
        LentOut -> "Lent out"
        Wishlist -> name
    }

    fun detail(type: MediaType) = when (this) {
        All -> "Every ${type.noun} you own"
        Unread -> "${type.nouns.capitalized()} you own and haven't ${type.done?.lowercase()}"
        Read -> "${type.nouns.capitalized()} you own and have ${type.done?.lowercase()}"
        LentOut -> "${type.nouns.capitalized()} someone else has"
        Wishlist -> "${type.nouns.capitalized()} you'd like to get"
    }

    fun empty(type: MediaType) = when (this) {
        All -> "No ${type.nouns} yet. Tap + to add one by scanning its barcode or searching for it."
        Unread -> "No ${type.notDone.lowercase()} ${type.nouns}."
        Read -> "No ${type.nouns} marked ${type.done?.lowercase()} yet. Open a ${type.noun} and turn on ${type.done}."
        LentOut -> "Nothing lent out. To lend a ${type.noun}, open it and tap Lent to."
        Wishlist -> "${type.nouns.capitalized()} you'd like to get go here. " +
            "Tap +, find one and choose Add to wishlist."
    }

    fun includes(item: Item): Boolean = when (this) {
        All -> item.owned
        Unread -> item.owned && !item.read
        Read -> item.owned && item.read
        LentOut -> item.owned && item.isLent
        Wishlist -> !item.owned
    }

    companion object {
        fun of(type: MediaType) = if (type.hasDone) entries else listOf(All, LentOut, Wishlist)
    }
}

private fun String.capitalized() = replaceFirstChar { it.uppercase() }

private val LEADING_ARTICLE = Regex("^(the|a|an)\\s+", RegexOption.IGNORE_CASE)

fun sortKey(title: String): String = title.trim().replace(LEADING_ARTICLE, "").lowercase()

// Loans come longest first, so the ones to ask about are on top.
fun itemsIn(view: ShelfView, items: List<Item>): List<Item> =
    items.filter(view::includes).sortedWith(
        if (view == ShelfView.LentOut) compareBy({ it.lentSince }, { sortKey(it.title) }) else byTitle,
    )

val byTitle: Comparator<Item> = compareBy({ sortKey(it.title) }, { it.creator.lowercase() })

fun describe(item: Item): String = listOfNotNull(
    item.creator.ifBlank { null },
    when {
        !item.owned -> "Wishlist"
        item.isLent -> "Lent to ${item.lentTo}"
        item.read && item.type.hasDone -> item.type.done
        else -> null
    },
).joinToString(" · ")

private val MONTH = java.time.format.DateTimeFormatter.ofPattern("MMMM", java.util.Locale.ENGLISH)
private val MONTH_YEAR = java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", java.util.Locale.ENGLISH)

private fun dateAt(millis: Long) = java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalDate()

// "March 2026", for the Lent to field.
fun monthYear(millis: Long): String = dateAt(millis).format(MONTH_YEAR)

// "since March", or "since March 2025" once it's another year.
fun lentSince(item: Item, now: Long): String {
    if (item.lentSince <= 0) return ""
    val since = dateAt(item.lentSince)
    return "since " + since.format(if (since.year == dateAt(now).year) MONTH else MONTH_YEAR)
}

// "Sam, March 2026"
fun loanValue(item: Item): String =
    listOf(item.lentTo, if (item.lentSince > 0) monthYear(item.lentSince) else "").filter { it.isNotEmpty() }.joinToString(", ")

// "Sam · since March"
fun loanDetail(item: Item, now: Long): String =
    listOf(item.lentTo, lentSince(item, now)).filter { it.isNotEmpty() }.joinToString(" · ")

// "14 books, 3 VHS tapes", in library order.
fun countByType(items: List<Item>): String =
    MediaType.entries.mapNotNull { type -> items.count { it.type == type }.takeIf { it > 0 }?.let(type::count) }
        .joinToString(", ")

// Places in use, with what's in each; "attic" and "Attic" are one place. Wishlist items
// aren't anywhere yet.
fun placesOf(items: List<Item>): List<Pair<String, List<Item>>> =
    items.filter { it.owned && it.location.isNotBlank() }
        .groupBy { it.location.trim().lowercase() }
        .values.map { group -> group.first().location.trim() to group }
        .sortedBy { it.first.lowercase() }

fun inPlace(item: Item, place: String?): Boolean =
    item.owned && if (place == null) item.location.isBlank() else item.location.trim().equals(place, ignoreCase = true)

fun sameItem(a: Item, type: MediaType, title: String, creator: String, code: String): Boolean {
    if (a.type != type) return false
    if (code.isNotEmpty() && a.code == code) return true
    return sortKey(a.title) == sortKey(title) && a.creator.lowercase() == creator.lowercase() && title.isNotBlank()
}

// Albums and films come in several formats; a book is only ever a book.
fun MediaType.sameKind(other: MediaType): Boolean =
    this == other || (isMusic && other.isMusic) || (!isBook && !isMusic && !other.isBook && !other.isMusic)

// Something being added that's already on the shelf, in this library first, then the same album
// or film in another format. Looser than sameItem: a title typed by hand has no creator to check.
fun findOnShelf(items: List<Item>, type: MediaType, title: String, creator: String, code: String): Item? {
    fun matches(item: Item): Boolean {
        if (item.type == type && code.isNotEmpty() && item.code == code) return true
        if (title.isBlank() || sortKey(item.title) != sortKey(title)) return false
        return creator.isBlank() || item.creator.isBlank() || item.creator.equals(creator, ignoreCase = true)
    }
    return items.firstOrNull { it.type == type && matches(it) }
        ?: items.firstOrNull { it.type != type && type.sameKind(it.type) && matches(it) }
}

private val YEAR = Regex("\\b(1[0-9]{3}|20[0-9]{2})\\b")

// Dates come as "2012", "March 2012", "2012-03-01" and so on.
fun yearOf(date: String?): String = date?.let { YEAR.find(it)?.value }.orEmpty()

fun yearAt(millis: Long): String =
    java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).year.toString()

// More than two names is usually an illustrator or translator list; keep it short.
fun joinAuthors(names: List<String>): String {
    val distinct = names.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    return when {
        distinct.size <= 2 -> distinct.joinToString(", ")
        else -> distinct.take(2).joinToString(", ") + " and others"
    }
}

// The statuses a list can switch an item between. Wishlist books and films keep their
// read or watched flag.
enum class Status {
    Unread, Read, Wishlist, WishlistRead, Owned;

    fun label(type: MediaType) = when (this) {
        Unread -> type.notDone
        Read -> type.done.orEmpty()
        Wishlist -> "Wishlist"
        WishlistRead -> "Wishlist, ${type.done?.lowercase()}"
        Owned -> "In library"
    }

    fun detail(type: MediaType) = when (this) {
        Unread, Read -> "On your shelf"
        Wishlist -> "Not yours yet"
        WishlistRead -> "${type.done} it, don't own it"
        Owned -> "One of your ${type.nouns}"
    }

    fun applyTo(item: Item, now: Long): Item = when (this) {
        Unread -> item.owning(now).copy(read = false)
        Read -> item.owning(now).copy(read = true)
        Wishlist -> item.copy(owned = false, read = false)
        WishlistRead -> item.copy(owned = false, read = true)
        Owned -> item.owning(now)
    }

    companion object {
        fun choices(type: MediaType) = if (type.hasDone) listOf(Unread, Read, Wishlist, WishlistRead) else listOf(Owned, Wishlist)

        fun of(item: Item): Status = when {
            !item.type.hasDone -> if (item.owned) Owned else Wishlist
            item.owned && item.read -> Read
            item.owned -> Unread
            item.read -> WishlistRead
            else -> Wishlist
        }
    }
}

enum class TagKind { Creator, Genre }

private val AUTHOR_SEPARATORS = Regex("\\s*(,|;|&|\\band\\b)\\s*")
private val GENRE_SEPARATORS = Regex("\\s*[,;/]\\s*")

// "Neil Gaiman, Terry Pratchett" is two authors (directors too), but "Simon & Garfunkel" is
// one artist. "Fantasy, Children's" is two genres.
fun tagsOf(item: Item, kind: TagKind): List<String> {
    val parts = when {
        kind == TagKind.Genre -> item.genre.split(GENRE_SEPARATORS)
        item.type.isMusic -> listOf(item.creator)
        else -> item.creator.split(AUTHOR_SEPARATORS)
    }
    return parts.map { it.trim() }
        .filter { it.isNotEmpty() && !(kind == TagKind.Creator && it.equals("others", ignoreCase = true)) }
        .distinctBy { it.lowercase() }
}

fun itemsWithTag(type: MediaType, kind: TagKind, tag: String, items: List<Item>): List<Item> =
    items.filter { item -> item.type == type && tagsOf(item, kind).any { it.equals(tag, ignoreCase = true) } }
        .sortedWith(compareBy({ !it.owned }, { sortKey(it.title) }))
