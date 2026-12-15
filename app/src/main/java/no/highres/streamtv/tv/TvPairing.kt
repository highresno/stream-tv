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
    private var connection: AirPlayConnection? = null
    private var setup: AirPlayPairing.PairSetup? = null

    suspend fun begin() = withContext(Dispatchers.IO) {
        close()
        val (conn, s) = AirPlayPlayback.beginPairing(tv.host, tv.port)
        connection = conn
        setup = s
    }

    /** Throws AirPlayException (WRONG_PIN etc.) on failure. */
    suspend fun finish(pin: String): AirPlayCredentials = withContext(Dispatchers.IO) {
        val s = setup ?: error("pairing not started")
        try { s.finish(pin) } finally { close() }
    }

    fun close() {
        connection?.close()
        connection = null
        setup = null
    }
}
