package com.audiopro.djmrec.audio

import kotlin.test.Test
import kotlin.test.assertEquals

class RecentPeakTest {
    @Test
    fun `silence between kicks keeps the level, silence after the music does not`() {
        val peak = RecentPeak()
        assertEquals(-12f, peak.add(-12f, 0))
        assertEquals(-12f, peak.add(-60f, 2_900))
        assertEquals(-20f, peak.add(-20f, 3_000)) // the first kick is too long ago now
        assertEquals(-20f, peak.add(-60f, 5_900))
        assertEquals(-60f, peak.add(-60f, 6_000))
    }
}
