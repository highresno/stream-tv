package no.highres.streamtv.core

import no.highres.streamtv.core.http.MediaServer
import no.highres.streamtv.core.http.Route
import no.highres.streamtv.core.stream.AudioAction
import no.highres.streamtv.core.stream.AudioStream
import no.highres.streamtv.core.stream.DeliveryMode
import no.highres.streamtv.core.stream.FfmpegArgs
import no.highres.streamtv.core.stream.HlsPlaylists
import no.highres.streamtv.core.stream.MediaInfo
import no.highres.streamtv.core.stream.StreamPlan
import no.highres.streamtv.core.stream.VideoStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.nio.file.Files

class StreamTest {
    private fun info(container: String, video: String, audio: String, ch: Int = 2, tag: String = "") = MediaInfo(
        container, 100.0, VideoStream(0, video, 1920, 1080, false, tag), listOf(AudioStream(1, audio, ch, "eng", true)), emptyList(),
    )

    @Test fun choosesPlan() {
        assertEquals(DeliveryMode.DIRECT, StreamPlan.choose(info("mov,mp4,m4a,3gp,3g2,mj2", "h264", "aac"), false).mode)
        assertEquals(DeliveryMode.REMUX, StreamPlan.choose(info("mov,mp4,m4a,3gp,3g2,mj2", "h264", "aac"), true).mode)
        assertEquals(DeliveryMode.DIRECT, StreamPlan.choose(info("mov,mp4,m4a,3gp,3g2,mj2", "hevc", "aac", tag = "hvc1"), false).mode)
        assertEquals(DeliveryMode.REMUX, StreamPlan.choose(info("mov,mp4,m4a,3gp,3g2,mj2", "hevc", "aac", tag = "hev1"), false).mode)
        assertEquals(DeliveryMode.REMUX, StreamPlan.choose(info("matroska,webm", "hevc", "eac3", 6), false).mode)
        val dts = StreamPlan.choose(info("matroska,webm", "hevc", "dts", 6), false)
        assertEquals(DeliveryMode.REMUX_AUDIO, dts.mode)
        assertEquals(AudioAction.TO_AC3, dts.audioAction)
        assertEquals(AudioAction.TO_AAC, StreamPlan.choose(info("avi", "h264", "mp3"), false).audioAction)
        assertEquals(DeliveryMode.UNSUPPORTED, StreamPlan.choose(info("avi", "mpeg4", "mp3"), false).mode)
    }

    @Test fun masterPlaylistWithSubtitles() {
        val m = HlsPlaylists.master("Norsk", "no")
        assertTrue(m.contains("TYPE=SUBTITLES,GROUP-ID=\"subs\",NAME=\"Norsk\",LANGUAGE=\"no\",DEFAULT=YES"))
        assertTrue(m.contains("SUBTITLES=\"subs\"\nvideo.m3u8"))
        assertTrue(HlsPlaylists.subtitles(5400.5).contains("#EXTINF:5400.500,\nsubs.vtt"))
    }

    /** Runs the real ffmpeg (if installed) with our arguments on a DTS MKV and checks the HLS output. */
    @Test fun remuxArgsProduceSeekableHls() {
        val ffmpeg = listOf("/usr/bin/ffmpeg", "/usr/local/bin/ffmpeg").firstOrNull { File(it).canExecute() }
        assumeTrue(ffmpeg != null)
        val dir = Files.createTempDirectory("hls").toFile()
        val mkv = File(dir, "in.mkv")
        val gen = ProcessBuilder(
            ffmpeg, "-v", "error", "-y", "-f", "lavfi", "-i", "testsrc2=size=320x180:rate=25", "-f", "lavfi", "-i", "sine=f=440:sample_rate=48000",
            "-t", "40", "-c:v", "libx264", "-g", "100", "-sc_threshold", "0", "-c:a", "dca", "-strict", "-2", "-ac", "2", mkv.path,
        ).inheritIO().start()
        assumeTrue(gen.waitFor() == 0)
        val out = File(dir, "out").apply { mkdirs() }
        val plan = StreamPlan(DeliveryMode.REMUX_AUDIO, 0, 1, AudioAction.TO_AAC, false)
        val probe = ProcessBuilder(listOf(ffmpeg!!.replace("ffmpeg", "ffprobe")) + FfmpegArgs.keyframeProbe(mkv.path, 10.0)).start()
        val keyframe = FfmpegArgs.parseKeyframe(probe.inputStream.readBytes().decodeToString())!!
        assertEquals(8.0, keyframe, 0.01) // keyframe every 4 s
        val p = ProcessBuilder(listOf(ffmpeg) + FfmpegArgs.remux(mkv.path, out.path, keyframe, plan)).inheritIO().start()
        assertEquals(0, p.waitFor())
        val state = HlsPlaylists.parseVideo(File(out, FfmpegArgs.PLAYLIST).readText())
        assertTrue(state.complete)
        assertEquals(32.0, state.producedSec, 0.5)
        assertTrue(!File(out, FfmpegArgs.INIT).readBytes().decodeToString().contains("elst"))
    }

    @Test fun serverSupportsRanges() {
        val dir = Files.createTempDirectory("srv").toFile()
        val f = File(dir, "a.mp4").apply { writeBytes(ByteArray(1000) { it.toByte() }) }
        MediaServer(InetAddress.getLoopbackAddress()).use { s ->
            s.put("/s/1/a.mp4", Route.FileRoute(f, "video/mp4"))
            s.put("/s/1/live.m3u8", Route.TextRoute("application/vnd.apple.mpegurl") { "#EXTM3U\n" })
            s.put("/s/1/seg/", Route.FolderRoute(dir) { MediaServer.contentTypeFor(it) })
            val c = URL("http://127.0.0.1:${s.port}/s/1/a.mp4").openConnection() as HttpURLConnection
            c.setRequestProperty("Range", "bytes=10-19")
            assertEquals(206, c.responseCode)
            assertEquals("bytes 10-19/1000", c.getHeaderField("Content-Range"))
            assertEquals((10..19).map { it.toByte() }, c.inputStream.readBytes().toList())
            val t = URL("http://127.0.0.1:${s.port}/s/1/live.m3u8").openConnection() as HttpURLConnection
            assertEquals("#EXTM3U\n", t.inputStream.readBytes().decodeToString())
            val seg = URL("http://127.0.0.1:${s.port}/s/1/seg/a.mp4").openConnection() as HttpURLConnection
            assertEquals(1000, seg.inputStream.readBytes().size)
            val missing = URL("http://127.0.0.1:${s.port}/s/1/seg/../x").openConnection() as HttpURLConnection
            assertEquals(404, missing.responseCode)
            // Malformed requests get no answer (or 416) but must not break the server.
            java.net.Socket("127.0.0.1", s.port).use { it.getOutputStream().write("GET /%zz HTTP/1.1\r\n\r\n".toByteArray()); it.getInputStream().read() }
            val huge = URL("http://127.0.0.1:${s.port}/s/1/a.mp4").openConnection() as HttpURLConnection
            huge.setRequestProperty("Range", "bytes=99999999999999999999-")
            assertEquals(416, huge.responseCode)
            val again = URL("http://127.0.0.1:${s.port}/s/1/a.mp4").openConnection() as HttpURLConnection
            assertEquals(200, again.responseCode)
        }
    }
}
