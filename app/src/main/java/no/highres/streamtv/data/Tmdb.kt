package no.highres.streamtv.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Looks up posters, titles and descriptions (English) on TMDB. Results (also misses) are cached on disk,
 * so each title is fetched once. Without a token everything returns null and the app shows plain tiles.
 */
class Tmdb(context: Context, private val token: String) {
    @Serializable
    private data class CacheEntry(val artwork: Artwork? = null, val fetchedAt: Long, val episodes: Map<String, String> = emptyMap())

    private val http = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }
    private val cacheFile = File(context.filesDir, "tmdb-cache-en.json")
    private val cache: MutableMap<String, CacheEntry> =
        runCatching { json.decodeFromString<Map<String, CacheEntry>>(cacheFile.readText()).toMutableMap() }.getOrDefault(mutableMapOf())
    private var genres: Map<Int, String>? = null

    val enabled: Boolean get() = token.isNotBlank()

    @Synchronized
    private fun persist() { runCatching { cacheFile.writeText(json.encodeToString(cache.toMap())) } }

    private fun get(path: String, params: Map<String, String>): JsonObject? {
        val url = ("https://api.themoviedb.org/3$path").toHttpUrl().newBuilder().apply {
            params.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        val req = Request.Builder().url(url).header("Authorization", "Bearer $token").header("Accept", "application/json").build()
        return runCatching {
            http.newCall(req).execute().use { r -> if (r.isSuccessful) json.parseToJsonElement(r.body!!.string()).jsonObject else null }
        }.getOrNull()
    }

    private fun genreName(ids: List<Int>, tv: Boolean): String? {
        if (genres == null) {
            val map = HashMap<Int, String>()
            for (kind in listOf("movie", "tv")) {
                get("/genre/$kind/list", mapOf("language" to "en-US"))?.get("genres")?.jsonArray?.forEach {
                    val o = it.jsonObject
                    map[o["id"]!!.jsonPrimitive.int] = o["name"]!!.jsonPrimitive.content.replaceFirstChar { c -> c.uppercase() }
                }
            }
            if (map.isNotEmpty()) genres = map
        }
        return ids.firstNotNullOfOrNull { genres?.get(it) }
    }

    /** Blocking; call on a background thread. */
    fun lookup(title: String, year: Int?, tv: Boolean): Artwork? {
        if (!enabled || title.isBlank()) return null
        val key = "${if (tv) "tv" else "movie"}|${title.lowercase()}|${year ?: ""}"
        cache[key]?.let { if (it.artwork != null || System.currentTimeMillis() - it.fetchedAt < 7L * 24 * 3600_000) return it.artwork }

        fun search(lang: String, withYear: Boolean): JsonObject? {
            val p = mutableMapOf("query" to title, "language" to lang, "include_adult" to "false")
            if (withYear && year != null) p[if (tv) "first_air_date_year" else "year"] = year.toString()
            return get(if (tv) "/search/tv" else "/search/movie", p)?.get("results")?.jsonArray?.firstOrNull()?.jsonObject
        }
        val hit = search("en-US", true) ?: (if (year != null) search("en-US", false) else null)
        val artwork = hit?.let { o ->
            val id = o["id"]!!.jsonPrimitive.int
            var overview = o["overview"]?.jsonPrimitive?.content.orEmpty()
            if (overview.isBlank()) {
                overview = get(if (tv) "/tv/$id" else "/movie/$id", mapOf("language" to "en-US"))?.get("overview")?.jsonPrimitive?.content.orEmpty()
            }
            val date = o[if (tv) "first_air_date" else "release_date"]?.jsonPrimitive?.content.orEmpty()
            Artwork(
                tmdbId = id,
                title = o[if (tv) "name" else "title"]?.jsonPrimitive?.content ?: title,
                year = date.take(4).toIntOrNull() ?: year,
                overview = overview.ifBlank { null },
                genre = genreName(o["genre_ids"]?.jsonArray?.mapNotNull { it.jsonPrimitive.intOrNull } ?: emptyList(), tv),
                posterPath = o["poster_path"]?.jsonPrimitive?.content?.takeIf { it != "null" },
                backdropPath = o["backdrop_path"]?.jsonPrimitive?.content?.takeIf { it != "null" },
            )
        }
        synchronized(this) { cache[key] = CacheEntry(artwork, System.currentTimeMillis()) }
        persist()
        return artwork
    }

    /** Episode names for one season, keyed by episode number. Blocking. */
    fun episodeNames(showId: Int, season: Int): Map<Int, String> {
        if (!enabled) return emptyMap()
        val key = "season|$showId|$season"
        cache[key]?.let { return it.episodes.mapKeys { e -> e.key.toInt() } }
        val names = get("/tv/$showId/season/$season", mapOf("language" to "en-US"))?.get("episodes")?.jsonArray?.mapNotNull {
            val o = it.jsonObject
            val n = o["episode_number"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            n.toString() to (o["name"]?.jsonPrimitive?.content ?: return@mapNotNull null)
        }?.toMap() ?: return emptyMap()
        synchronized(this) { cache[key] = CacheEntry(null, System.currentTimeMillis(), names) }
        persist()
        return names.mapKeys { it.key.toInt() }
    }
}
