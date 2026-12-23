package com.audiopro.djmrec.storage

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MicMixStoreTest {
    @Test
    fun `only the phone mic file counts as the mic track`() {
        assertTrue(PhoneMicTrack.isMicTrack("99 Phone mic"))
        assertTrue(PhoneMicTrack.isMicTrack("99 Phone mic_part02"))
        assertTrue(PhoneMicTrack.isMicTrack("99 Phone mic_part02_recovered"))
        assertFalse(PhoneMicTrack.isMicTrack("02 CH1 Post-fader"))
        assertFalse(PhoneMicTrack.isMicTrack("99 Phone mic copy"))
    }
}
