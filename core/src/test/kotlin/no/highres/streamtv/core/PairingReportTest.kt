package no.highres.streamtv.core

import no.highres.streamtv.core.airplay.AirPlayException
import no.highres.streamtv.core.airplay.AirPlayReceiver
import no.highres.streamtv.core.airplay.PairingProblem
import no.highres.streamtv.core.airplay.PairingReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class PairingReportTest {
    private fun tv(vararg txt: Pair<String, String>) =
        AirPlayReceiver.fromTxt("stua", "192.168.1.20", 7000, mapOf("model" to "AppleTV11,1", "features" to "0x4A7FDFD5,0xBC177FDE", "pk" to "secret") + txt)

    @Test fun readsAllowAccessFromTxt() {
        assertEquals(AirPlayReceiver.Access.OPEN, tv().access)
        assertEquals(AirPlayReceiver.Access.HOME_ONLY, tv("acl" to "1").access)
        assertEquals(AirPlayReceiver.Access.CURRENT_USER, tv("act" to "2").access)
        assertEquals(AirPlayReceiver.Access.PASSWORD, tv("pw" to "TRUE").access)
        assertEquals(AirPlayReceiver.Access.PASSWORD, tv("flags" to "0x80").access)
        assertEquals(AirPlayReceiver.Access.OPEN, tv("sf" to "0x204").access)
    }

    @Test fun picksTheProblemToShow() {
        val refused = AirPlayException(AirPlayException.Reason.ACCESS_DENIED, "/pair-pin-start failed: HTTP/1.1 403 Forbidden")
        val protocol = AirPlayException(AirPlayException.Reason.PROTOCOL, "no salt")
        assertEquals(PairingProblem.ACCESS, PairingReport.problemOf(tv(), refused))
        assertEquals(PairingProblem.ACCESS, PairingReport.problemOf(tv("acl" to "1"), IOException("reset")))
        assertEquals(PairingProblem.PASSWORD, PairingReport.problemOf(tv("pw" to "true"), refused))
        assertEquals(PairingProblem.UNREACHABLE, PairingReport.problemOf(tv("acl" to "1"), AirPlayException(AirPlayException.Reason.UNREACHABLE, "timeout")))
        assertEquals(PairingProblem.OTHER, PairingReport.problemOf(tv(), protocol))
    }

    @Test fun reportHasCauseAndTxtButNoKeys() {
        val e = AirPlayException(AirPlayException.Reason.PROTOCOL, "boom").apply { initCause(IOException("reset by peer")) }
        val text = PairingReport.describe(tv("acl" to "1"), e, "0.1.42")
        assertTrue(text, text.contains("stua at 192.168.1.20:7000"))
        assertTrue(text, text.contains("Cause: IOException: reset by peer"))
        assertTrue(text, text.contains("acl=1"))
        assertFalse(text, text.contains("secret"))
    }
}
