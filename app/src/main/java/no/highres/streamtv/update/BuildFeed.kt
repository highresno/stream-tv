package no.highres.streamtv.update

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import no.highres.streamtv.core.update.Change
import no.highres.streamtv.core.update.Channel
import no.highres.streamtv.core.update.ChannelBuild
import no.highres.streamtv.core.update.ReleaseNotes
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** build.json as written by .github/scripts/build_info.py next to each channel's APK. */
@Serializable
data class BuildInfo(
    val channel: String,
    val sha: String,
    val time: Long,
    val run: Int,
    val apk: String,
    val size: Long,
    val sha256: String,
    val changes: List<RawChange> = emptyList(),
)

@Serializable
data class RawChange(val sha: String, val time: Long, val message: String)

/** A channel's newest build: what to show and where to download it. */
data class FeedEntry(val info: BuildInfo, val build: ChannelBuild, val apkUrl: String)

/** Thrown when a channel has no published build yet. */
class NoBuildException : IOException("No build on this channel yet")

/** Reads each channel's build.json from the repo's GitHub release (no API, so no rate limit). */
class BuildFeed(private val http: OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true }

    fun releaseUrl(channel: Channel, file: String) =
        "https://github.com/$REPO/releases/download/${tag(channel)}/$file"

    fun fetch(channel: Channel): FeedEntry {
        val req = Request.Builder().url(releaseUrl(channel, "build.json") + "?t=${System.currentTimeMillis() / 1000}").build()
        http.newCall(req).execute().use { res ->
            if (res.code == 404) throw NoBuildException()
            if (!res.isSuccessful) throw IOException("HTTP ${res.code}")
            val info = json.decodeFromString<BuildInfo>(res.body!!.string())
            val changes = info.changes.mapNotNull { c -> ReleaseNotes.clean(c.message)?.let { Change(c.sha, it, c.time) } }
            return FeedEntry(info, ChannelBuild(channel, info.sha, info.time, changes), releaseUrl(channel, info.apk))
        }
    }

    companion object {
        const val REPO = "highresno/stream-tv"
        fun tag(channel: Channel) = if (channel == Channel.STABLE) "stable" else "experimental"
    }
}
