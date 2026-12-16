package no.highres.streamtv.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import no.highres.streamtv.core.subtitle.OnlineSubtitle
import no.highres.streamtv.core.subtitle.OnlineSubtitles
import no.highres.streamtv.core.subtitle.OsHash
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Why a search or download did not work, for a clear message in the app. */
class OnlineSubtitleException(val reason: Reason, val detail: String? = null) : IOException(detail ?: reason.name) {
    enum class Reason { NO_KEY, NOT_SIGNED_IN, BAD_LOGIN, QUOTA, NETWORK }
}

/** A downloaded subtitle file and how many downloads are left today (null when unknown). */
data class DownloadResult(val file: File, val remaining: Int?)

/**
 * Searches and downloads subtitles on OpenSubtitles.com. The API key comes from the build
 * (CI secret OPENSUBTITLES_API_KEY); the user's own account gives the daily download quota.
 */
class OpenSubtitlesClient(context: Context, private val apiKey: String) {
    private val prefs = context.getSharedPreferences("opensubtitles", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()
    private val jsonType = "application/json".toMediaType()

    val hasKey: Boolean get() = apiKey.isNotBlank()
    val username: String? get() = prefs.getString("user", null)
    val signedIn: Boolean get() = username != null && prefs.getString("password", null) != null

    private fun request(url: String) = Request.Builder().url(url)
        .header("Api-Key", apiKey)
        .header("User-Agent", USER_AGENT)
        .header("Accept", "application/json")

    /** Checks the account and remembers it. Throws [OnlineSubtitleException]. */
    suspend fun signIn(user: String, password: String) = withContext(Dispatchers.IO) {
        login(user.trim(), password)
        prefs.edit().putString("user", user.trim()).putString("password", password).apply()
    }

    fun signOut() { prefs.edit().clear().apply() }

    private fun login(user: String, password: String): OnlineSubtitles.Login {
        if (!hasKey) throw OnlineSubtitleException(OnlineSubtitleException.Reason.NO_KEY)
        val body = """{"username":${quote(user)},"password":${quote(password)}}""".toRequestBody(jsonType)
        val req = request("${OnlineSubtitles.BASE_URL}/login").post(body).build()
        val (code, text) = call(req)
        val login = OnlineSubtitles.parseLogin(text)
        if (code == 401 || code == 400) throw OnlineSubtitleException(OnlineSubtitleException.Reason.BAD_LOGIN)
        if (login == null) throw OnlineSubtitleException(OnlineSubtitleException.Reason.NETWORK, "HTTP $code")
        prefs.edit().putString("token", login.token).putString("base", login.baseUrl).putLong("token_at", System.currentTimeMillis()).apply()
        return login
    }

    /** A fresh token, logging in again when the saved one is older than a day or [force]. */
    private fun session(force: Boolean = false): OnlineSubtitles.Login {
        val user = username ?: throw OnlineSubtitleException(OnlineSubtitleException.Reason.NOT_SIGNED_IN)
        val token = prefs.getString("token", null)
        val fresh = System.currentTimeMillis() - prefs.getLong("token_at", 0) < 20 * 3600_000L
        if (!force && token != null && fresh) return OnlineSubtitles.Login(token, prefs.getString("base", null) ?: OnlineSubtitles.BASE_URL)
        return login(user, prefs.getString("password", null) ?: throw OnlineSubtitleException(OnlineSubtitleException.Reason.NOT_SIGNED_IN))
    }

    /** Searches by file hash and title; best matches first. Searching does not use the daily quota. */
    suspend fun search(hash: String?, title: String, year: Int?, season: Int?, episode: Int?): List<OnlineSubtitle> = withContext(Dispatchers.IO) {
        if (!hasKey) throw OnlineSubtitleException(OnlineSubtitleException.Reason.NO_KEY)
        val url = "${OnlineSubtitles.BASE_URL}/subtitles".toHttpUrl().newBuilder().apply {
            OnlineSubtitles.searchParams(hash, title, year, season, episode).forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        val (code, text) = call(request(url.toString()).get().build())
        if (code == 401 || code == 403) throw OnlineSubtitleException(OnlineSubtitleException.Reason.NO_KEY, "HTTP $code")
        if (code !in 200..299) throw OnlineSubtitleException(OnlineSubtitleException.Reason.NETWORK, "HTTP $code")
        OnlineSubtitles.rank(OnlineSubtitles.parseSearch(text))
    }

    /** Downloads [sub] into [dir] as [name]. Uses one of the account's daily downloads. */
    suspend fun download(sub: OnlineSubtitle, dir: File, name: String): DownloadResult = withContext(Dispatchers.IO) {
        var s = session()
        var answer = requestLink(s, sub)
        if (answer.first == 401) { s = session(force = true); answer = requestLink(s, sub) }
        val (code, text) = answer
        val link = OnlineSubtitles.parseDownload(text)
        if (code == 406 || (link.url == null && link.remaining == 0)) throw OnlineSubtitleException(OnlineSubtitleException.Reason.QUOTA, link.resetTime)
        val url = link.url ?: throw OnlineSubtitleException(OnlineSubtitleException.Reason.NETWORK, link.message ?: "HTTP $code")
        val bytes = http.newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).build()).execute().use { r ->
            if (!r.isSuccessful) throw OnlineSubtitleException(OnlineSubtitleException.Reason.NETWORK, "HTTP ${r.code}")
            r.body!!.bytes()
        }
        dir.mkdirs()
        val out = File(dir, name)
        out.writeBytes(bytes)
        DownloadResult(out, link.remaining)
    }

