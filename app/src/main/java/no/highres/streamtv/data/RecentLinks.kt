package no.highres.streamtv.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import no.highres.streamtv.core.link.Links
import no.highres.streamtv.core.link.VideoLink
import java.io.File

@Serializable
data class RecentLink(val url: String, val title: String)

/** The last [MAX] video links played. Their positions live in [WatchProgress], keyed by the address. */
class RecentLinks(context: Context) {
    private val file = File(context.filesDir, "recent-links.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val _all = MutableStateFlow(runCatching { json.decodeFromString<List<RecentLink>>(file.readText()) }.getOrDefault(emptyList()))
    val all: StateFlow<List<RecentLink>> = _all

    @Synchronized
    fun add(link: VideoLink) {
        val next = (listOf(RecentLink(link.url, link.title)) + _all.value.filter { it.url != link.url }).take(MAX)
        _all.value = next
        runCatching { file.writeText(json.encodeToString(next)) }
    }

    fun linkOf(recent: RecentLink): VideoLink? = Links.parse(recent.url)?.copy(title = recent.title)

    companion object { const val MAX = 5 }
}
