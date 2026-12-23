package com.audiopro.djmrec.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

class BeatTrackerTest {
    private val binMillis = 6.125

    /** Bins of a drum pattern: kicks on the beat, open hats between them; [bpm] 0 is a held chord. */
    private fun pattern(bpm: Double, seconds: Int, firstBeat: Double = 0.3): FloatArray {
        val beat = if (bpm == 0.0) 0.0 else 60 / bpm
        return bins(seconds) { t ->
            fun since(offset: Double) = (t - firstBeat - offset).mod(beat)
            val kick = if (beat == 0.0) 0.5 else exp(-since(0.0) * 9)
            val hat = if (beat == 0.0) 0.2 else exp(-since(beat / 2) * 14)
            Triple(0.9 * kick, 0.5 * kick + 0.15 * hat, 0.9 * hat)
        }
    }

    private fun bins(seconds: Int, sound: (Double) -> Triple<Double, Double, Double>): FloatArray {
        val bins = FloatArray((seconds * 1000 / binMillis).toInt() * 4)
        for (i in 0 until bins.size / 4) {
            val (low, mid, high) = sound(i * binMillis / 1000)
            bins[i * 4 + 1] = low.toFloat()
            bins[i * 4 + 2] = mid.toFloat()
            bins[i * 4 + 3] = high.toFloat()
        }
        return bins
    }

    /** What the recorder hands over every 33 ms: the last 512 bins, the bin counter and the bin length. Off screen for a minute at [breakAt]. */
    private fun run(tracker: BeatTracker, bins: FloatArray, start: Int = 0, breakAt: Int = Int.MAX_VALUE,
                    onUpdate: (Int, BeatGrid?) -> Unit = { _, _ -> }): BeatGrid? {
        var last: BeatGrid? = null
        val snapshot = FloatArray(2050)
        snapshot[2049] = binMillis.toFloat()
        var end = 512
        while (end <= bins.size / 4) {
            System.arraycopy(bins, (end - 512) * 4, snapshot, 0, 2048)
            snapshot[2048] = ((start + end) % BeatTracker.SEQUENCE_WRAP).toFloat()
            last = tracker.accept(snapshot, (end * binMillis * 1e6).toLong() + if (end < breakAt) 0 else 60_000_000_000)
            onUpdate(end, last)
            end += 5
        }
        return last
    }

    private fun offBeatMillis(grid: BeatGrid, end: Int, bpm: Double, firstBeat: Double = 0.3): Double {
        val beat = 60_000 / bpm
        val at = (end - 1 - grid.ages[0]) * binMillis - firstBeat * 1000
        return abs((at + beat / 2).mod(beat) - beat / 2)
    }

    @Test
    fun `finds the tempo and the kicks, not the hats`() {
        for (bpm in listOf(100.0, 124.0, 128.5, 174.0)) {
            var end = 0
            val grid = run(BeatTracker(), pattern(bpm, 20)) { at, _ -> end = at }
            assertNotNull("$bpm", grid)
            assertEquals(bpm, grid!!.bpm.toDouble(), 0.3)
            assertEquals("off the kick at $bpm", 0.0, offBeatMillis(grid, end, bpm), 15.0)
            assertTrue("sure at $bpm", grid.sure)
        }
    }

    /**
     * A set at 126 BPM out of silence: claps on 2 and 4, something new every 32 beats, and from beat 128 a break of
     * 32 beats with only off-beat hats. Every mark must stand on its beat, stay there, and be the 1 on every fourth.
     */
    @Test
    fun `marks every beat once, in place, and the first of each bar`() {
        val beat = 60 / 126.0
        val quiet = 5.0
        val set = bins(120) { time ->
            val t = time - quiet
            val number = (t / beat).toInt()
            fun hit(offset: Double, decay: Double) = exp(-(t - offset).mod(beat) * decay)
            val pause = number in 128..159
            val kick = if (pause) 0.0 else hit(0.0, 9.0)
            val clap = if (number % 2 == 1 && !pause) hit(0.0, 14.0) else 0.0
            val hat = if (number >= 32) hit(beat / 2, 14.0) else 0.0
            val line = if (number / 32 % 2 == 1) 0.3 else 0.0
            if (t < 0) Triple(0.0, 0.0, 0.0) else Triple(0.9 * kick, 0.4 * kick + 0.4 * clap + line, 0.5 * clap + 0.6 * hat)
        }
        val marks = sortedMapOf<Int, Double>()
        var since = 0.0
        run(BeatTracker(), set) { end, grid ->
            val now = end * binMillis / 1000 - quiet
            if (grid?.sure == true && since == 0.0) since = now
            if (since > 0) assertTrue("shown at $now s", grid!!.sure)
            if (grid?.sure == true && grid.one >= 0) grid.ages.forEachIndexed { i, age ->
                val at = (end - 1 - age) * binMillis / 1000 - quiet
                val number = (at / beat).roundToInt()
                if (at < 0) return@forEachIndexed
                assertEquals("beat $number", number * beat, at, 0.015)
                assertEquals("beat $number stays put", marks.getOrPut(number) { at }, at, 0.001)
                assertEquals("beat $number is a 1", number % 4 == 0, (i - grid.one) % 4 == 0)
            }
        }
        assertTrue("shown after $since s", since < 6)
        assertEquals("no beat left out", marks.lastKey() - marks.firstKey() + 1, marks.size)
        assertTrue("up to the end: ${marks.lastKey()}", marks.lastKey() >= 240)
    }

