package com.zachgrosser.shelf

import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// Films and TV from Wikidata (wikidata.org/w/api.php), no key. Wikidata describes works, not
// discs, so a scanned barcode is first turned into a product title by UPCitemdb's free plan
// (100 lookups a day, no key), then looked up by that title.
class WikidataApi : Catalog {

    override val name = "Wikidata"
    override val codeSource = "UPCitemdb"

    override suspend fun byCode(code: String): Result<Candidate?> = catalogCall {
        val product = productTitle(code) ?: return@catalogCall null
        val title = cleanProductTitle(product)
        var found: String? = null
        for (attempt in titleAttempts(title)) {
            found = searchIds(attempt, fuzzy = false).firstOrNull()
            if (found != null) break
        }
        val candidate = found?.let { details(it) } ?: Candidate(title)
        candidate.copy(code = code)
    }

    // Wikidata only allows typos with "~", so plain and fuzzy searches run together.
    override suspend fun search(query: String): Result<List<Candidate>> = catalogCall {
        val ids = coroutineScope {
            val plain = async { searchIds(query, fuzzy = false) }
            val fuzzy = async { runCatching { searchIds(query, fuzzy = true) }.getOrDefault(emptyList()) }
            (plain.await() + fuzzy.await()).distinct().take(MAX_RESULTS)
        }
        if (ids.isEmpty()) return@catalogCall emptyList()
        val summaries = parseSummaries(api("action" to "wbgetentities", "props" to "labels|descriptions", "languages" to "en|mul", "ids" to ids.joinToString("|")), ids)
        Fuzzy.rankCandidates(query, summaries)
    }

    override suspend fun complete(candidate: Candidate): Candidate {
        if (candidate.ref.isEmpty()) return candidate
        return catalogCall { details(candidate.ref) }.getOrNull()
            ?.copy(code = candidate.code)
            ?: candidate.copy(about = "")
    }

    private suspend fun searchIds(text: String, fuzzy: Boolean): List<String> {
        val q = searchQuery(text, fuzzy) ?: return emptyList()
        return parseSearchIds(api("action" to "query", "list" to "search", "srlimit" to "10", "srsearch" to q))
    }

    private suspend fun details(id: String): Candidate? {
        val entity = api("action" to "wbgetentities", "props" to "labels|claims", "languages" to "en|mul", "ids" to id)
        val refs = referencedIds(entity, id)
        val labels = if (refs.isEmpty()) "{}" else {
            api("action" to "wbgetentities", "props" to "labels", "languages" to "en|mul", "ids" to refs.take(50).joinToString("|"))
        }
        return parseDetails(entity, labels, id)
    }

    private suspend fun api(vararg params: Pair<String, String>): String {
        val response = catalogClient.get(API) {
            params.forEach { (key, value) -> parameter(key, value) }
            parameter("format", "json")
        }
        checkStatus(response)
        return response.bodyAsText()
    }

    private suspend fun productTitle(code: String): String? {
        val response = catalogClient.get(UPC_LOOKUP) { parameter("upc", code) }
        if (response.status == HttpStatusCode.TooManyRequests) throw BusyException(codeSource)
        if (response.status == HttpStatusCode.NotFound) return null
        checkStatus(response)
        val root = catalogJson.parseToJsonElement(response.bodyAsText()) as? JsonObject ?: return null
        return root.objects("items").firstNotNullOfOrNull { it.string("title") }
    }

