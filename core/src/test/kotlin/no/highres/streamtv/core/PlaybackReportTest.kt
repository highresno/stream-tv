package no.highres.streamtv.core

import no.highres.streamtv.core.airplay.AirPlayReceiver
import no.highres.streamtv.core.airplay.PlaybackReport
import no.highres.streamtv.core.airplay.TvCapabilities
import no.highres.streamtv.core.airplay.TvVideoProblem
import no.highres.streamtv.core.http.MediaServer
import no.highres.streamtv.core.http.Route
import no.highres.streamtv.core.stream.VideoStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList

class PlaybackReportTest {
    private fun tv(model: String) = AirPlayReceiver.fromTxt("stua", "10.0.0.2", 7000, mapOf("model" to model))
    private fun video(codec: String, w: Int, h: Int, tenBit: Boolean = false) = VideoStream(0, codec, w, h, tenBit)

    @Test fun appleTvHdCannotShowHevcOr4k() {
        val hd = tv("AppleTV5,3")
        assertEquals(TvVideoProblem.HEVC, TvCapabilities.problem(hd, video("hevc", 1920, 1080)))
        assertEquals(TvVideoProblem.RESOLUTION, TvCapabilities.problem(hd, video("h264", 3840, 1600)))
        assertNull(TvCapabilities.problem(hd, video("h264", 1920, 800)))
        assertEquals(TvVideoProblem.TEN_BIT_H264, TvCapabilities.problem(tv("AppleTV11,1"), video("h264", 1920, 1080, tenBit = true)))
        assertNull(TvCapabilities.problem(tv("AppleTV11,1"), video("hevc", 3840, 2160, tenBit = true)))
        assertNull(TvCapabilities.problem(tv(""), video("hevc", 3840, 2160)))
    }

    @Test fun reportKeepsStartAndEnd() {
        var now = 0L
        val r = PlaybackReport("Stream TV test") { now }
        repeat(200) { now += 100; r.note("line $it") }
        val text = r.describe("TV never loaded the video")
        assertTrue(text, text.startsWith("Stream TV test\nOutcome: TV never loaded the video"))
        assertTrue(text, text.contains("line 0") && text.contains("line 199"))
        assertTrue(text, text.contains("lines left out"))
    }

    @Test fun mediaServerReportsEachRequest() {
        val f = File.createTempFile("video", ".mp4").apply { writeBytes(ByteArray(100)); deleteOnExit() }
        val seen = CopyOnWriteArrayList<String>()
        MediaServer(InetAddress.getLoopbackAddress()).use { s ->
            s.onRequest = { seen += it }
            s.put("/s/1/a.mp4", Route.FileRoute(f, "video/mp4"))
            val c = URL("http://127.0.0.1:${s.port}/s/1/a.mp4").openConnection() as HttpURLConnection
            c.setRequestProperty("Range", "bytes=10-19")
            c.inputStream.readBytes()
            val missing = URL("http://127.0.0.1:${s.port}/nope").openConnection() as HttpURLConnection
            assertEquals(404, missing.responseCode)
            Thread.sleep(200)
        }
        assertTrue(seen.toString(), seen.contains("GET /s/1/a.mp4 bytes=10-19 -> 206, 10 bytes"))
        assertTrue(seen.toString(), seen.contains("GET /nope -> 404, 0 bytes"))
    }
}
