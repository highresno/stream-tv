package no.highres.streamtv.update

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import no.highres.streamtv.BuildConfig
import java.io.File
import java.io.FileNotFoundException

/**
 * Shares this channel's settings and watch progress with the other channel's app (same signing key only),
 * so Experimental starts with Stable's TVs, pairing and progress. Experimental never writes to Stable.
 */
class ChannelDataProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException()
        val ctx = context ?: throw FileNotFoundException()
        val file = SHARED.firstOrNull { it.name == uri.lastPathSegment }?.file(ctx) ?: throw FileNotFoundException()
        if (!file.exists()) throw FileNotFoundException()
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0

    private class Shared(val name: String, val file: (Context) -> File)

    companion object {
        private val SHARED = listOf(
            Shared("settings") { File(it.dataDir, "shared_prefs/settings.xml") },
            Shared("progress") { File(it.filesDir, "progress.json") },
        )

        /** First run of Experimental: copy Stable's data, once. Must run before settings are read. */
        fun importStableData(context: Context, store: UpdateStore) {
            if (store.importedStableData || context.packageName == BuildConfig.STABLE_PACKAGE) return
            store.importedStableData = true
            SHARED.forEach { s ->
                runCatching {
                    val uri = Uri.parse("content://${BuildConfig.STABLE_PACKAGE}.channeldata/${s.name}")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val target = s.file(context)
                        target.parentFile?.mkdirs()
                        target.outputStream().use { input.copyTo(it) }
                    }
                }
            }
        }
    }
}
