package no.highres.streamtv.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

class ChecksumException : IOException("Checksum does not match")

/** Downloads a channel's APK, checks it, and hands it to Android's package installer. */
class ApkInstaller(private val context: Context, private val http: OkHttpClient) {
    private val dir = File(context.cacheDir, "updates")

    /** Downloads to the cache, reporting (bytes, total). Keeps only the newest download. */
    suspend fun download(url: String, sha: String, total: Long, onProgress: (Long, Long) -> Unit): File {
        dir.mkdirs()
        val target = File(dir, "$sha.apk")
        dir.listFiles()?.filter { it != target }?.forEach { it.delete() }
        val part = File(dir, "$sha.part")
        http.newCall(Request.Builder().url(url).build()).execute().use { res ->
            if (!res.isSuccessful) throw IOException("HTTP ${res.code}")
            val body = res.body!!
            val size = body.contentLength().takeIf { it > 0 } ?: total
            body.byteStream().use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        onProgress(done, size)
                    }
                }
            }
        }
        part.renameTo(target)
        return target
    }

    suspend fun verify(file: File, sha256: String, onProgress: (Float) -> Unit) {
        val md = MessageDigest.getInstance("SHA-256")
        val total = file.length().coerceAtLeast(1)
        var done = 0L
        file.inputStream().use { input ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                coroutineContext.ensureActive()
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
                done += n
                onProgress(done.toFloat() / total)
            }
        }
        val hex = md.digest().joinToString("") { "%02x".format(it) }
        if (!hex.equals(sha256, ignoreCase = true)) { file.delete(); throw ChecksumException() }
    }

    /**
     * Installs [file] as [packageName]. Updating this app needs no confirmation once Stream TV installed itself;
     * the first time, and when switching to the other channel's app, Android asks.
     */
    fun install(file: File, packageName: String) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(packageName)
            setSize(file.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val intent = Intent(context, InstallReceiver::class.java).putExtra(InstallReceiver.EXTRA_TARGET, packageName)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getBroadcast(context, id, intent, flags).intentSender)
        }
    }
}
