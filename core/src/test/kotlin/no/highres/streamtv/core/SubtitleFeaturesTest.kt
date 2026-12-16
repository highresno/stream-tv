package no.highres.streamtv.core

import no.highres.streamtv.core.link.LinkType
import no.highres.streamtv.core.link.Links
import no.highres.streamtv.core.subtitle.Cue
import no.highres.streamtv.core.subtitle.OnlineSubtitles
import no.highres.streamtv.core.subtitle.OsHash
import no.highres.streamtv.core.subtitle.SubtitleSync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleFeaturesTest {
    private val cues = listOf(Cue(1000, 2000, "a"), Cue(5000, 6000, "b"), Cue(9000, 9500, "c"))

    @Test fun shiftMovesCuesAndDropsOnesBeforeZero() {
        assertEquals(listOf(Cue(1500, 2500, "a"), Cue(5500, 6500, "b"), Cue(9500, 10000, "c")), SubtitleSync.shift(cues, 500))
        val earlier = SubtitleSync.shift(cues, -2500)
        assertEquals(listOf(Cue(2500, 3500, "b"), Cue(6500, 7000, "c")), earlier)
        assertEquals(listOf(Cue(0, 500, "a")), SubtitleSync.shift(listOf(Cue(1000, 2000, "a")), -1500))
        assertTrue(SubtitleSync.shift(cues, 0) === cues)
    }

    @Test fun lineSpokenNowSetsOffsetSoTheLineStartsNow() {
        assertEquals(1, SubtitleSync.nearestLine(cues, 0, 4200))
        assertEquals(0, SubtitleSync.nearestLine(cues, 3000, 4200))
        assertEquals(-1, SubtitleSync.nearestLine(emptyList(), 0, 0))
        val off = SubtitleSync.offsetToStartAt(cues[1], 3800)
        assertEquals(-1200, off)
        assertEquals(3800, SubtitleSync.shift(cues, off)[1].startMs)
        assertEquals(SubtitleSync.MAX_MS, SubtitleSync.offsetToStartAt(cues[0], 99_999_999))
    }

    @Test fun holdingAcceleratesSteps() {
        assertEquals(100, SubtitleSync.stepForRepeat(0))
        assertEquals(250, SubtitleSync.stepForRepeat(6))
        assertEquals(1000, SubtitleSync.stepForRepeat(30))
    }

    @Test fun osHashMatchesReferenceAlgorithm() {
        val size = 200_000L
        val head = ByteArray(OsHash.CHUNK) { 1 }
        val tail = ByteArray(OsHash.CHUNK) { 2 }
        // Each 8-byte word of 0x01 bytes is 0x0101010101010101; 8192 words per chunk.
        val expected = size + 8192L * 0x0101010101010101L + 8192L * 0x0202020202020202L
        assertEquals("%016x".format(expected), OsHash.compute(size, head, tail))
        assertNull(OsHash.compute(100, head, tail))
    }

    @Test fun searchParamsAreSortedAndLowerCase() {
        val p = OnlineSubtitles.searchParams("abc", "The Office", null, 2, 5)
        assertEquals(listOf("episode_number", "languages", "moviehash", "query", "season_number"), p.map { it.first })
        assertEquals("the office", p.first { it.first == "query" }.second)
        val m = OnlineSubtitles.searchParams(null, "Dune", 2021, null, null)
        assertEquals(listOf("languages", "query", "year"), m.map { it.first })
    }

    @Test fun parsesAndRanksSearchResults() {
        val body = """{"data":[
          {"attributes":{"language":"en","download_count":900,"release":"Dune.2021.1080p","moviehash_match":false,"files":[{"file_id":1,"file_name":"a.srt"}]}},
          {"attributes":{"language":"no","download_count":10,"release":"Dune.2021.NORDiC","files":[{"file_id":2,"file_name":"b.srt"}]}},
          {"attributes":{"language":"en","download_count":5,"release":"","moviehash_match":true,"fps":23.976,"files":[{"file_id":3,"file_name":"c.srt"}]}},
          {"attributes":{"language":"no","files":[]}}
        ]}"""
        val r = OnlineSubtitles.rank(OnlineSubtitles.parseSearch(body))
        assertEquals(listOf(3L, 2L, 1L), r.map { it.fileId })
        assertEquals("c.srt", r[0].release)
        assertTrue(r[0].hashMatch)
        assertEquals(23.976, r[0].fps!!, 0.0001)
        assertTrue(OnlineSubtitles.parseSearch("not json").isEmpty())
    }

    @Test fun parsesLoginAndDownload() {
        val l = OnlineSubtitles.parseLogin("""{"token":"t1","base_url":"vip-api.opensubtitles.com","status":200}""")!!
        assertEquals("https://vip-api.opensubtitles.com/api/v1", l.baseUrl)
        assertNull(OnlineSubtitles.parseLogin("""{"message":"bad"}"""))
        val d = OnlineSubtitles.parseDownload("""{"link":"https://dl.example/x.srt","remaining":17,"reset_time":"5 hours"}""")
        assertEquals(17, d.remaining)
        assertEquals("https://dl.example/x.srt", d.url)
        assertNull(OnlineSubtitles.parseDownload("""{"message":"quota"}""").url)
    }

    @Test fun parsesLinks() {
        val hls = Links.parse("Check this https://cdn.example.com/show/master.m3u8?token=1 ok")!!
        assertEquals(LinkType.HLS, hls.type)
        assertEquals("cdn.example.com", hls.title)
        assertTrue(hls.tvCanPlay)
        val mkv = Links.parse("https://example.com/films/My.Film_2020.mkv")!!
        assertEquals(LinkType.FILE, mkv.type)
        assertEquals("My Film 2020", mkv.title)
        assertFalse(mkv.tvCanPlay)
        assertEquals(LinkType.DASH, Links.parse("https://x.no/a/manifest.mpd")!!.type)
        assertNull(Links.parse("ftp://x.no/a.mp4"))
        assertNull(Links.parse("hello"))
    }
}