    private fun requestLink(s: OnlineSubtitles.Login, sub: OnlineSubtitle): Pair<Int, String> {
        val req = request("${s.baseUrl}/download").header("Authorization", "Bearer ${s.token}")
            .post("""{"file_id":${sub.fileId},"sub_format":"srt"}""".toRequestBody(jsonType)).build()
        return call(req)
    }

    private fun call(req: Request): Pair<Int, String> = try {
        http.newCall(req).execute().use { r -> r.code to (r.body?.string() ?: "") }
    } catch (e: IOException) {
        throw OnlineSubtitleException(OnlineSubtitleException.Reason.NETWORK, e.message)
    }

    private fun quote(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    companion object {
        private const val USER_AGENT = "StreamTV v1"

        /** OpenSubtitles hash of a local file, or null for small or unreadable files. */
        fun hashOf(path: String): String? = runCatching {
            RandomAccessFile(path, "r").use { f ->
                val size = f.length()
                if (size < 2L * OsHash.CHUNK) return null
                val head = ByteArray(OsHash.CHUNK).also { f.seek(0); f.readFully(it) }
                val tail = ByteArray(OsHash.CHUNK).also { f.seek(size - OsHash.CHUNK); f.readFully(it) }
                OsHash.compute(size, head, tail)
            }
        }.getOrNull()
    }
}

/** Downloaded subtitles, kept per video in app storage so they are there next time. */
class OnlineSubtitleFiles(context: Context) {
    private val root = File(context.filesDir, "online-subtitles")

    fun dirFor(videoKey: String): File = File(root, sha1(videoKey))

    /** File name that keeps the language and release, so the menu can label it later. */
    fun nameFor(sub: OnlineSubtitle): String =
        "${sub.language ?: "xx"}__${sub.release.replace(Regex("[^A-Za-z0-9._ -]"), "_").take(80)}__${sub.fileId}.srt"

    fun list(videoKey: String): List<no.highres.streamtv.playback.SubtitleTrack.Downloaded> =
        (dirFor(videoKey).listFiles() ?: emptyArray()).filter { it.isFile && it.length() > 0 }.sortedBy { it.lastModified() }.map { f ->
            val parts = f.nameWithoutExtension.split("__")
            no.highres.streamtv.playback.SubtitleTrack.Downloaded(f.path, parts.getOrNull(0)?.takeIf { it != "xx" }, parts.getOrNull(1).orEmpty())
        }

    private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
}
