package com.zachgrosser.shelf

// Open Library "subjects" mix genres with characters, places, awards and library notes
// ("Hobbits", "nyt:hardcover-fiction=2008-03-16", "Accessible book"). This picks out
// a genre or two by counting how many subjects mention each one.
object Genres {

    private class Genre(val name: String, vararg phrases: String) {
        val patterns = phrases.map { Regex("\\b${Regex.escape(it)}\\b") }
    }

    // Earlier entries win ties. "Fiction" is last so a more specific genre beats it.
    private val GENRES = listOf(
        Genre("Science fiction", "science fiction", "sci fi"),
        Genre("Fantasy", "fantasy"),
        Genre("Mystery", "mystery", "mysteries", "detective", "crime fiction"),
        Genre("Thriller", "thriller", "thrillers", "suspense"),
        Genre("Horror", "horror"),
        Genre("Romance", "romance", "love stories"),
        Genre("Historical fiction", "historical fiction"),
        Genre("Comics", "comic books", "comics", "graphic novels", "graphic novel", "manga"),
        Genre("Poetry", "poetry", "poems"),
        Genre("Drama", "drama", "plays"),
        Genre("Short stories", "short stories"),
        Genre("Young adult", "young adult"),
        Genre("Children's", "juvenile fiction", "juvenile literature", "children's fiction", "children's stories", "picture books"),
        Genre("Biography", "biography", "autobiography"),
        Genre("Memoir", "memoir", "memoirs"),
        Genre("History", "history"),
        Genre("Philosophy", "philosophy"),
        Genre("Psychology", "psychology"),
        Genre("Religion", "religion", "christianity", "buddhism", "islam", "judaism", "bible", "spirituality"),
        Genre("Politics", "politics", "political science"),
        Genre("Economics", "economics"),
        Genre("Business", "business", "management", "entrepreneurship", "personal finance"),
        Genre("Self-help", "self help", "self actualization", "personal development", "success"),
        Genre("Science", "science", "physics", "biology", "chemistry", "astronomy", "evolution"),
        Genre("Mathematics", "mathematics"),
        Genre("Computers", "computers", "computer science", "programming"),
        Genre("Nature", "nature", "natural history", "ecology"),
        Genre("Cooking", "cooking", "cookbooks", "cookery", "recipes"),
        Genre("Travel", "travel"),
        Genre("Art", "art", "painting", "photography"),
        Genre("Music", "music"),
        Genre("Sports", "sports"),
        Genre("Humor", "humor", "humour", "humorous"),
        Genre("Essays", "essays"),
        Genre("Classics", "classic literature", "classics"),
        Genre("Fiction", "fiction", "novel", "novels"),
    )

    private val NAMED_FICTION = setOf("science fiction", "historical fiction")

    // Studies of a book, and library housekeeping, say nothing about its genre.
    private val IGNORED = listOf("criticism", "nyt:", "accessible book", "protected daisy", "in library", "large type")

    fun from(subjects: List<String>, max: Int = 2): String {
        // "science-fiction" and "sci-fi" turn up as often as the spaced spelling.
        val texts = subjects.map { it.lowercase() }
            .filter { text -> IGNORED.none { text.contains(it) } }
            .map { it.replace('-', ' ') }
        val counts = GENRES.associateWith { genre ->
            texts.count { text ->
                // "Science fiction" isn't Science, or a second Fiction.
                val own = genre.name.lowercase() in NAMED_FICTION
                val rest = if (own) text else NAMED_FICTION.fold(text) { t, phrase -> t.replace(phrase, " ") }
                genre.patterns.any { it.containsMatchIn(rest) }
            }
        }.filterValues { it > 0 }
        if (counts.isEmpty()) return ""
        val ranked = counts.entries
            .sortedWith(compareByDescending<Map.Entry<Genre, Int>> { it.value }.thenBy { GENRES.indexOf(it.key) })
            .map { it.key.name }
        // "Fiction" only adds something when it's the only genre found.
        val specific = ranked.filter { it != "Fiction" }
        return (specific.ifEmpty { ranked }).take(max).joinToString(", ")
    }
}

// Wikidata gives films long genre lists ("cyberpunk", "dystopian film", "action thriller").
// Keep the two broadest, most telling ones.
object FilmGenres {

    private val BROAD = listOf(
        "science fiction", "fantasy", "horror", "animated", "documentary", "western", "war",
        "musical", "crime", "mystery", "thriller", "romance", "comedy", "action", "adventure",
        "drama", "family", "children's", "sitcom", "mockumentary", "anime",
    )
    private val SUFFIX = Regex("\\s+(film|television series|television program|series|anime and manga)$")

    fun from(labels: List<String>, max: Int = 2): String {
        val names = labels.map { it.lowercase().trim().replace(SUFFIX, "") }.distinct()
        val broad = BROAD.filter { it in names }
        return (broad.ifEmpty { names.take(1) })
            .take(max)
            .joinToString(", ") { it.replaceFirstChar { c -> c.uppercase() } }
    }
}
