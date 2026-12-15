package no.highres.streamtv.core.airplay

import java.io.Closeable
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.nio.ByteBuffer
import kotlin.concurrent.thread

/** Minimal NTP-style timing responder that AirPlay 2 SETUP asks for. */
class TimingServer : Closeable {
    private val socket = DatagramSocket(0)
    val port: Int get() = socket.localPort

    private val worker = thread(name = "airplay-timing", isDaemon = true) {
        val buf = ByteArray(128)
        while (!socket.isClosed) {
            val packet = DatagramPacket(buf, buf.size)
            runCatching { socket.receive(packet) }.onFailure { return@thread }
            if (packet.length < 32) continue
            val req = ByteBuffer.wrap(buf, 0, packet.length)
            val proto = req.get(0)
            val sendSec = req.getInt(24)
            val sendFrac = req.getInt(28)
            val (sec, frac) = ntpNow()
            val resp = ByteBuffer.allocate(32)
            resp.put(proto).put((0x53 or 0x80).toByte()).putShort(7).putInt(0)
            resp.putInt(sendSec).putInt(sendFrac)
            resp.putInt(sec).putInt(frac).putInt(sec).putInt(frac)
            runCatching { socket.send(DatagramPacket(resp.array(), 32, packet.socketAddress)) }
        }
    }

    private fun ntpNow(): Pair<Int, Int> {
        val ms = System.currentTimeMillis()
        val sec = ms / 1000 + 2208988800L
        val frac = ((ms % 1000) * 4294967296L / 1000)
        return sec.toInt() to frac.toInt()
    }

    override fun close() {
        socket.close()
        worker.interrupt()
    }
}
