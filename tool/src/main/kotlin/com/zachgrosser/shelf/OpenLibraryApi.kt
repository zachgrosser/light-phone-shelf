package com.zachgrosser.shelf

import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// Open Library: openlibrary.org/developers/api. No key needed.

class OpenLibraryApi : Catalog {

    override val name = "Open Library"

    override suspend fun byCode(code: String): Result<Candidate?> = catalogCall {
        val response = catalogClient.get("$BASE/api/books") {
            parameter("bibkeys", "ISBN:$code")
            parameter("jscmd", "data")
            parameter("format", "json")
        }
        checkStatus(response)
        val candidate = parseBook(response.bodyAsText(), code) ?: return@catalogCall null
        if (candidate.genre.isNotEmpty()) return@catalogCall candidate
        // Editions often lack subjects; the work they belong to usually has them.
        val work = catalogClient.get("$BASE/search.json") {
            parameter("q", "isbn:$code")
            parameter("fields", "subject")
            parameter("limit", 1)
        }
        if (!work.status.isSuccess()) return@catalogCall candidate
        val subjects = parseSearch(work.bodyAsText()).firstOrNull()?.genre.orEmpty()
        candidate.copy(genre = subjects)
    }

    // Open Library matches words exactly, so a fuzzy title search runs alongside the plain one
    // and Shelf ranks the two together.
    override suspend fun search(query: String): Result<List<Candidate>> = catalogCall {
        coroutineScope {
            val plain = async { searchOnce(query) }
            val fuzzy = async { fuzzyTitleQuery(query)?.let { runCatching { searchOnce(it) }.getOrDefault(emptyList()) }.orEmpty() }
            val results = (plain.await() + fuzzy.await()).distinctBy { key(it) }
            Fuzzy.rankCandidates(query, results).take(MAX_RESULTS)
        }
    }

    private suspend fun searchOnce(q: String): List<Candidate> {
        val response = catalogClient.get("$BASE/search.json") {
            parameter("q", q)
            parameter("fields", SEARCH_FIELDS)
            parameter("limit", 20)
        }
        checkStatus(response)
        return parseSearch(response.bodyAsText())
    }



    companion object {
        private const val BASE = "https://openlibrary.org"
        private const val MAX_RESULTS = 15
        private const val SEARCH_FIELDS =
            "title,subtitle,author_name,first_publish_year,subject,number_of_pages_median"


        private fun key(candidate: Candidate) =
            sortKey(candidate.title) + "|" + candidate.creator.substringBefore(",").lowercase().trim()

        // title:(projet~ OR hail~ OR marry~). Fuzzy matching only works on titles there.
        fun fuzzyTitleQuery(query: String): String? {
            val words = Fuzzy.queryTokens(query).filter { it.length >= 3 }
            if (words.isEmpty()) return null
            return "title:(" + words.joinToString(" OR ") { "$it~" } + ")"
        }

        fun parseBook(body: String, isbn: String): Candidate? {
            val root = catalogJson.parseToJsonElement(body) as? JsonObject ?: return null
            val book = root.values.firstOrNull() as? JsonObject ?: return null
            val title = book.string("title") ?: return null
            return Candidate(
                title = title,
                subtitle = book.string("subtitle").orEmpty(),
                creator = joinAuthors(book.names("authors")),
                genre = Genres.from(book.names("subjects")),
                year = yearOf(book.string("publish_date")),
                publisher = book.names("publishers").firstOrNull().orEmpty(),
                length = book["number_of_pages"]?.let { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(),
                code = isbn,
            )
        }

        fun parseSearch(body: String): List<Candidate> {
            val root = catalogJson.parseToJsonElement(body) as? JsonObject ?: return emptyList()
            val docs = root["docs"] as? JsonArray ?: return emptyList()
            return docs.mapNotNull { element ->
                val doc = element as? JsonObject ?: return@mapNotNull null
                Candidate(
                    title = doc.string("title") ?: return@mapNotNull null,
                    subtitle = doc.string("subtitle").orEmpty(),
                    creator = joinAuthors(doc.strings("author_name")),
                    genre = Genres.from(doc.strings("subject")),
                    year = doc.string("first_publish_year").orEmpty(),
                    length = doc.string("number_of_pages_median").orEmpty(),
                )
            }
        }

        // [{"name": "..."}], or sometimes plain strings.
        private fun JsonObject.names(key: String): List<String> =
            (this[key] as? JsonArray).orEmpty().mapNotNull { item: JsonElement ->
                when (item) {
                    is JsonObject -> (item["name"] as? JsonPrimitive)?.contentOrNull
                    is JsonPrimitive -> item.contentOrNull
                    else -> null
                }
            }
    }
}
