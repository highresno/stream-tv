package no.highres.streamtv.core.subtitle

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import no.highres.streamtv.core.library.SubtitleFiles

/** One subtitle found on OpenSubtitles.com. [hashMatch] means it was made for this exact file. */
data class OnlineSubtitle(
    val fileId: Long,
    val language: String?,
    val release: String,
    val fileName: String,
    val downloads: Int,
    val hashMatch: Boolean,
    val fps: Double?,
)

/** Pure parts of the OpenSubtitles.com REST API: query building, response parsing and ranking. */
object OnlineSubtitles {
    const val BASE_URL = "https://api.opensubtitles.com/api/v1"

    /** Languages asked for, Norwegian first. OpenSubtitles uses "no" for Norwegian. */
    val LANGUAGES = listOf("no", "en")

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Search parameters. OpenSubtitles wants them lower case and sorted by name, otherwise it
     * answers with a redirect. [hash] comes from [OsHash]; title and year are a fallback.
     */
    fun searchParams(hash: String?, title: String, year: Int?, season: Int?, episode: Int?): List<Pair<String, String>> {
        val p = ArrayList<Pair<String, String>>()
        if (episode != null) p += "episode_number" to episode.toString()
        p += "languages" to LANGUAGES.sorted().joinToString(",")
        if (hash != null) p += "moviehash" to hash
        p += "query" to title.lowercase().trim()
        if (season != null) p += "season_number" to season.toString()
        if (year != null && season == null) p += "year" to year.toString()
        return p.sortedBy { it.first }
    }

    fun parseSearch(body: String): List<OnlineSubtitle> {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return emptyList()
        val data = root["data"]?.let { runCatching { it.jsonArray }.getOrNull() } ?: return emptyList()
        return data.mapNotNull { el ->
            val a = (el as? JsonObject)?.get("attributes") as? JsonObject ?: return@mapNotNull null
            val file = a["files"]?.let { runCatching { it.jsonArray.firstOrNull()?.jsonObject }.getOrNull() } ?: return@mapNotNull null
            val id = file["file_id"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
            OnlineSubtitle(
                fileId = id,
                language = SubtitleFiles.normalizeLanguage(a["language"]?.jsonPrimitive?.content),
                release = a["release"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: file["file_name"]?.jsonPrimitive?.content.orEmpty(),
                fileName = file["file_name"]?.jsonPrimitive?.content.orEmpty(),
                downloads = a["download_count"]?.jsonPrimitive?.intOrNull ?: 0,
                hashMatch = a["moviehash_match"]?.jsonPrimitive?.booleanOrNull ?: false,
                fps = a["fps"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0 },
            )
        }
    }

    /** Exact-file matches first, then Norwegian before English, then the most downloaded. */
    fun rank(results: List<OnlineSubtitle>): List<OnlineSubtitle> =
        results.distinctBy { it.fileId }.sortedWith(
            compareBy<OnlineSubtitle>({ !it.hashMatch }, { SubtitleFiles.rank(it.language) }, { -it.downloads }),
        )

    data class Login(val token: String, val baseUrl: String)

    fun parseLogin(body: String): Login? {
        val o = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val token = o["token"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: return null
        val host = o["base_url"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
        return Login(token, host?.let { "https://${it.removePrefix("https://").trimEnd('/')}/api/v1" } ?: BASE_URL)
    }

    /** Answer to a download request: where to fetch the file, and how many downloads are left today. */
    data class DownloadLink(val url: String?, val remaining: Int?, val resetTime: String?, val message: String?)

    fun parseDownload(body: String): DownloadLink {
        val o = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return DownloadLink(null, null, null, null)
        return DownloadLink(
            url = o["link"]?.jsonPrimitive?.content?.takeIf { it.startsWith("http") },
            remaining = o["remaining"]?.jsonPrimitive?.intOrNull,
            resetTime = o["reset_time"]?.jsonPrimitive?.content,
            message = o["message"]?.jsonPrimitive?.content,
        )
    }
}

/** OpenSubtitles' file hash: size plus the 64-bit little-endian sums of the first and last 64 KB. */
object OsHash {
    const val CHUNK = 65536

    /** [head] and [tail] are the first and last [CHUNK] bytes of a file of [size] bytes (at least 2 * CHUNK). */
    fun compute(size: Long, head: ByteArray, tail: ByteArray): String? {
        if (size < 2L * CHUNK || head.size < CHUNK || tail.size < CHUNK) return null
        var h = size
        h += sum(head)
        h += sum(tail)
        return "%016x".format(h)
    }

    private fun sum(b: ByteArray): Long {
        var s = 0L
        var i = 0
        while (i + 8 <= CHUNK) {
            var v = 0L
            for (k in 7 downTo 0) v = (v shl 8) or (b[i + k].toLong() and 0xFF)
            s += v
            i += 8
        }
        return s
    }
}
