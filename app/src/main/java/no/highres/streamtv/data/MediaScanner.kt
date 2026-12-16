package no.highres.streamtv.data

import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import no.highres.streamtv.core.library.MediaName
import no.highres.streamtv.core.library.SubtitleFiles
import java.io.File

/** Finds video files via MediaStore plus a walk of the usual download folders. */
class MediaScanner(private val context: Context) {
    private val videoExtensions = setOf("mkv", "mp4", "m4v", "mov", "avi", "ts", "m2ts", "webm", "wmv")

    fun scan(): List<VideoFile> {
        val found = LinkedHashMap<String, Pair<Long, Long>>() // path -> (durationMs, size)
        queryMediaStore(found)
        val root = Environment.getExternalStorageDirectory()
        listOf(Environment.DIRECTORY_MOVIES, Environment.DIRECTORY_DOWNLOADS, "Video", "Videos", "TV", "Serier", "Filmer")
            .map { File(root, it) }.filter { it.isDirectory }
            .forEach { walk(it, 0, found) }

        val siblingCache = HashMap<String, List<Pair<String, String>>>()
        return found.mapNotNull { (path, meta) ->
            val f = File(path)
            if (!f.isFile || !include(f, meta.first)) return@mapNotNull null
            val parent = f.parent ?: return@mapNotNull null
            val siblings = siblingCache.getOrPut(parent) {
                f.parentFile?.listFiles()?.map { it.path to it.name } ?: emptyList()
            }
            VideoFile(
                path = path,
                fileName = f.name,
                durationMs = meta.first,
                sizeBytes = if (meta.second > 0) meta.second else f.length(),
                name = MediaName.parse(f.name),
                subtitleFiles = SubtitleFiles.match(f.name, siblings),
            )
        }
    }

    /** Leaves out phone camera clips and short videos unless they look like episodes. */
    private fun include(f: File, durationMs: Long): Boolean {
        val p = f.path.lowercase()
        if ("/dcim/" in p || "/whatsapp/" in p || "/telegram/" in p || "/screenrecord" in p || "/.thumbnails/" in p) return false
        val ext = f.extension.lowercase()
        if (ext in setOf("mkv", "avi", "m2ts")) return true
        if (durationMs == 0L) return f.length() > 200L * 1024 * 1024 || MediaName.parse(f.name).isEpisode
        return durationMs >= 15 * 60_000 || (MediaName.parse(f.name).isEpisode && durationMs >= 4 * 60_000)
    }

    private fun queryMediaStore(into: MutableMap<String, Pair<Long, Long>>) {
        val projection = arrayOf(MediaStore.Video.Media.DATA, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.SIZE)
        runCatching {
            context.contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, projection, null, null, null)?.use { c ->
                val iData = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATA)
                val iDur = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val iSize = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                while (c.moveToNext()) {
                    val path = c.getString(iData) ?: continue
                    into[path] = c.getLong(iDur) to c.getLong(iSize)
                }
            }
        }
    }

    private fun walk(dir: File, depth: Int, into: MutableMap<String, Pair<Long, Long>>) {
        if (depth > 5 || dir.name.startsWith(".")) return
        dir.listFiles()?.forEach { f ->
            if (f.isDirectory) walk(f, depth + 1, into)
            else if (f.extension.lowercase() in videoExtensions && f.path !in into) into[f.path] = 0L to f.length()
        }
    }
}
