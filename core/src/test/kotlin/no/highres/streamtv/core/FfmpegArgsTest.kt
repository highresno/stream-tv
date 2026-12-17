package no.highres.streamtv.core

import no.highres.streamtv.core.stream.AudioAction
import no.highres.streamtv.core.stream.DeliveryMode
import no.highres.streamtv.core.stream.FfmpegArgs
import no.highres.streamtv.core.stream.StreamPlan
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FfmpegArgsTest {
    /** The bundled ffmpeg-kit fftools stop with "Unrecognized option" on this flag. */
    @Test fun remuxUsesOnlyOptionsTheBundledFfmpegKnows() {
        val args = FfmpegArgs.remux("in.mkv", "out", 12.0, StreamPlan(DeliveryMode.REMUX_AUDIO, 0, 1, AudioAction.TO_AAC, false))
        assertFalse(args.contains("-readrate_initial_burst"))
        assertTrue(args.containsAll(listOf("-readrate", "4")))
    }
}
