package com.audiopro.djmrec.streaming

import org.junit.Assert.*
import org.junit.Test

class StreamAudioProgressTest {
    @Test fun timestampsFollowSamplesDespiteBurstDelivery() {
        for (rate in listOf(44100, 48000, 96000)) {
            val clock = PcmFrameClock(rate)
            val first = clock.next(ByteArray(4096), 1_000_000).timeMicros
            val second = clock.next(ByteArray(4096), 1_000_001).timeMicros
            assertEquals(1024L * 1_000_000 / rate, second - first)
            assertTrue(clock.next(ByteArray(4096), 2_000_000).timeMicros > second)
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
            val block = clock.next(ByteArray(2048 * 4), now)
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
        val sizes = (1..4_000).map { clock.next(ByteArray(8192), 1_000_000L + it * 42_666L).pcm.size }
        assertTrue(sizes.all { it in listOf(8188, 8192, 8196) })
    }

    @Test fun audioStallDetectedEvenWhenVideoKeepsFlowing() {
        val watchdog = MediaProgressWatchdog()
        watchdog.reset(0)
        assertNull(watchdog.failure(1000, 100, 10, 10))
        assertNull(watchdog.failure(10000, 200, 10, 20))
        assertEquals("Outgoing AAC audio stalled during livestream", watchdog.failure(11000, 300, 10, 30))
        watchdog.reset(12000)
        assertNull(watchdog.failure(13000, 400, 11, 31))
        assertNull(watchdog.failure(22000, 500, 12, 32))
    }
}
