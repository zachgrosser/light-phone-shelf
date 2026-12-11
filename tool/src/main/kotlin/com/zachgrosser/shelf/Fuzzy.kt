package com.zachgrosser.shelf

import java.text.Normalizer

// Typo-tolerant matching for searching the shelf and ranking Open Library results.
object Fuzzy {

    private val STOP_WORDS = setOf("the", "a", "an", "of", "and", "by", "in", "on", "to")
    private val MARKS = Regex("\\p{M}+")
    private val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")

    fun tokens(text: String): List<String> =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(MARKS, "")
            .split(SEPARATORS)
            .filter { it.isNotEmpty() }

    fun queryTokens(query: String): List<String> {
        val all = tokens(query)
        return all.filterNot { it in STOP_WORDS }.ifEmpty { all }
    }

    // 1.0 for the same word, a bit less for a prefix ("hob" for "hobbit"), less again for typos.
    fun wordScore(query: String, word: String): Double {
        if (query == word) return 1.0
        if (query.length >= 2 && word.startsWith(query)) return 0.9
        val allowed = when {
            query.length >= 8 -> 2
            query.length >= 4 -> 1
            else -> 0
        }
        if (allowed == 0) return 0.0
        // Also compare against the start of a longer word, so "hobi" still finds "hobbits".
        val distance = minOf(distance(query, word), distance(query, word.take(query.length)) + 1)
        return if (distance <= allowed) 0.8 - 0.1 * distance else 0.0
    }

    // Average of each query word's best match. 0 if any query word matches nothing.
    fun score(query: String, fields: List<String>): Double {
        val wanted = queryTokens(query)
        if (wanted.isEmpty()) return 0.0
        val words = fields.flatMap { tokens(it) }.distinct()
        if (words.isEmpty()) return 0.0
        val best = wanted.map { q -> words.maxOf { wordScore(q, it) } }
        return if (best.any { it == 0.0 }) 0.0 else best.average()
    }

    fun searchShelf(query: String, books: List<Book>): List<Book> =
        books.map { it to score(query, listOf(it.title, it.subtitle, it.author, it.genre, it.isbn, it.notes)) }
            .filter { it.second > 0.0 }
            .sortedWith(compareByDescending<Pair<Book, Double>> { it.second }.thenBy { sortKey(it.first.title) })
            .map { it.first }

    // Open Library already filtered these; rank by how well title and author fit what was typed,
    // and let words that match nothing lower a result rather than drop it.
    fun rankCandidates(query: String, candidates: List<Candidate>): List<Candidate> {
        val wanted = queryTokens(query)
        if (wanted.isEmpty()) return candidates
        return candidates.withIndex()
            .map { (index, candidate) ->
                val words = (tokens(candidate.title) + tokens(candidate.subtitle) + tokens(candidate.author)).distinct()
                val score = if (words.isEmpty()) 0.0 else wanted.map { q -> words.maxOf { wordScore(q, it) } }.average()
                Triple(candidate, score, index)
            }
            .sortedWith(compareByDescending<Triple<Candidate, Double, Int>> { it.second }.thenBy { it.third })
            .map { it.first }
    }

    // Optimal string alignment distance: Levenshtein plus swapping two neighbouring letters.
    fun distance(a: String, b: String): Int {
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
                }
            }
        }
        return d[a.length][b.length]
    }
}
