package com.audiopro.djmrec.streaming

import kotlin.test.Test
import kotlin.test.assertEquals

class PhonePoseTest {
    @Test
    fun aTurnCountsOnlyWhenThePhoneIsClearlyOnItsNewSide() {
        assertEquals(listOf(0, 90, 180, 270, 0), listOf(0, 90, 180, 270, 359).map { phoneTurn(it, current = 0) })
        // Diagonal: stay, whichever side it came from.
        listOf(31, 45, 59).forEach { degrees ->
            assertEquals(0, phoneTurn(degrees, current = 0))
            assertEquals(90, phoneTurn(degrees, current = 90))
        }
        assertEquals(90, phoneTurn(60, current = 0))
        assertEquals(0, phoneTurn(330, current = 270))
        assertEquals(270, phoneTurn(329, current = 270))
    }

    @Test
    fun aPhoneLyingFlatKeepsItsLastSide() {
        assertEquals(90, phoneTurn(-1, current = 90))
    }

    @Test
    fun aPhonePictureIsTallOnlyWhenItIsHeldUpright() {
        val tall = listOf(0, 90, 180, 270).associateWith { PhonePose(it, screenTurn = 0, naturalPortrait = true).portrait }
        assertEquals(mapOf(0 to true, 90 to false, 180 to true, 270 to false), tall)
        // A tablet's natural side is wide.
        assertEquals(false, PhonePose(0, 0, naturalPortrait = false).portrait)
        assertEquals(true, PhonePose(90, 0, naturalPortrait = false).portrait)
    }

    @Test
    fun thePreviewFollowsTheScreenWhenItStaysBehind() {
        listOf(0, 90, 180, 270).forEach { assertEquals(0, PhonePose(it, it, true).previewRotation) }
        // Rotation lock: the picture is turned for viewers, so it is turned back for a screen that did not turn.
        val locked = PhonePose(phoneTurn = 90, screenTurn = 0, naturalPortrait = true)
        assertEquals(270, locked.previewRotation)
        assertEquals(true, locked.screenPortrait)
        assertEquals(180, PhonePose(phoneTurn = 270, screenTurn = 90, naturalPortrait = true).previewRotation)
    }
}
