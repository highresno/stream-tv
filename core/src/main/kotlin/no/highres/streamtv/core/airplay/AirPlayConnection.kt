package no.highres.streamtv.core.airplay

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

/** One TCP connection to an AirPlay receiver, optionally HAP-encrypted after pair-verify. */
class AirPlayConnection(val host: String, val port: Int, connectTimeoutMs: Int = 5000) : Closeable {
    // Build the address outside apply {}: inside it, `port` would mean Socket.getPort(), which is 0.
    private val socket = Socket().apply {
        tcpNoDelay = true
        keepAlive = true
        connect(InetSocketAddress(this@AirPlayConnection.host, this@AirPlayConnection.port), connectTimeoutMs)
        soTimeout = 15000
    }
    val localAddress: String get() = socket.localAddress.hostAddress
    private val input = socket.getInputStream()
    private val output = socket.getOutputStream()
    private var session: HapSession? = null
    private val buffer = ByteArrayOutputStream()
    private val lock = Any()

    val isOpen: Boolean get() = !socket.isClosed

    fun enableEncryption(outputKey: ByteArray, inputKey: ByteArray) {
        session = HapSession(outputKey, inputKey)
    }

    /**
     * Sends a request and waits for its response. Thread-safe; requests are serialized.
     * Any failure (timeouts included) closes the connection, since a late reply would
     * otherwise be read as the answer to the next request.
     */
    fun exchange(request: HttpMessage): HttpMessage = synchronized(lock) {
        try {
            send(request.encode())
            readMessage()
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    fun send(raw: ByteArray) {
        val s = session
        output.write(if (s != null) s.encrypt(raw) else raw)
        output.flush()
    }

    /** Reads one whole message (used directly by the event channel, which receives requests). */
    fun readMessage(): HttpMessage {
        val chunk = ByteArray(8192)
        while (true) {
            val bytes = buffer.toByteArray()
            HttpMessage.parse(bytes)?.let { (msg, used) ->
                buffer.reset()
                buffer.write(bytes, used, bytes.size - used)
                return msg
            }
            val n = input.read(chunk)
            if (n < 0) throw IOException("connection closed by receiver")
            val data = chunk.copyOf(n)
            val s = session
            buffer.write(if (s != null) s.decrypt(data) else data)
        }
    }

    fun setReadTimeout(ms: Int) { socket.soTimeout = ms }

    override fun close() {
        runCatching { socket.close() }
    }
}
