package com.zachgrosser.shelf

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// Open Library: openlibrary.org/developers/api. No key; they ask for a User-Agent that says who we are.

private val USER_AGENT = "LightPhoneShelf/${BuildConfig.VERSION_NAME} ($SOURCE_CODE_URL)"

class RateLimitedException : Exception("Open Library asked us to slow down")

class OpenLibraryHttpException(val status: Int) : Exception("Open Library answered HTTP $status")

fun errorMessage(error: Throwable): String = when (error) {
    is RateLimitedException -> "Open Library is busy. Try again in a minute."
    is OpenLibraryHttpException -> "Open Library answered with an error (${error.status}). Try again later."
    is IOException -> "Couldn't reach Open Library. Check the phone is online."
    else -> "Something went wrong looking that up."
}

class OpenLibraryApi {

    // null when Open Library doesn't know the ISBN.
    suspend fun byIsbn(isbn: String): Result<Candidate?> = apiCall {
        val response = client.get("$BASE/api/books") {
            parameter("bibkeys", "ISBN:$isbn")
            parameter("jscmd", "data")
            parameter("format", "json")
        }
        checkStatus(response)
        val candidate = parseBook(response.bodyAsText(), isbn) ?: return@apiCall null
        if (candidate.genre.isNotEmpty()) return@apiCall candidate
        // Editions often lack subjects; the work they belong to usually has them.
        val work = client.get("$BASE/search.json") {
            parameter("q", "isbn:$isbn")
            parameter("fields", "subject")
            parameter("limit", 1)
        }
        if (!work.status.isSuccess()) return@apiCall candidate
        val subjects = parseSearch(work.bodyAsText()).firstOrNull()?.genre.orEmpty()
        candidate.copy(genre = subjects)
    }

    // Open Library matches words exactly, so a fuzzy title search runs alongside the plain one
    // and Shelf ranks the two together.
    suspend fun search(query: String): Result<List<Candidate>> = apiCall {
        coroutineScope {
            val plain = async { searchOnce(query) }
            val fuzzy = async { fuzzyTitleQuery(query)?.let { runCatching { searchOnce(it) }.getOrDefault(emptyList()) }.orEmpty() }
            val results = (plain.await() + fuzzy.await()).distinctBy { key(it) }
            Fuzzy.rankCandidates(query, results).take(MAX_RESULTS)
        }
    }

    private suspend fun searchOnce(q: String): List<Candidate> {
        val response = client.get("$BASE/search.json") {
            parameter("q", q)
            parameter("fields", SEARCH_FIELDS)
            parameter("limit", 20)
        }
        checkStatus(response)
        return parseSearch(response.bodyAsText())
    }

    private fun checkStatus(response: HttpResponse) {
        if (response.status == HttpStatusCode.TooManyRequests) throw RateLimitedException()
        if (!response.status.isSuccess()) throw OpenLibraryHttpException(response.status.value)
    }

    // Like runCatching, but doesn't swallow cancellation.
    private suspend fun <T> apiCall(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    companion object {
        private const val BASE = "https://openlibrary.org"
        private const val MAX_RESULTS = 15
        private const val SEARCH_FIELDS =
            "title,subtitle,author_name,first_publish_year,subject,number_of_pages_median"

        private val json = Json { ignoreUnknownKeys = true }

        private val client = HttpClient(OkHttp) {
            install(HttpTimeout) {
                connectTimeoutMillis = 10_000
                requestTimeoutMillis = 25_000
            }
            defaultRequest { header(HttpHeaders.UserAgent, USER_AGENT) }
            expectSuccess = false
        }

        private fun key(candidate: Candidate) =
            sortKey(candidate.title) + "|" + candidate.author.substringBefore(",").lowercase().trim()

        // title:(projet~ OR hail~ OR marry~). Fuzzy matching only works on titles there.
        fun fuzzyTitleQuery(query: String): String? {
            val words = Fuzzy.queryTokens(query).filter { it.length >= 3 }
            if (words.isEmpty()) return null
            return "title:(" + words.joinToString(" OR ") { "$it~" } + ")"
        }

        fun parseBook(body: String, isbn: String): Candidate? {
            val root = json.parseToJsonElement(body) as? JsonObject ?: return null
            val book = root.values.firstOrNull() as? JsonObject ?: return null
            val title = book.string("title") ?: return null
            return Candidate(
                title = title,
                subtitle = book.string("subtitle").orEmpty(),
                author = joinAuthors(book.names("authors")),
                genre = Genres.from(book.names("subjects")),
                year = yearOf(book.string("publish_date")),
                publisher = book.names("publishers").firstOrNull().orEmpty(),
                pages = book["number_of_pages"]?.let { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(),
                isbn = isbn,
            )
        }

        fun parseSearch(body: String): List<Candidate> {
            val root = json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
            val docs = root["docs"] as? JsonArray ?: return emptyList()
            return docs.mapNotNull { element ->
                val doc = element as? JsonObject ?: return@mapNotNull null
                Candidate(
                    title = doc.string("title") ?: return@mapNotNull null,
                    subtitle = doc.string("subtitle").orEmpty(),
                    author = joinAuthors(doc.strings("author_name")),
                    genre = Genres.from(doc.strings("subject")),
                    year = doc.string("first_publish_year").orEmpty(),
                    pages = doc.string("number_of_pages_median").orEmpty(),
                )
            }
        }

        private fun JsonObject.string(key: String): String? =
            (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.ifEmpty { null }

        private fun JsonObject.strings(key: String): List<String> =
            (this[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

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
