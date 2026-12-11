package com.zachgrosser.shelf

import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject

// A shop's name for a barcode, from UPCitemdb's free plan (upcitemdb.com): no key, but only
// about 100 lookups a day for each internet connection.
object UpcItemDb {

    const val NAME = "UPCitemdb"
    private const val LOOKUP = "https://api.upcitemdb.com/prod/trial/lookup"

    // Sorting a scan and then looking it up in its library asks about the same barcode twice.
    private val lock = Mutex()
    private val known = mutableMapOf<String, String?>()

    suspend fun title(code: String): String? {
        lock.withLock { if (code in known) return known[code] }
        val response = catalogClient.get(LOOKUP) { parameter("upc", code) }
        val title = when (response.status) {
            HttpStatusCode.TooManyRequests -> throw LookupsUsedUpException()
            HttpStatusCode.NotFound -> null
            else -> {
                checkStatus(response)
                parseTitle(response.bodyAsText())
            }
        }
        lock.withLock { known[code] = title }
        return title
    }

    fun parseTitle(body: String): String? {
        val root = catalogJson.parseToJsonElement(body) as? JsonObject ?: return null
        return root.objects("items").firstNotNullOfOrNull { it.string("title") }
    }
}

class LookupsUsedUpException : Exception("UPCitemdb's free lookups are used up for now")