    companion object {
        private const val API = "https://www.wikidata.org/w/api.php"
        private const val UPC_LOOKUP = "https://api.upcitemdb.com/prod/trial/lookup"
        private const val MAX_RESULTS = 12

        // Films have a director; TV series don't always. Games and franchises have directors
        // too, so they're left out.
        private const val FILTER = "haswbstatement:P57|haswbstatement:P31=Q5398426 " +
            "-haswbstatement:P31=Q7889 -haswbstatement:P31=Q24856 -haswbstatement:P31=Q196600"

        private const val DIRECTOR = "P57"
        private const val CREATOR = "P170"
        private const val GENRE = "P136"
        private const val STUDIO = "P272"
        private const val RELEASED = "P577"
        private const val DURATION = "P2047"

        fun searchQuery(text: String, fuzzy: Boolean): String? {
            val words = Fuzzy.tokens(text)
            if (words.isEmpty()) return null
            val terms = words.joinToString(" ") { if (fuzzy && it.length >= 4) "$it~" else it }
            return "$terms $FILTER"
        }

        private val BRACKETS = Regex("\\s*[(\\[][^)\\]]*[)\\]]")
        private val EXTRAS = Regex(
            "\\b(dvd|blu-?ray|vhs|4k|ultra hd|uhd|widescreen|full ?screen|special|collector'?s|" +
                "anniversary|deluxe|limited|edition|digital copy|digital)\\b|[+&]",
            RegexOption.IGNORE_CASE,
        )

        // "Warner Brothers The Matrix (DVD)" to "Warner Brothers The Matrix".
        fun cleanProductTitle(title: String): String =
            title.replace(BRACKETS, " ").substringBefore(" - ").replace(EXTRAS, " ")
                .replace(Regex("\\s+"), " ").trim()

        // Shop titles often start with the studio ("Warner Brothers The Matrix"), so try
        // without up to three words from the front.
        fun titleAttempts(title: String): List<String> {
            val words = title.split(" ").filter { it.isNotEmpty() }
            return (0..3).map { words.drop(it) }.filter { it.isNotEmpty() }.map { it.joinToString(" ") }.distinct()
        }

        fun parseSearchIds(body: String): List<String> {
            val root = catalogJson.parseToJsonElement(body) as? JsonObject ?: return emptyList()
            val query = root["query"] as? JsonObject ?: return emptyList()
            return query.objects("search").mapNotNull { it.string("title") }
        }

        fun parseSummaries(body: String, ids: List<String>): List<Candidate> {
            val entities = entities(body) ?: return emptyList()
            return ids.mapNotNull { id ->
                val entity = entities[id] as? JsonObject ?: return@mapNotNull null
                val title = label(entity) ?: return@mapNotNull null
                Candidate(title = title, about = text(entity, "descriptions").orEmpty(), ref = id)
            }
        }

        fun referencedIds(body: String, id: String): List<String> {
            val entity = entities(body)?.get(id) as? JsonObject ?: return emptyList()
            return listOf(DIRECTOR, CREATOR, GENRE, STUDIO).flatMap { itemClaims(entity, it) }.distinct()
        }

        fun parseDetails(entityBody: String, labelsBody: String, id: String): Candidate? {
            val entity = entities(entityBody)?.get(id) as? JsonObject ?: return null
            val labels = entities(labelsBody).orEmpty()
            fun names(property: String) = itemClaims(entity, property).mapNotNull { ref -> (labels[ref] as? JsonObject)?.let { label(it) } }
            return Candidate(
                title = label(entity) ?: return null,
                creator = joinAuthors(names(DIRECTOR).ifEmpty { names(CREATOR) }),
                genre = FilmGenres.from(names(GENRE)),
                year = claimValues(entity, RELEASED).mapNotNull { (it as? JsonObject)?.string("time")?.let(::yearOf) }
                    .filter { it.isNotEmpty() }.minOrNull().orEmpty(),
                publisher = names(STUDIO).firstOrNull().orEmpty(),
                length = claimValues(entity, DURATION).firstNotNullOfOrNull { minutes(it as? JsonObject) }.orEmpty(),
                ref = id,
            )
        }

        private fun entities(body: String): JsonObject? =
            (catalogJson.parseToJsonElement(body) as? JsonObject)?.get("entities") as? JsonObject

        // Many labels are now under "mul" (all languages) rather than "en".
        private fun label(entity: JsonObject): String? = text(entity, "labels")

        private fun text(entity: JsonObject, key: String): String? {
            val values = entity[key] as? JsonObject ?: return null
            return listOf("en", "mul").firstNotNullOfOrNull { (values[it] as? JsonObject)?.string("value") }
        }

        private fun claimValues(entity: JsonObject, property: String) =
            ((entity["claims"] as? JsonObject)?.objects(property)).orEmpty().mapNotNull { claim ->
                ((claim["mainsnak"] as? JsonObject)?.get("datavalue") as? JsonObject)?.get("value")
            }

        private fun itemClaims(entity: JsonObject, property: String): List<String> =
            claimValues(entity, property).mapNotNull { (it as? JsonObject)?.string("id") }

        // Durations are usually in minutes, sometimes hours or seconds.
        private fun minutes(value: JsonObject?): String? {
            val amount = value?.string("amount")?.removePrefix("+")?.toDoubleOrNull() ?: return null
            val unit = (value["unit"] as? JsonPrimitive)?.contentOrNull.orEmpty().substringAfterLast('/')
            val minutes = when (unit) {
                "Q7727" -> amount
                "Q25235" -> amount * 60
                "Q11574" -> amount / 60
                else -> return null
            }
            return Math.round(minutes).toString()
        }
    }
}
