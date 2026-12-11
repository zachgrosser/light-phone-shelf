package com.zachgrosser.shelf

import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive

// MusicBrainz: musicbrainz.org/doc/MusicBrainz_API. No key, but at most one request a second.
class MusicBrainzApi(private val type: MediaType) : Catalog {

    override val name = "MusicBrainz"
    override val codeSource = "MusicBrainz or ${UpcItemDb.NAME}"

    // MusicBrainz is missing plenty of barcodes, records especially. A shop usually knows the
    // album, so search for that instead.
    override suspend fun byCode(code: String): Result<Candidate?> = catalogCall {
        release(code)?.let { return@catalogCall complete(it.first.copy(code = code)) }
        UpcItemDb.title(code)?.let { fromProduct(code, it) }
    }

    // A release with this barcode, and its format if it's one Shelf has a library for. One
    // barcode can cover a few pressings, so this library's format comes first.
    suspend fun release(code: String): Pair<Candidate, MediaType?>? {
        val query = "barcode:(" + Barcode.variants(code).joinToString(" OR ") + ")"
        val releases = parseReleases(get("release", "query" to query, "limit" to "10"))
        return releases.firstOrNull { it.second == type } ?: releases.firstOrNull()
    }

    // "Best Coast - California Nights - Music & Performance - Vinyl" finds California Nights.
    // This library's format first, then any; failing both, the shop's title is still a start.
    suspend fun fromProduct(code: String, product: String): Candidate {
        val (artist, album) = albumOfProduct(product)
        val words = "$artist $album"
        val found = albums(words, inFormat = true).firstOrNull() ?: albums(words, inFormat = false).firstOrNull()
        return (found?.let { complete(it) } ?: Candidate(album, creator = artist)).copy(code = code)
    }

    override suspend fun search(query: String): Result<List<Candidate>> = catalogCall {
        albums(query, inFormat = true).take(MAX_RESULTS)
    }

    // Many pressings of the same album come back; each album once.
    private suspend fun albums(text: String, inFormat: Boolean): List<Candidate> {
        val q = searchQuery(text, if (inFormat) type else null) ?: return emptyList()
        val albums = parseReleases(get("release", "query" to q, "limit" to "40"))
            .map { it.first }
            .distinctBy { it.ref.ifEmpty { it.title + "|" + it.creator } }
        return Fuzzy.rankCandidates(text, albums)
    }

    // Genres belong to the album (the release group), not to each pressing.
    override suspend fun complete(candidate: Candidate): Candidate {
        if (candidate.genre.isNotEmpty() || candidate.ref.isEmpty()) return candidate
        return catalogCall { get("release-group/${candidate.ref}", "inc" to "genres") }
            .map { candidate.copy(genre = parseGenres(it)) }
            .getOrDefault(candidate)
    }

    // MusicBrainz answers 503 when it's busy, which is often and usually passes in a few
    // seconds, so back off and try again a few times before giving up.
    private suspend fun get(path: String, vararg params: Pair<String, String>): String = gate.withLock {
        RETRY_WAITS.forEach { pause ->
            val wait = lastRequest + pause - System.currentTimeMillis()
            if (wait > 0) delay(wait)
            val response: HttpResponse = catalogClient.get("$BASE/$path") {
                params.forEach { (key, value) -> parameter(key, value) }
                parameter("fmt", "json")
            }
            lastRequest = System.currentTimeMillis()
            if (response.status != HttpStatusCode.ServiceUnavailable) {
                checkStatus(response)
                return@withLock response.bodyAsText()
            }
        }
        throw BusyException("MusicBrainz")
    }

