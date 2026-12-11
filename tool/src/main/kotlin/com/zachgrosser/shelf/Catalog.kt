package com.zachgrosser.shelf

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// Where details come from: Open Library for books, MusicBrainz for music, Wikidata for video.
interface Catalog {
    val name: String

    // Who's asked about a scanned barcode, when that's someone else.
    val codeSource: String get() = name

    // null when the catalog doesn't know the code.
    suspend fun byCode(code: String): Result<Candidate?>

    suspend fun search(query: String): Result<List<Candidate>>

    // Search results can be missing details that cost another request, like a record's genre.
    suspend fun complete(candidate: Candidate): Candidate = candidate

    companion object {
        fun of(type: MediaType): Catalog = when {
            type == MediaType.Book -> OpenLibraryApi()
            type.isMusic -> MusicBrainzApi(type)
            else -> WikidataApi()
        }
    }
}

class BusyException(val service: String? = null) : Exception("${service ?: "The catalog"} asked us to slow down")

class CatalogHttpException(val status: Int) : Exception("The catalog answered HTTP $status")

fun errorMessage(error: Throwable, catalog: String): String = messageFor(error, catalog).replaceFirstChar { it.uppercase() }

private fun messageFor(error: Throwable, catalog: String): String = when (error) {
    is LookupsUsedUpException ->
        "UPCitemdb has had too many barcodes from this connection today. Try again tomorrow, or search by title."
    is BusyException -> "${error.service ?: catalog} is busy. Try again in a minute."
    is CatalogHttpException -> "$catalog answered with an error (${error.status}). Try again later."
    is IOException -> "Couldn't reach $catalog. Check the phone is online."
    else -> "Something went wrong looking that up."
}

// Every catalog asks for a User-Agent that says who we are.
internal val catalogClient = HttpClient(OkHttp) {
    install(HttpTimeout) {
        connectTimeoutMillis = 10_000
        requestTimeoutMillis = 25_000
    }
    defaultRequest {
        header(HttpHeaders.UserAgent, "LightPhoneShelf/${BuildConfig.VERSION_NAME} ( https://$SOURCE_CODE_URL )")
    }
    expectSuccess = false
}

internal val catalogJson = Json { ignoreUnknownKeys = true }

internal fun checkStatus(response: HttpResponse) {
    if (response.status == HttpStatusCode.TooManyRequests) throw BusyException()
    if (!response.status.isSuccess()) throw CatalogHttpException(response.status.value)
}

// Like runCatching, but doesn't swallow cancellation.
internal suspend fun <T> catalogCall(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

internal fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.ifEmpty { null }

internal fun JsonObject.strings(key: String): List<String> =
    (this[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

internal fun JsonObject.objects(key: String): List<JsonObject> =
    (this[key] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
