package no.highres.streamtv.core

import no.highres.streamtv.core.update.Change
import no.highres.streamtv.core.update.Channel
import no.highres.streamtv.core.update.ChannelBuild
import no.highres.streamtv.core.update.Pending
import no.highres.streamtv.core.update.ReleaseNotes
import no.highres.streamtv.core.update.UpdatePlan
import no.highres.streamtv.core.update.relativeTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatePlanTest {
    private val changes = listOf(Change("ccc", "Three", 300), Change("bbb", "Two", 200), Change("aaa", "One", 100))
    private val exp = ChannelBuild(Channel.EXPERIMENTAL, "ccc", 300, changes)

    @Test fun upToDate() {
        assertEquals(Pending.UpToDate, UpdatePlan.pending(Channel.EXPERIMENTAL, "ccc", 300, exp))
    }

    @Test fun newChangesStopAtInstalled() {
        val p = UpdatePlan.pending(Channel.EXPERIMENTAL, "aaa", 100, exp) as Pending.Update
        assertEquals(listOf("ccc", "bbb"), p.changes.map { it.sha })
        assertEquals(2, p.total)
    }

    @Test fun switchToOlderStable() {
        val stable = ChannelBuild(Channel.STABLE, "aaa", 100, changes.drop(2))
        val p = UpdatePlan.pending(Channel.EXPERIMENTAL, "ccc", 300, stable) as Pending.Switch
        assertTrue(p.older)
    }

    @Test fun cleansNotes() {
        assertEquals("Ctrl + drag changes hardness", ReleaseNotes.clean("hr_update: ctrl + drag changes hardness [skip ci]\n\nbody"))
        assertNull(ReleaseNotes.clean("Merge branch 'experimental' into main"))
        assertEquals("Fix: keeps colon", ReleaseNotes.clean("Fix: keeps colon"))
    }

    @Test fun relative() {
        assertEquals("just now", relativeTime(100, 90))
        assertEquals("26 min ago", relativeTime(26 * 60, 0))
        assertEquals("3 h ago", relativeTime(3 * 3600 + 5, 0))
        assertEquals("2 d ago", relativeTime(2 * 86_400, 0))
    }
}
