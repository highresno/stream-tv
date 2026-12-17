package no.highres.streamtv.core.airplay

import java.io.Closeable
import java.util.UUID
import kotlin.concurrent.thread
import kotlin.random.Random

/** What the receiver reports about the current video. */
data class PlaybackInfo(
    val position: Double,
    val duration: Double,
    val rate: Double,
    val readyToPlay: Boolean,
    val error: String? = null,
    /** True once the TV reports anything about a loaded item. A live (EVENT) playlist can report no duration. */
    val hasMedia: Boolean = duration > 0.0 || readyToPlay,
    /** The TV's answer in short form, for playback reports. */
    val raw: String = "",
) {
    val isPlaying: Boolean get() = rate > 0.0
}

/**
 * One video playback on an Apple TV using the AirPlay 2 control flow from pyatv:
 * pair-verify, encrypted RTSP SETUP, event channel, feedback, RECORD, then POST /play with the URL.
 */
class AirPlayPlayback private constructor(
    private val host: String,
    private val control: AirPlayConnection,
    private val verified: VerifiedSession,
) : Closeable {
    private val cseq = java.util.concurrent.atomic.AtomicInteger(0)
    private val sessionId = Random.nextLong(0, 1L shl 32)
    private val dacpId = Random.nextLong().toULong().toString(16).uppercase()
    private val activeRemote = Random.nextLong(0, 1L shl 32).toString()
    private val timing = TimingServer()
    private var events: AirPlayConnection? = null
    @Volatile private var closed = false

    private fun startBackgroundWork(ev: AirPlayConnection) {
        thread(name = "airplay-feedback", isDaemon = true) {
            while (!closed) {
                runCatching { Thread.sleep(2000) }
                if (!closed) runCatching { rtsp("POST", "/feedback") }
            }
        }
        thread(name = "airplay-events", isDaemon = true) {
            while (!closed) {
                val req = runCatching { ev.readMessage() }.getOrNull() ?: break
                val headers = linkedMapOf("Content-Length" to "0", "Audio-Latency" to "0")
                req.header("Server")?.let { headers["Server"] = it }
                req.header("CSeq")?.let { headers["CSeq"] = it }
                val proto = req.firstLine.substringAfterLast(' ')
                runCatching { ev.send(HttpMessage("$proto 200 OK", headers, ByteArray(0)).encode()) }
            }
        }
    }

    private fun setup() {
        val setup = rtsp("SETUP", body = mapOf(
            "deviceID" to FAKE_MAC,
            "sessionUUID" to UUID.randomUUID().toString().uppercase(),
            "timingPort" to timing.port,
            "timingProtocol" to "NTP",
            "isMultiSelectAirPlay" to true,
            "groupContainsGroupLeader" to false,
            "macAddress" to FAKE_MAC,
            "model" to "iPhone14,3",
            "name" to "Stream TV",
            "osBuildVersion" to "20F66",
            "osName" to "iPhone OS",
            "osVersion" to "16.5",
            "senderSupportsRelay" to false,
            "sourceVersion" to "690.7.1",
            "statsCollectionEnabled" to false,
        ))
        if (setup.statusCode !in 200..299) throw AirPlayException(AirPlayException.Reason.PROTOCOL, "SETUP failed with ${setup.statusCode}")
        @Suppress("UNCHECKED_CAST")
        val resp = runCatching { Bplist.decode(setup.body) as? Map<String, Any?> }.getOrNull() ?: emptyMap()
        val eventPort = (resp["eventPort"] as? Number)?.toInt()
            ?: throw AirPlayException(AirPlayException.Reason.PROTOCOL, "no event port")
        var ev: AirPlayConnection? = null
        var attempts = 0
        while (ev == null) {
            ev = runCatching { AirPlayConnection(host, eventPort) }.getOrNull()
            if (ev == null) {
                if (++attempts >= 5) throw AirPlayException(AirPlayException.Reason.PROTOCOL, "event channel refused")
                Thread.sleep(1000)
            }
        }
        val (evOut, evIn) = verified.keys("Events-Salt", "Events-Read-Encryption-Key", "Events-Write-Encryption-Key")
        ev.enableEncryption(evOut, evIn)
        ev.setReadTimeout(0)
        events = ev
        startBackgroundWork(ev)
    }

    private val sessionUri get() = "rtsp://${control.localAddress}/$sessionId"

    private fun rtsp(method: String, uri: String = sessionUri, body: Any? = null): HttpMessage {
        val headers = linkedMapOf(
            "CSeq" to cseq.getAndIncrement().toString(),
            "DACP-ID" to dacpId,
            "Active-Remote" to activeRemote,
            "Client-Instance" to dacpId,
            "User-Agent" to USER_AGENT,
        )
        val bytes = when (body) {
            null -> ByteArray(0)
            is ByteArray -> body
            else -> { headers["Content-Type"] = BPLIST; Bplist.encode(body) }
        }
        return control.exchange(HttpMessage.request(method, uri, "RTSP/1.0", headers, bytes))
    }

    private fun http(method: String, path: String, body: ByteArray = ByteArray(0)): HttpMessage {
        val headers = linkedMapOf(
            "User-Agent" to USER_AGENT,
            "Content-Type" to BPLIST,
            "X-Apple-ProtocolVersion" to "1",
            "X-Apple-Stream-ID" to "1",
        )
        return control.exchange(HttpMessage.request(method, path, "HTTP/1.1", headers, body))
    }

    private fun startUrl(url: String, startSeconds: Double) {
        rtsp("RECORD")
        val body = mapOf(
            "Content-Location" to url,
            "Start-Position-Seconds" to startSeconds,
            "uuid" to UUID.randomUUID().toString().uppercase(),
            "streamType" to 1,
            "mediaType" to "file",
            "volume" to 1.0,
            "rate" to 1.0,
            "SenderMACAddress" to FAKE_MAC,
            "model" to "iPhone14,3",
            "clientBundleID" to "no.highres.streamtv",
            "clientProcName" to "streamtv",
            "osBuildVersion" to "20G1116",
            "playbackRestrictions" to 0,
            "referenceRestrictions" to 3,
        )
        var resp = http("POST", "/play", Bplist.encode(body))
        var retries = 0
        while (resp.statusCode == 500 && retries++ < 3) {
            Thread.sleep(1000)
            resp = http("POST", "/play", Bplist.encode(body))
        }
        if (resp.statusCode !in 200..299) throw AirPlayException(AirPlayException.Reason.PLAYBACK, "play failed: ${resp.firstLine}")
        runCatching { rtsp("PUT", "/setProperty?isInterestedInDateRange", mapOf("value" to true)) }
        runCatching { rtsp("PUT", "/setProperty?actionAtItemEnd", mapOf("value" to 0)) }
        rtsp("POST", "/rate?value=1.000000")
    }

    fun setRate(playing: Boolean) {
        rtsp("POST", if (playing) "/rate?value=1.000000" else "/rate?value=0.000000")
    }

    fun seek(seconds: Double) {
        rtsp("POST", "/scrub?position=%.6f".format(java.util.Locale.US, seconds))
    }

    fun playbackInfo(): PlaybackInfo {
        val resp = http("GET", "/playback-info")
        @Suppress("UNCHECKED_CAST")
        val m = (if (resp.body.isNotEmpty()) runCatching { Bplist.decode(resp.body) }.getOrNull() else null) as? Map<String, Any?> ?: emptyMap()
        val err = (m["error"] as? Map<*, *>)?.let { "${it["domain"]} ${it["code"]}" }
        return PlaybackInfo(
            position = (m["position"] as? Number)?.toDouble() ?: 0.0,
            duration = (m["duration"] as? Number)?.toDouble() ?: 0.0,
            rate = (m["rate"] as? Number)?.toDouble() ?: 0.0,
            readyToPlay = m["readyToPlay"] == true || (m["readyToPlay"] as? Number)?.toInt() == 1,
            error = err,
            hasMedia = "duration" in m, // as pyatv: the key is there once an item is loaded
            raw = "${resp.statusCode} " + m.entries.sortedBy { it.key }.joinToString(" ") { (k, v) -> "$k=${short(v)}" },
        )
    }

    private fun short(v: Any?): String = when (v) {
        is Map<*, *> -> v.entries.joinToString(",", "{", "}") { "${it.key}=${short(it.value)}" }
        is List<*> -> "[${v.size}]"
        is Double -> String.format(java.util.Locale.US, "%.1f", v)
        else -> v.toString().take(60)
    }

    fun stop() {
        runCatching { http("POST", "/stop") }
        close()
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { rtsp("TEARDOWN") }
        control.close()
        events?.close()
        timing.close()
    }

    companion object {
        private const val USER_AGENT = "AirPlay/550.10"
        private const val BPLIST = "application/x-apple-binary-plist"
        private const val FAKE_MAC = "AA:BB:CC:DD:EE:FF"

        /**
         * Connects, verifies and starts playing. [url] gets the phone's address on the network that
         * reaches the TV and returns the media URL. Blocking; call from a background thread.
         */
        fun start(host: String, port: Int, creds: AirPlayCredentials, startSeconds: Double, url: (localIp: String) -> String): AirPlayPlayback {
            val control = AirPlayConnection(host, port)
            var playback: AirPlayPlayback? = null
            try {
                val verified = AirPlayPairing.verify(control, creds)
                val (out, inp) = verified.keys("Control-Salt", "Control-Write-Encryption-Key", "Control-Read-Encryption-Key")
                control.enableEncryption(out, inp)
                playback = AirPlayPlayback(host, control, verified)
                playback.setup()
                playback.startUrl(url(control.localAddress), startSeconds)
                return playback
            } catch (e: Exception) {
                playback?.close() ?: control.close()
                throw e
            }
        }

        /** Opens a connection and asks the TV to show a PIN. Finish with [AirPlayPairing.PairSetup.finish]. */
        fun beginPairing(host: String, port: Int): Pair<AirPlayConnection, AirPlayPairing.PairSetup> {
            val conn = try {
                AirPlayConnection(host, port)
            } catch (e: java.io.IOException) {
                throw AirPlayException(AirPlayException.Reason.UNREACHABLE, "connect to $host:$port: ${e.message}").apply { initCause(e) }
            }
            return try { conn to AirPlayPairing.startPairSetup(conn) } catch (e: Exception) { conn.close(); throw e }
        }
    }
}