    companion object {
        private const val BASE = "https://musicbrainz.org/ws/2"
        private const val MAX_RESULTS = 15

        // Time since the last request before each try. The first is their one-a-second limit.
        private val RETRY_WAITS = listOf(1_000L, 3_000L, 5_000L)

        private val gate = Mutex()
        private var lastRequest = 0L

        // Every word has to be in the album title or artist, exactly or (from four letters) with a
        // typo: "rumors fleetwod mac" finds Rumours.
        fun searchQuery(text: String, type: MediaType?): String? {
            val words = Fuzzy.queryTokens(text)
            if (words.isEmpty()) return null
            val format = when (type) {
                MediaType.CD -> " AND format:*CD"
                MediaType.Cassette -> " AND format:*Cassette"
                MediaType.Vinyl -> " AND format:*Vinyl"
                else -> ""
            }
            return words.joinToString(" AND ") { word ->
                val fuzzy = if (word.length >= 4) " OR release:$word~ OR artist:$word~" else ""
                "(release:$word OR artist:$word$fuzzy)"
            } + format
        }

        private val BRACKETS = Regex("\\s*[(\\[][^)\\]]*[)\\]]")
        private val SHOP_PARTS = Regex("^(music|music & performance|vinyl|lp|cd|cassette|tape|album|.*records)$", RegexOption.IGNORE_CASE)
        private val EXTRAS = Regex(
            "\\b(vinyl|[0-9]*x?lp|cd|cassette|180 ?(g|gm|gram)|gatefold|limited|edition|deluxe|remaster(ed)?|reissue|explicit)\\b",
            RegexOption.IGNORE_CASE,
        )
        private val LAST_FIRST = Regex("^([^,]+), ([^,]+)$")

        // Shop titles are mostly "Artist - Album - Category - Format". Returns artist and album,
        // the artist empty when there's only one part.
        fun albumOfProduct(product: String): Pair<String, String> {
            val parts = product.replace(BRACKETS, " ").split(" - ")
                .map { it.replace(EXTRAS, " ").replace(Regex("\\s+"), " ").trim() }
                .filter { it.isNotEmpty() && !SHOP_PARTS.matches(it) }
            if (parts.size < 2) return "" to parts.firstOrNull().orEmpty().ifEmpty { product.trim() }
            // "Stevens, Cat" to "Cat Stevens".
            val artist = LAST_FIRST.matchEntire(parts[0])?.let { "${it.groupValues[2]} ${it.groupValues[1]}" } ?: parts[0]
            return artist to parts[1]
        }

        fun parseReleases(body: String): List<Pair<Candidate, MediaType?>> {
            val root = catalogJson.parseToJsonElement(body) as? JsonObject ?: return emptyList()
            return root.objects("releases").mapNotNull { release ->
                val title = release.string("title") ?: return@mapNotNull null
                val group = release["release-group"] as? JsonObject
                val formats = release.objects("media").mapNotNull { it.string("format") }
                Candidate(
                    title = title,
                    creator = release.objects("artist-credit").joinToString("") {
                        it.string("name").orEmpty() + (it["joinphrase"]?.jsonPrimitive?.content ?: "")
                    }.trim(),
                    year = yearOf(release.string("date")),
                    publisher = release.objects("label-info").firstNotNullOfOrNull { (it["label"] as? JsonObject)?.string("name") }.orEmpty(),
                    length = release["track-count"]?.jsonPrimitive?.content.orEmpty(),
                    code = release.string("barcode").orEmpty(),
                    ref = group?.string("id").orEmpty(),
                ) to formats.firstNotNullOfOrNull { formatOf(it) }
            }
        }

        private fun formatOf(format: String): MediaType? = when {
            format.endsWith("CD", ignoreCase = true) -> MediaType.CD
            format.endsWith("Cassette", ignoreCase = true) -> MediaType.Cassette
            format.endsWith("Vinyl", ignoreCase = true) -> MediaType.Vinyl
            else -> null
        }

        // The two most voted genres, "alternative rock" written as "Alternative rock".
        fun parseGenres(body: String): String {
            val root = catalogJson.parseToJsonElement(body) as? JsonObject ?: return ""
            return root.objects("genres")
                .mapNotNull { genre -> genre.string("name")?.let { it to (genre["count"]?.jsonPrimitive?.int ?: 0) } }
                .sortedByDescending { it.second }
                .take(2)
                .joinToString(", ") { it.first.replaceFirstChar { c -> c.uppercase() } }
        }
    }
}
