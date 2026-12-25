package com.jithish.jarvis.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpgradeShowTest {
    @Test fun previewWalksEveryStageInOrderAndSaysItIsAPreview() {
        val seen = LinkedHashSet<UpgradeStage>()
        var last = -1
        for (ms in 0..(UpgradeShow.PREVIEW_MS + 500) step 50) {
            val v = UpgradeShow.preview(ms, "1.3.0")
            assertTrue(v.preview)
            assertTrue(v.progress in 0f..1f, "progress ${v.progress} at $ms")
            assertTrue(v.got in 0..v.total)
            val step = UpgradeShow.step(v.stage)
            assertTrue(step >= last, "went backwards at $ms"); last = step
            seen += v.stage
        }
        assertEquals(UpgradeShow.rail, seen.toList())
    }

    @Test fun railShowsWhereAFailedUpdateStopped() {
        assertEquals(1, UpgradeShow.step(UpgradeStage.Failed, UpgradeStage.Download))
        assertEquals(3, UpgradeShow.step(UpgradeStage.Failed, UpgradeStage.Tap))
        assertEquals(0, UpgradeShow.step(UpgradeStage.Failed, null))
        assertEquals(-1, UpgradeShow.step(UpgradeStage.Idle))
    }

    @Test fun readouts() {
        assertEquals("79.8", UpgradeShow.megabytes(79_832_156))
        assertEquals("0.0", UpgradeShow.megabytes(0))
        assertEquals("3.4 MB/s", UpgradeShow.speed(3_400_000))
        assertEquals("250 KB/s", UpgradeShow.speed(250_000))
        assertEquals("", UpgradeShow.speed(0))
        assertEquals("11 s left", UpgradeShow.left(70_000_000, 80_000_000, 1_000_000))
        assertEquals("2 min left", UpgradeShow.left(0, 150_000_000, 1_000_000))
        assertEquals("", UpgradeShow.left(80, 80, 10))
        assertEquals("", UpgradeShow.left(0, 80, 0))
    }

    @Test fun arrivalShowsOncePerNewVersion() {
        // From 1.2, which kept no record: the phone's install times tell.
        assertTrue(UpgradeShow.justUpgraded(null, 14, 1000, 2000))
        assertFalse(UpgradeShow.justUpgraded(null, 14, 1000, 1000))
        assertTrue(UpgradeShow.justUpgraded(14, 15, 1000, 2000))
        assertFalse(UpgradeShow.justUpgraded(14, 14, 1000, 2000))
    }

    @Test fun voice() {
        for (s in listOf("update yourself", "Hey Jarvis, update yourself.", "check for updates", "is there a new version?", "upgrade Jarvis", "look for an update"))
            assertEquals(UpgradeShow.Voice.Update, UpgradeShow.voice(s), s)
        for (s in listOf("show me the upgrade screen", "preview the update", "play the update animation"))
            assertEquals(UpgradeShow.Voice.Preview, UpgradeShow.voice(s), s)
        for (s in listOf("update my contacts", "update the notes about Ravi", "any update from Ravi", "check for messages", "show me the engine", "what's the update on the cricket"))
            assertNull(UpgradeShow.voice(s), s)
    }

    @Test fun speedMeterNeedsAMomentThenFollowsTheRecentSpeed() {
        val m = SpeedMeter()
        assertEquals(0, m.mark(0, 0))
        assertEquals(0, m.mark(100, 1000))
        assertEquals(1_000_000, m.mark(1000, 1_000_000))
        for (i in 2..10) m.mark(i * 1000L, 1_000_000)
        assertEquals(0, m.mark(11_000, 1_000_000))
    }
}
