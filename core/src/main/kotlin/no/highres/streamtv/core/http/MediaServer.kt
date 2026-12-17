package no.highres.streamtv.core.http

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** What the server answers for one path. */
sealed interface Route {
    /** A file on disk, served with HTTP range support. */
    class FileRoute(val file: File, val contentType: String) : Route

    /** Text produced on each request (playlists that grow while ffmpeg runs); null means 404. */
    class TextRoute(val contentType: String, val text: () -> String?) : Route

    /** Files resolved by name inside a folder, e.g. HLS segments. */
    class FolderRoute(val dir: File, val contentType: (String) -> String) : Route
}

/** Tiny HTTP/1.1 server the TV pulls video, playlists and subtitles from. */
class MediaServer(bindAddress: InetAddress? = null) : Closeable {
    private val server = ServerSocket(0, 50, bindAddress)
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "media-http").apply { isDaemon = true } }
    private val routes = ConcurrentHashMap<String, Route>()
    @Volatile private var running = true

    val port: Int get() = server.localPort

    /** Called after each response: "GET /path 206 bytes=0-99" style lines, for playback reports. */
    @Volatile var onRequest: ((String) -> Unit)? = null

    init {
        pool.execute {
            while (running) {
                val s = runCatching { server.accept() }.getOrNull() ?: break
                pool.execute { handle(s) }
            }
        }
    }

    /** Registers [route] under [prefix]. Exact paths match first, then folder prefixes ending in '/'. */
    fun put(prefix: String, route: Route) { routes[prefix] = route }
    fun removeAll(prefix: String) { routes.keys.removeIf { it.startsWith(prefix) } }

    private fun resolve(path: String): Pair<Route, String>? {
        routes[path]?.let { return it to "" }
        val folder = routes.entries.firstOrNull { it.key.endsWith('/') && path.startsWith(it.key) } ?: return null
        val rest = path.removePrefix(folder.key)
        if (rest.isEmpty() || rest.contains("..") || rest.contains('/')) return null
        return folder.value to rest
    }

    private fun handle(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 30_000
            s.tcpNoDelay = true
            val input = BufferedInputStream(s.getInputStream())
            val out = s.getOutputStream()
            try {
                while (running) {
                    val req = readHead(input) ?: return
                    val keepAlive = !req.headers["connection"].equals("close", true)
                    respond(req, out, keepAlive)
                    if (!keepAlive) return
                }
            } catch (_: Exception) {
                // A broken or malformed request only ends this connection, never the app.
            }
        }
    }

    private class Request(val method: String, val path: String, val headers: Map<String, String>)

    private fun readHead(input: InputStream): Request? {
        val lines = ArrayList<String>()
        val sb = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0) return null
            if (c == '\n'.code) {
                val line = sb.toString().trimEnd('\r')
                sb.setLength(0)
                if (line.isEmpty()) { if (lines.isNotEmpty()) break else continue }
                lines += line
                if (lines.size > 100) return null
            } else {
                sb.append(c.toChar())
                if (sb.length > 8192) return null
            }
        }
        val parts = lines[0].split(' ')
        if (parts.size < 2) return null
        val headers = lines.drop(1).mapNotNull { l ->
            val i = l.indexOf(':'); if (i <= 0) null else l.substring(0, i).trim().lowercase() to l.substring(i + 1).trim()
        }.toMap()
        val path = URLDecoder.decode(parts[1].substringBefore('?'), "UTF-8")
        return Request(parts[0].uppercase(), path, headers)
    }

    private fun respond(req: Request, out: OutputStream, keepAlive: Boolean) {
        val (status, bytes) = answer(req, out, keepAlive)
        onRequest?.let { log ->
            val range = req.headers["range"]?.let { " $it" } ?: ""
            runCatching { log("${req.method} ${req.path}$range -> $status, $bytes bytes") }
        }
    }

    /** Writes the response; returns its status and body length. */
    private fun answer(req: Request, out: OutputStream, keepAlive: Boolean): Pair<Int, Long> {
        val head = req.method == "HEAD"
        if (req.method != "GET" && !head) { writeStatus(out, 405, "Method Not Allowed", keepAlive); return 405 to 0L }
        val (route, rest) = resolve(req.path) ?: run { writeStatus(out, 404, "Not Found", keepAlive); return 404 to 0L }
        return when (route) {
            is Route.TextRoute -> {
                val text = route.text() ?: run { writeStatus(out, 404, "Not Found", keepAlive); return 404 to 0L }
                val bytes = text.toByteArray(Charsets.UTF_8)
                writeHeaders(out, 200, "OK", route.contentType, bytes.size.toLong(), keepAlive, cache = false)
                if (!head) out.write(bytes)
                out.flush()
                200 to bytes.size.toLong()
            }
            is Route.FileRoute -> sendFile(route.file, route.contentType, req, out, keepAlive, head)
            is Route.FolderRoute -> {
                val f = File(route.dir, rest)
                if (!f.isFile) { writeStatus(out, 404, "Not Found", keepAlive); return 404 to 0L }
                sendFile(f, route.contentType(rest), req, out, keepAlive, head)
            }
        }
    }

    private fun sendFile(file: File, type: String, req: Request, out: OutputStream, keepAlive: Boolean, head: Boolean): Pair<Int, Long> {
        val length = file.length()
        var start = 0L
        var end = length - 1
        var partial = false
        req.headers["range"]?.let { r ->
            val m = Regex("""bytes=(\d*)-(\d*)""").find(r)
            if (m != null) {
                val a = m.groupValues[1]; val b = m.groupValues[2]
                if (a.isEmpty() && b.isNotEmpty()) { start = maxOf(0, length - (b.toLongOrNull() ?: Long.MAX_VALUE)) }
                else {
                    start = a.toLongOrNull() ?: Long.MAX_VALUE
                    if (b.isNotEmpty()) end = minOf(end, b.toLongOrNull() ?: end)
                }
                partial = true
            }
        }
        if (start > end || start >= length) {
            val sb = "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$length\r\nContent-Length: 0\r\n\r\n"
            out.write(sb.toByteArray()); out.flush(); return 416 to 0L
        }
        val count = end - start + 1
        val extra = if (partial) "Content-Range: bytes $start-$end/$length\r\n" else ""
        writeHeaders(out, if (partial) 206 else 200, if (partial) "Partial Content" else "OK", type, count, keepAlive, cache = true, extra = extra)
        if (head) { out.flush(); return (if (partial) 206 else 200) to 0L }
        RandomAccessFile(file, "r").use { f ->
            f.seek(start)
            val buf = ByteArray(256 * 1024)
            var left = count
            while (left > 0) {
                val n = f.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                if (n < 0) break
                out.write(buf, 0, n)
                left -= n
            }
        }
        out.flush()
        return (if (partial) 206 else 200) to count
    }

    private fun writeHeaders(out: OutputStream, code: Int, msg: String, type: String, length: Long, keepAlive: Boolean, cache: Boolean, extra: String = "") {
        val sb = StringBuilder("HTTP/1.1 $code $msg\r\n")
        sb.append("Content-Type: $type\r\n")
        sb.append("Content-Length: $length\r\n")
        sb.append("Accept-Ranges: bytes\r\n")
        sb.append("Access-Control-Allow-Origin: *\r\n")
        sb.append(if (cache) "Cache-Control: max-age=3600\r\n" else "Cache-Control: no-cache\r\n")
        sb.append("Connection: ${if (keepAlive) "keep-alive" else "close"}\r\n")
        sb.append(extra)
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.US_ASCII))
    }

    private fun writeStatus(out: OutputStream, code: Int, msg: String, keepAlive: Boolean) {
        writeHeaders(out, code, msg, "text/plain", 0, keepAlive, cache = false)
        out.flush()
    }

    override fun close() {
        running = false
        runCatching { server.close() }
        pool.shutdownNow()
    }

    companion object {
        fun contentTypeFor(name: String): String = when (name.substringAfterLast('.').lowercase()) {
            "m3u8" -> "application/vnd.apple.mpegurl"
            "m4s" -> "video/iso.segment"
            "mp4", "m4v" -> "video/mp4"
            "mov" -> "video/quicktime"
            "vtt" -> "text/vtt; charset=utf-8"
            "jpg", "jpeg" -> "image/jpeg"
            else -> "application/octet-stream"
        }
    }
}
