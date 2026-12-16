package com.audiopro.djmrec.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MicMixStoreTest {
    @Test
    fun `a live mark covers ten seconds before and twenty after`() {
        val mix = MicMixStore.withLiveMark(MicMix(), 60_000)
        assertEquals(listOf(MicSection(50_000, 80_000, markedLive = true)), mix.sections)
    }

    @Test
    fun `a live mark near the start does not go below zero`() {
        assertEquals(0L, MicMixStore.withLiveMark(MicMix(), 3_000).sections.single().startMillis)
    }

    @Test
    fun `an overlapping mark joins the section and keeps its volume`() {
        val mix = MicMix(listOf(MicSection(70_000, 90_000, gainDb = -2f), MicSection(200_000, 210_000)))
        val marked = MicMixStore.withLiveMark(mix, 60_000)
        assertEquals(listOf(MicSection(50_000, 90_000, gainDb = -2f, markedLive = true), MicSection(200_000, 210_000)),
            marked.sections)
    }

    @Test
    fun `only the phone mic file counts as the mic track`() {
        assertTrue(PhoneMicTrack.isMicTrack("99 Phone mic"))
        assertTrue(PhoneMicTrack.isMicTrack("99 Phone mic_part02"))
        assertTrue(PhoneMicTrack.isMicTrack("99 Phone mic_part02_recovered"))
        assertFalse(PhoneMicTrack.isMicTrack("02 CH1 Post-fader"))
        assertFalse(PhoneMicTrack.isMicTrack("99 Phone mic copy"))
    }
}
