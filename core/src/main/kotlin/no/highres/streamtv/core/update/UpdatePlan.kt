package no.highres.streamtv.core.update

/** The two update channels. Stable follows `main`, Experimental follows `experimental`. */
enum class Channel(val branch: String) {
    STABLE("main"),
    EXPERIMENTAL("experimental");

    companion object {
        fun of(name: String): Channel = entries.firstOrNull { it.name.equals(name, true) || it.branch == name } ?: EXPERIMENTAL
    }
}

/** One commit as shown in the popover. [time] is epoch seconds. */
data class Change(val sha: String, val message: String, val time: Long) {
    val short: String get() = shortHash(sha)
}

/** What CI published for a channel: the built commit and the recent commits before it, newest first. */
data class ChannelBuild(val channel: Channel, val sha: String, val time: Long, val changes: List<Change>)

/** What the popover offers for the selected channel. */
sealed interface Pending {
    data object UpToDate : Pending
    /** New changes on the installed channel, newest first. [total] can be larger than [changes] when the installed commit is not in the list. */
    data class Update(val target: ChannelBuild, val changes: List<Change>, val total: Int) : Pending
    /** A switch to the other channel's newest build. */
    data class Switch(val target: ChannelBuild, val changes: List<Change>, val older: Boolean) : Pending
}

object UpdatePlan {
    fun pending(installedChannel: Channel, installedSha: String, installedTime: Long, selected: ChannelBuild): Pending {
        if (selected.channel != installedChannel) {
            return Pending.Switch(selected, selected.changes, older = selected.time < installedTime)
        }
        if (selected.sha == installedSha) return Pending.UpToDate
        val idx = selected.changes.indexOfFirst { it.sha == installedSha }
        val newer = if (idx >= 0) selected.changes.take(idx) else selected.changes
        return Pending.Update(selected, newer.ifEmpty { listOf(Change(selected.sha, "", selected.time)) }, newer.size.coerceAtLeast(1))
    }
}

fun shortHash(sha: String): String = sha.take(7)

/** "just now", "26 min ago", "3 h ago", "2 d ago". */
fun relativeTime(nowSec: Long, thenSec: Long): String {
    val d = (nowSec - thenSec).coerceAtLeast(0)
    return when {
        d < 60 -> "just now"
        d < 3600 -> "${d / 60} min ago"
        d < 86_400 -> "${d / 3600} h ago"
        else -> "${d / 86_400} d ago"
    }
}

/** "Checked just now" / "9 s ago" style, for the popover header. */
fun checkedAgo(nowSec: Long, thenSec: Long): String {
    val d = (nowSec - thenSec).coerceAtLeast(0)
    return if (d < 5) "just now" else if (d < 60) "$d s ago" else relativeTime(nowSec, thenSec)
}

object ReleaseNotes {
    private val mergeLine = Regex("^(Merge (branch|pull request|remote-tracking branch)|Merge '|Revert \"Merge)")
    private val codePrefix = Regex("^[a-z][a-z0-9_\\-]*(\\([^)]*\\))?!?:\\s+")
    private val tag = Regex("\\s*\\[[^\\]]*\\]\\s*")

    /** First line only, without merge commits, code prefixes like `hr_update:` or tags like `[skip ci]`. Null if nothing readable is left. */
    fun clean(raw: String): String? {
        val first = raw.lineSequence().firstOrNull()?.trim().orEmpty()
        if (first.isEmpty() || mergeLine.containsMatchIn(first)) return null
        val text = tag.replace(codePrefix.replace(first, ""), " ").trim()
        return text.takeIf { it.isNotEmpty() }?.replaceFirstChar { it.uppercase() }
    }
}
