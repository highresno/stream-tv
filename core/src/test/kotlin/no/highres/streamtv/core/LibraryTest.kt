package no.highres.streamtv.core

import no.highres.streamtv.core.library.MediaName
import no.highres.streamtv.core.library.SubtitleFiles
import no.highres.streamtv.core.subtitle.Subtitles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryTest {
    @Test fun parsesMovieNames() {
        assertEquals(MediaName("Nordlys", 2023), MediaName.parse("Nordlys.2023.1080p.BluRay.x264-GRP.mkv"))
        assertEquals(MediaName("Siste tog", 2019), MediaName.parse("Siste tog (2019).mp4"))
        assertEquals(MediaName("Blade Runner 2049", 2017), MediaName.parse("Blade.Runner.2049.2017.2160p.UHD.mkv"))
        assertEquals(MediaName("1917", 2019), MediaName.parse("1917.2019.1080p.mkv"))
        assertEquals(MediaName("Havnebyen", null), MediaName.parse("Havnebyen.1080p.WEB-DL.mkv"))
        assertEquals(MediaName("Under isen", null), MediaName.parse("Under isen.mkv"))
    }

    @Test fun parsesEpisodeNames() {
        assertEquals(MediaName("Fjellstua", null, 1, 4), MediaName.parse("Fjellstua.S01E04.1080p.WEB.h264.mkv"))
        assertEquals(MediaName("The Office", 2005, 2, 10), MediaName.parse("The.Office.2005.S02E10.720p.mkv"))
        assertEquals(MediaName("Lilyhammer", null, 3, 2), MediaName.parse("Lilyhammer - 3x02 - Tittel.mp4"))
        assertEquals(MediaName("Show", null, 1, 12), MediaName.parse("Show s1e12.mkv"))
    }

    @Test fun matchesSubtitlesNextToVideo() {
        val siblings = listOf(
            "/m/Nordlys.2023.en.srt" to "Nordlys.2023.en.srt",
            "/m/Nordlys.2023.no.srt" to "Nordlys.2023.no.srt",
            "/m/Nordlys.2023.srt" to "Nordlys.2023.srt",
            "/m/Annen.srt" to "Annen.srt",
            "/m/Nordlys.2023.mkv" to "Nordlys.2023.mkv",
        )
        val subs = SubtitleFiles.match("Nordlys.2023.mkv", siblings)
        assertEquals(listOf("no", null, "en"), subs.map { it.language })
        assertEquals("Nordlys.2023.no.srt", subs.first().fileName)
    }

    @Test fun srtToWebVtt() {
        val srt = "1\r\n00:00:05,000 --> 00:00:07,250\r\n<i>Hei</i> på deg\r\n\r\n2\r\n00:01:00,5 --> 00:01:02,000\r\n{\\an8}Øverst & nede\r\n"
        val cues = Subtitles.parse(srt)
        assertEquals(2, cues.size)
        assertEquals(60_500, cues[1].startMs)
        val vtt = Subtitles.toWebVtt(cues)
        assertTrue(vtt.startsWith("WEBVTT\nX-TIMESTAMP-MAP=MPEGTS:0,LOCAL:00:00:00.000\n"))
        assertTrue(vtt.contains("00:00:05.000 --> 00:00:07.250\n<i>Hei</i> på deg"))
        assertTrue(vtt.contains("Øverst &amp; nede"))
        val shifted = Subtitles.toWebVtt(cues, offsetMs = 6_000)
        assertTrue(shifted.contains("00:00:00.000 --> 00:00:01.250"))
        assertTrue(shifted.contains("00:00:54.500 --> 00:00:56.000"))
    }

    @Test fun decodesWindows1252AndUtf8() {
        val cp = "Blåbærsyltetøy".toByteArray(charset("windows-1252"))
        assertEquals("Blåbærsyltetøy", Subtitles.decode(cp))
        val utf = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "Blåbær".toByteArray()
        assertEquals("Blåbær", Subtitles.decode(utf))
    }
}
