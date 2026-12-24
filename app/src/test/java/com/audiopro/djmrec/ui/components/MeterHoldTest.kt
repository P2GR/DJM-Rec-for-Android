package com.audiopro.djmrec.ui.components

import com.audiopro.djmrec.audio.ChannelLevel
import kotlin.test.Test
import kotlin.test.assertEquals

class MeterHoldTest {
    private val hold = MeterHold()
    private fun at(millis: Long, peakDb: Float, clipping: Boolean = false) = hold.accept(ChannelLevel(peakDb, -20f, clipping), millis)

    @Test
    fun `the loudest peak stays two seconds, then the live peak shows again`() {
        assertEquals(-3f, at(0, -3f).peakDb)
        assertEquals(-3f, at(1_999, -30f).peakDb)
        assertEquals(-30f, at(2_000, -30f).peakDb)
        assertEquals(-10f, at(2_066, -10f).peakDb)
        assertEquals(-20f, at(2_066, -10f).rmsDb)
    }

    @Test
    fun `a clip of one reading stays lit a second and a half`() {
        assertEquals(false, at(0, -3f).isClipping)
        assertEquals(true, at(66, 0f, clipping = true).isClipping)
        assertEquals(true, at(1_565, -30f).isClipping)
        assertEquals(false, at(1_566, -30f).isClipping)
    }
}