    @Test
    fun `starts on the kick out of silence, also when the bass between the kicks is louder`() {
        val beat = 60 / 126.0
        val quiet = 5.0
        val set = bins(40) { time ->
            val t = time - quiet
            val kick = if (t < 0) 0.0 else exp(-t.mod(beat) * 9)
            val bass = if (t < beat / 2) 0.0 else exp(-(t - beat / 2).mod(beat) * 9)
            Triple(0.5 * kick + 0.8 * bass, 0.3 * kick, 0.0)
        }
        var shown = 0
        run(BeatTracker(), set) { end, grid ->
            if (grid?.sure == true) {
                shown++
                assertEquals("off the kick", 0.0, offBeatMillis(grid, end, 126.0, firstBeat = quiet), 20.0)
            }
        }
        assertTrue("never shown", shown > 500)
    }

    @Test
    fun `keeps the beat when the native bin counter starts again`() {
        var end = 0
        val grid = run(BeatTracker(), pattern(126.0, 30), start = BeatTracker.SEQUENCE_WRAP - 2000) { at, _ -> end = at }
        assertEquals(126.0, grid!!.bpm.toDouble(), 0.3)
        assertEquals(0.0, offBeatMillis(grid, end, 126.0), 15.0)
    }

    @Test
    fun `starts again after the waveform was off screen`() {
        val first = pattern(126.0, 20)
        val bins = first + pattern(126.0, 20, firstBeat = 0.5)
        val at = first.size / 4
        var back = 0.0
        run(BeatTracker(), bins, breakAt = at) { end, grid ->
            if (end >= at && grid?.sure == true) {
                assertEquals("off the kick after the break", 0.0, offBeatMillis(grid, end - at, 126.0, firstBeat = 0.5), 20.0)
                if (back == 0.0) back = (end - at) * binMillis / 1000
            }
        }
        assertTrue("back after $back s", back in 1.0..6.0)
    }

    /** Kicks alone, after less than 2 s of silence: the first is a 1. The minute off screen is 100 or 126 beats, so not always whole bars. */
    @Test
    fun `starts the bars at the first kick and carries them on after a while off screen`() {
        for (bpm in listOf(100.0, 126.0)) {
            val beat = 60 / bpm
            val quiet = 5.0
            val set = bins(40) { t -> if (t < quiet) Triple(0.0, 0.0, 0.0) else exp(-(t - quiet).mod(beat) * 9).let { Triple(0.9 * it, 0.5 * it, 0.0) } }
            val at = (25_000 / binMillis).toInt()
            var back = 0.0
            var ones = 0
            var tempo = 0f
            run(BeatTracker(), set, breakAt = at) { end, grid ->
                if (grid?.sure == true && end >= at && back == 0.0) {
                    back = (end - at) * binMillis / 1000
                    assertEquals("tempo on coming back", tempo, grid.bpm, 0.01f)
                }
                if (grid?.sure == true) tempo = grid.bpm
                if (grid?.sure == true && grid.one >= 0) {
                    val one = (end - 1 - grid.ages[grid.one]) * binMillis / 1000 - quiet + if (end < at) 0 else 60
                    assertEquals("beat ${one / beat} at $bpm is a 1", 0, (one / beat).roundToInt() % 4)
                    ones++
                } else if (end >= at) assertEquals("no 1 at $bpm", 0.0, back, 0.0)
            }
            assertTrue("back after $back s at $bpm", back in 1.0..3.0)
            assertTrue("shown $ones times at $bpm", ones > 700)
        }
    }

    @Test
    fun `beats a moment ahead of the drawn waveform stay in place, also where the counter wraps`() {
        fun beats(sequence: Int) = BeatGrid(sequence, FloatArray(0), -1, true, 126f)
        assertEquals(5, beats(100).behind(105))
        assertEquals(-5, beats(105).behind(100))
        assertEquals(6, beats(BeatTracker.SEQUENCE_WRAP - 2).behind(4))
        assertEquals(-6, beats(4).behind(BeatTracker.SEQUENCE_WRAP - 2))
    }

    @Test
    fun `starts again when the input was reopened, and after broken sound`() {
        val tracker = BeatTracker()
        assertTrue(run(tracker, pattern(126.0, 20), start = 5000)!!.sure)
        val snapshot = FloatArray(2050) { 0.5f }
        snapshot[2048] = 3f
        snapshot[2049] = binMillis.toFloat()
        assertNull(tracker.accept(snapshot, (20_000 * 1e6).toLong()))

        val broken = pattern(126.0, 40)
        for (i in 10_000 until 10_200) broken[i] = Float.NaN
        assertTrue(run(BeatTracker(), broken)!!.sure)
    }

    @Test
    fun `lets go of the beat soon after the music stops`() {
        val music = 20 * 1000 / binMillis
        for (floor in listOf(0f, 0.001f)) { // silence, and noise at -60 dB
            val quiet = FloatArray((15 * 1000 / binMillis).toInt() * 4) { if (it % 4 == 0) 0f else floor * ((it * 7919) % 13) / 13f }
            var until = 0.0
            run(BeatTracker(), pattern(126.0, 20) + quiet) { end, grid -> if (grid?.sure == true) until = (end - music) * binMillis / 1000 }
            assertTrue("still sure $until s after the music stopped", until < 5)
        }
    }

    @Test
    fun `shows no tempo without a beat and forgets it when the waveform stops`() {
        assertNull(run(BeatTracker(), pattern(0.0, 20)))
        val tracker = BeatTracker()
        assertNotNull(run(tracker, pattern(126.0, 20)))
        assertNull(tracker.accept(FloatArray(0), 0))
    }
}
