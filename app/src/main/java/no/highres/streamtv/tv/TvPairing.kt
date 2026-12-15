package no.highres.streamtv.tv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import no.highres.streamtv.core.airplay.AirPlayConnection
import no.highres.streamtv.core.airplay.AirPlayCredentials
import no.highres.streamtv.core.airplay.AirPlayPairing
import no.highres.streamtv.core.airplay.AirPlayPlayback
import no.highres.streamtv.core.airplay.AirPlayReceiver

/** One-time PIN pairing with an Apple TV. [begin] makes the TV show a code; [finish] sends it. */
class TvPairing(val tv: AirPlayReceiver) {
    @Volatile private var connection: AirPlayConnection? = null
    @Volatile private var setup: AirPlayPairing.PairSetup? = null
    @Volatile private var closed = false

    suspend fun begin() = withContext(Dispatchers.IO) {
        close()
        closed = false
        val (conn, s) = AirPlayPlayback.beginPairing(tv.host, tv.port)
        connection = conn
        setup = s
        // The sheet may have been closed while the TV was still answering.
        if (closed) close()
    }

    /** Throws AirPlayException (WRONG_PIN etc.) on failure. */
    suspend fun finish(pin: String): AirPlayCredentials = withContext(Dispatchers.IO) {
        val s = setup ?: error("pairing not started")
        try { s.finish(pin) } finally { close() }
    }

    fun close() {
        closed = true
        connection?.close()
        connection = null
        setup = null
    }
}
