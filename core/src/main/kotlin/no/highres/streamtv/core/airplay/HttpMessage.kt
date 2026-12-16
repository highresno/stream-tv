package no.highres.streamtv.core.airplay

import java.io.ByteArrayOutputStream

/** An HTTP or RTSP message (request or response) as AirPlay uses them. */
data class HttpMessage(
    val firstLine: String,
    val headers: Map<String, String>,
    val body: ByteArray,
) {
    val statusCode: Int get() = firstLine.split(' ').getOrNull(1)?.toIntOrNull() ?: -1
    val isRequest: Boolean get() = !firstLine.startsWith("HTTP/") && !firstLine.startsWith("RTSP/")
    fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, true) }?.value

    fun encode(): ByteArray {
        val sb = StringBuilder(firstLine).append("\r\n")
        headers.forEach { (k, v) -> if (!k.equals("Content-Length", true)) sb.append(k).append(": ").append(v).append("\r\n") }
        if (body.isNotEmpty() || !isRequest) sb.append("Content-Length: ").append(body.size).append("\r\n")
        sb.append("\r\n")
        val out = ByteArrayOutputStream()
        out.write(sb.toString().toByteArray(Charsets.UTF_8))
        out.write(body)
        return out.toByteArray()
    }

    override fun toString() = "$firstLine ${headers.keys} (${body.size} bytes)"

    companion object {
        fun request(method: String, uri: String, protocol: String, headers: Map<String, String>, body: ByteArray = ByteArray(0)) =
            HttpMessage("$method $uri $protocol", headers, body)

        /** Parses one message from the start of [buf]; returns it and the number of bytes used, or null if incomplete. */
        fun parse(buf: ByteArray, length: Int = buf.size): Pair<HttpMessage, Int>? {
            val end = indexOf(buf, length, "\r\n\r\n".toByteArray())
            if (end < 0) return null
            val head = String(buf, 0, end, Charsets.UTF_8).split("\r\n")
            val headers = LinkedHashMap<String, String>()
            head.drop(1).forEach { line ->
                val i = line.indexOf(':')
                if (i > 0) headers[line.substring(0, i).trim()] = line.substring(i + 1).trim()
            }
            val len = headers.entries.firstOrNull { it.key.equals("Content-Length", true) }?.value?.toIntOrNull() ?: 0
            val bodyStart = end + 4
            if (length < bodyStart + len) return null
            return HttpMessage(head[0], headers, buf.copyOfRange(bodyStart, bodyStart + len)) to bodyStart + len
        }

        private fun indexOf(buf: ByteArray, length: Int, pattern: ByteArray): Int {
            outer@ for (i in 0..length - pattern.size) {
                for (j in pattern.indices) if (buf[i + j] != pattern[j]) continue@outer
                return i
            }
            return -1
        }
    }
}
