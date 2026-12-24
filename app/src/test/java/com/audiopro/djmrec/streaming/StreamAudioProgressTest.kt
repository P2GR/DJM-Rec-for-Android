package com.audiopro.djmrec.streaming

import org.junit.Assert.*
import org.junit.Test

class StreamAudioProgressTest {
    @Test fun timestampsFollowSamplesDespiteBurstDelivery() {
        for (rate in listOf(44100, 48000, 96000)) {
            val clock = PcmFrameClock(rate)
            val first = clock.next(ByteArray(2048), 1_000_000)!!.timeMicros
            val second = clock.next(ByteArray(2048), 1_000_001)!!.timeMicros
            assertEquals(512L * 1_000_000 / rate, second - first)
            assertTrue(clock.next(ByteArray(2048), 2_000_000)!!.timeMicros > second)
        }
    }

    /** Two hours of 2048-frame blocks from a mixer whose 48 kHz is [ppm] off the phone clock. */
    private fun worstDriftMicros(ppm: Double): Long {
        val rate = 48_000
        val clock = PcmFrameClock(rate)
        val mixerRate = rate * (1 + ppm / 1_000_000)
        var captured = 0L
        var worst = 0L
        while (captured < rate * 7_200L) {
            captured += 2048
            val now = 1_000_000L + (captured / mixerRate * 1_000_000).toLong()
            val block = clock.next(ByteArray(2048 * 4), now)!!
            // Audio sent so far vs phone time: what a player clocking video off the audio sees.
            worst = maxOf(worst, kotlin.math.abs(block.timeMicros + block.pcm.size / 4 * 1_000_000L / rate - now))
        }
        return worst
    }

    @Test fun mixerClockDriftStaysWithinLipSyncTolerance() {
        for (ppm in listOf(-100.0, -50.0, 50.0, 100.0)) {
            val drift = worstDriftMicros(ppm)
            assertTrue("$ppm ppm drifted $drift us", drift < 30_000)
        }
    }

    @Test fun correctedBlocksDropOrRepeatOneWholeFrame() {
        val clock = PcmFrameClock(48_000)
        val sizes = (1..4_000).map { clock.next(ByteArray(8192), 1_000_000L + it * 42_666L)!!.pcm.size }
        assertTrue(sizes.all { it in listOf(8188, 8192, 8196) })
    }

    @Test fun busyPhoneLosesNoSoundButRealGapIsKept() {
        for (missed in listOf(0L, 1_000_000L)) {
            val clock = PcmFrameClock(48_000)
            var end = 0L
            for (block in 0..400) {
                val captured = 1_000_000 + block * 42_667L + if (block >= 200) missed else 0
                // The phone gets to blocks 100 to 146 at once, 2 s late.
                val sent = clock.next(ByteArray(8192), if (block in 100..146) 7_309_000 else captured + 42_667)!!
                assertTrue(sent.pcm.size in 8188..8196)
                if (block > 0 && (block < 200 || missed == 0L)) assertEquals(end.toDouble(), sent.timeMicros.toDouble(), 2.0)
                if (block < 200 || block > 230) assertEquals(captured.toDouble(), sent.timeMicros.toDouble(), 20_000.0)
                end = sent.timeMicros + sent.pcm.size / 4 * 1_000_000L / 48_000
            }
        }
    }

    @Test fun soundQueuedAtTheStartDoesNotLagBehindThePicture() {
        val clock = PcmFrameClock(48_000)
        var last = -1L
        for (block in 0..200) {
            val captured = block * 42_667L
            // The phone gets to the first block 300 ms late; the ones behind it are already waiting.
            val sent = clock.next(ByteArray(8192), maxOf(captured + 42_667, 342_667)) ?: continue
            assertTrue(sent.timeMicros > last)
            last = sent.timeMicros
            if (block > 20) {
                assertTrue("${sent.timeMicros - captured} us late", sent.timeMicros - captured < 20_000)
                assertEquals(8192, sent.pcm.size) // nothing left to trim
            }
        }
        assertTrue(last > 8_000_000)
    }

    @Test fun soundThatTurnsUpAfterItsGapIsLeftOut() {
        val clock = PcmFrameClock(48_000)
        for (block in 0..600) {
            val captured = 1_000_000 + block * 42_667L
            // From block 100 the phone is 2 s late, for 5 s; then it has all the missing sound at once.
            val now = when {
                block < 100 -> captured + 42_667
                block <= 270 -> captured + 2_000_000
                else -> maxOf(captured + 42_667, 14_562_000)
            }
            val sent = clock.next(ByteArray(8192), now) ?: continue
            if (block > 330) assertEquals(captured.toDouble(), sent.timeMicros.toDouble(), 21_000.0)
        }
    }

    @Test fun audioStallDetectedEvenWhenVideoKeepsFlowing() {
        val watchdog = MediaProgressWatchdog()
        watchdog.reset(0)
        assertNull(watchdog.failure(1000, 100, 10, 10))
        for (second in 2L..25) assertNull(watchdog.failure(second * 1000, second * 100, 10, second * 10))
        assertEquals(NO_SOUND_SENT, watchdog.failure(26000, 2600, 10, 260))
        watchdog.reset(27000)
        assertNull(watchdog.failure(28000, 2700, 11, 261))
        assertNull(watchdog.failure(37000, 2800, 12, 262))
    }

    @Test fun lostNetworkIsNotBlamedOnAnEncoder() {
        val watchdog = MediaProgressWatchdog()
        watchdog.reset(0)
        assertNull(watchdog.failure(1000, 100, 10, 10))
        // The last frames of both kinds rarely go out in the same second.
        for (second in 2L..26) assertNull(watchdog.failure(second * 1000, second * 100, 10, 11))
        assertEquals(MediaProgressWatchdog.NOTHING_SENT, watchdog.failure(27000, 2700, 10, 11))
    }

    @Test fun slowUplinkThatPausesBetweenBlocksIsNotALostConnection() {
        val watchdog = MediaProgressWatchdog()
        watchdog.reset(0)
        // 8 s in which a block fills up, then 17 s in which the network works through it.
        for (second in 1L..99) {
            val sent = second / 25 * 8 + minOf(second % 25, 8)
            assertNull(watchdog.failure(second * 1000, second * 100, sent * 47, sent * 30))
        }
        // The first thing out after a pause is often sound only.
        assertNull(watchdog.failure(100_000, 10_000, 32 * 47 + 1, 32 * 30))
    }

    @Test fun srtServerThatStopsConfirmingIsNoticedWhileSendingGoesOn() {
        val watchdog = MediaProgressWatchdog()
        fun after(second: Long, roundTrip: Long) = watchdog.failure(second * 1000, second * 100, second * 40, second * 30, roundTrip)
        watchdog.reset(0)
        for (second in 1L..30) assertNull(after(second, 20_000 + second))
        for (second in 31L..39) assertNull(after(second, 20_030))
        assertEquals(MediaProgressWatchdog.NOTHING_SENT, after(40, 20_030))
        // A server that never measures always reports the same figure and is left alone.
        watchdog.reset(0)
        for (second in 1L..60) assertNull(after(second, 100_000))
    }
}
