package com.audiopro.djmrec.audio

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The last beats at waveform snapshot [sequence], newest first, each so many bins before its newest bin.
 * The one at index [one] starts a bar and so does every fourth from there; -1 while that is not known.
 * Only when [sure] do they stand out enough to show.
 */
class BeatGrid(val sequence: Int, val ages: FloatArray, val one: Int, val sure: Boolean, val bpm: Float) {
    /** How many bins snapshot [shown] is newer than these beats; negative while the beats are ahead of the waveform on screen. */
    fun behind(shown: Int) =
        (shown - sequence + BeatTracker.SEQUENCE_WRAP / 2).mod(BeatTracker.SEQUENCE_WRAP) - BeatTracker.SEQUENCE_WRAP / 2
}

/**
 * Finds the tempo, the beats and the bars in the recorder's live 3-band waveform.
 * It reads the snapshots the waveform already draws, so it costs the audio thread nothing.
 */
class BeatTracker {
    /** Low, mid and high of the last 8 s; bin [clock] - 1 is the newest. */
    private val bands = FloatArray(WINDOW * 3)
    private var clock = 0
    private var filled = 0
    private var sequence = 0
    private var seen = 0L
    private var sinceUpdate = 0

    /** Bins from beat to beat, 0 without a steady tempo, and the bin of one of those beats. */
    private var period = 0.0
    private var beat = 0.0
    private var bpm = 0f
    private var sure = false
    /** The tempo looked at last, and for how many updates now another one stood out more, or none did. */
    private var candidate = 0.0
    private var rival = 0
    private var weak = 0
    /** Rising edges by their place between two beats, over about a minute: off-beat hats in a break do not move the beat. */
    private val memory = FloatArray(SPOTS)

    /** The bins of the last beats, [count] in all. */
    private val marks = DoubleArray(MARKS)
    private var count = 0

    /** What tells which beat starts a bar: the sound of the last 8 beats, how much it changed at each, and claps. */
    private val sounds = Array(8) { FloatArray(12) }
    private val changes = FloatArray(9)
    private val claps = FloatArray(4)
    private val evidence = FloatArray(4)
    private var level = 0f
    private var one = -1
    /** When the last bar started by the clock, in ns; 0 while there is no bar to carry on. */
    private var barAt = 0L

    private val signal = FloatArray(WINDOW)
    private val lags = FloatArray(MAX_LAG + 2)

    /** Takes a snapshot of [AudioEngine.getWaveformBins] at [now] in ns; the beats as known then, or null without a steady tempo. */
    fun accept(bins: FloatArray, now: Long): BeatGrid? {
        if (bins.size < 2050 || bins[2049] <= 0f) {
            forget()
            return null
        }
        val next = bins[2048].toInt()
        var fresh = (next - sequence + SEQUENCE_WRAP) % SEQUENCE_WRAP
        // Off screen the waveform stands still, and a reopened input counts from zero: beats from before do not line up with what follows.
        if (now - seen > 500_000_000 || fresh > 511) {
            forget()
            fresh = 0
        }
        seen = now
        sequence = next
        for (bin in 512 - fresh until 512) bins.copyInto(bands, clock++ % WINDOW * 3, bin * 4 + 1, bin * 4 + 4)
        filled = min(filled + fresh, WINDOW)
        sinceUpdate += fresh
        val rate = 1000.0 / bins[2049]
        if (sinceUpdate >= rate / 2) {
            update(rate)
            sinceUpdate = 0
        }
        if (period == 0.0) return null
        mark()
        val ages = FloatArray(min(count, VISIBLE)) { (clock - 1 - marks[(count - 1 - it) % MARKS]).toFloat() }
        val first = if (one < 0) -1 else (count - 1 - one).mod(4)
        barAt = if (first < 0) 0 else now - (1e9 * ages[first] / rate).toLong()
        return BeatGrid(next, ages, first, sure, bpm)
    }

    private fun forget(keep: Int = 0) {
        filled = keep
        period = 0.0
        candidate = 0.0
        sure = false
    }

    private fun update(rate: Double) {
        val n = filled
        if (n < 2 * rate) return
        fun edge(i: Int) = rise(clock - n + i.coerceIn(1, n - 1))
        for (i in 0 until n) signal[i] = 0.25f * edge(i - 1) + 0.5f * edge(i) + 0.25f * edge(i + 1)
        val mean = average(0, n)
        // Nothing moved for 2 s: the music stopped, so its last beats must not live on from the window.
        val recent = (2 * rate).toInt()
        // Put this way round, a level that is not a number ends here too.
        if (!(average(n - recent, n) > 0.1f * mean)) {
            barAt = 0
            return forget(keep = recent)
        }
        if (period == 0.0 && barAt != 0L && resume(n, mean, rate) || n < 4 * rate) return
        val best = comb(n, tempo(n, mean, rate), 0.01, 21) { 0.0 to it }
        val clear = best.value / mean
        if (period == 0.0) {
            val first = (0 until n).indexOfFirst { signal[it] >= mean }
            if (clear > LOCK && n - first > 4 * rate && abs(candidate / best.period - 1) < 0.01) {
                // Music out of silence starts on a beat, even when what sounds between the beats is louder.
                val silence = first > rate
                val between = silence && ((n - 1 - first - best.phase) / best.period).mod(1.0) in 0.35..0.65
                start(best.period, if (between) best.phase + best.period / 2 else best.phase, rate, if (silence) clock - n + first else -1)
                if (silence) memory[0] += memory.sum()
                sure = true
            }
            candidate = best.period
            return
        }
        val phase = clock - 1 - beat
        val near = comb(n, period, 0.003, 13, 0.5) { (phase - 0.12 * period).mod(period).let { it to it + 0.24 * period } }
        val kept = near.value / mean
        // Another tempo stands out more: change over once that lasts.
        rival = if (clear > LOCK && clear > HOLD * kept && abs(best.period / period - 1) > 0.01) rival + 1 else 0
        if (rival == 8) {
            start(best.period, best.phase, rate)
            sure = true
            return
        }
        // Without kicks the last ones heard fit many grids: hold this one until they are back.
        val latest = (0 until 4).sumOf { signalAt(n - 1 - near.phase - it * near.period, n) } / 4
        if (rival == 0 && kept > KEEP && latest > KEEP * mean) take(near.period, near.phase, rate)
        for (spot in memory.indices) memory[spot] *= exp(-sinceUpdate / (100 * period)).toFloat()
        remember(n - sinceUpdate)
        val strongest = memory.indices.maxBy(::spot)
        if (strongest in SPOTS / 8 + 1 until SPOTS - SPOTS / 8 && spot(strongest) > 1.25f * maxOf(spot(0), spot(1), spot(SPOTS - 1)))
            start(period, clock - 1 - beat - strongest * period / SPOTS, rate)
        // Once found, the beats run on through a break, for a minute at most.
        weak = if (kept >= 5f) 0 else weak + 1
        sure = rival < 2 && (weak == 0 || sure && weak < 120)
    }

    /** How much louder a bin is than the one before it. Open hats play between the kicks, so the highs count less. */
    private fun rise(bin: Int): Float {
        val at = bin % WINDOW * 3
        val before = (bin - 1) % WINDOW * 3
        return max(0f, bands[at] - bands[before]) + max(0f, bands[at + 1] - bands[before + 1]) +
            0.25f * max(0f, bands[at + 2] - bands[before + 2])
    }

    private fun average(from: Int, to: Int): Float {
        var sum = 0f
        for (i in from until to) sum += signal[i]
        return sum / (to - from)
    }

    private fun remember(from: Int) {
        for (i in from until filled) {
            val place = (clock - filled + i - beat) / period
            memory[((place - floor(place)) * SPOTS + 0.5).toInt() % SPOTS] += signal[i]
        }
    }

    private fun spot(at: Int) = memory[at] + (memory[(at + 1) % SPOTS] + memory[(at + SPOTS - 1) % SPOTS]) / 2

    /** Puts the beats [length] bins apart, the last one [phase] bins ago. */
    private fun take(length: Double, phase: Double, rate: Double) {
        val now = (60 * rate / length).toFloat()
        // The shown tempo settles over a few updates, unless it really changed.
        bpm = if (period == 0.0 || abs(now / bpm - 1) > 0.005f) now else bpm + (now - bpm) / 4
        period = length
        beat = clock - 1 - phase
    }

    /** Another beat than before: marks it back to the start of the window, or to the first [sound] out of silence, and counts its bars afresh. */
    private fun start(length: Double, phase: Double, rate: Double, sound: Int = -1) {
        take(length, phase, rate)
        rival = 0
        weak = 0
        memory.fill(0f)
        remember(0)
        changes.fill(0f)
        claps.fill(0f)
        evidence.fill(0f)
        level = 0f
        one = -1
        count = 0
        // However short the silence was, four silent beats before the first one show it as the 1.
        if (sound >= 0) repeat(4) {
            marks[it] = beat + (((sound - beat) / period).roundToInt() + it - 4) * period
            sounds[it].fill(0f)
            count = 4
        }
        mark()
    }

    /** Back after a short while off screen: if the beat is still where the clock expects it, it carries on and so do its bars. */
    private fun resume(n: Int, mean: Float, rate: Double): Boolean {
        val length = 60 * rate / bpm
        val heard = comb(n, length, 0.003, 13) { 0.0 to it }
        val beats = ((seen - barAt) * rate / 1e9 - heard.phase) / length
        // Over a longer time a small change of tempo could add up to a whole beat.
        if (seen - barAt > 120e9 || heard.value < KEEP * mean || abs(beats - beats.roundToInt()) > 0.2) return false
        // The tempo from before is more exact than what 2 s of sound tell.
        start(length, heard.phase, rate)
        one = (count - 1 - beats.roundToInt()).mod(4)
        evidence[one] += 1f
        sure = true
        return true
    }

    /** Marks the beats up to the newest bin. A mark stays where it was put, so on screen it never shuffles along the waveform. */
    private fun mark() {
        while (true) {
            val last = if (count == 0) clock - filled - period / 2 else marks[(count - 1) % MARKS]
            val at = beat + floor((last - beat) / period + 1.5) * period
            if (at > clock - 1) return
            marks[count++ % MARKS] = at
            if (count > 1) hear(count - 2)
        }
    }

    /** Weighs which beats start a bar: there the sound changes most, music out of silence begins, and no clap falls. */
    private fun hear(i: Int) {
        val quarter = (marks[(i + 1) % MARKS] - marks[i % MARKS]) / 4
        val sound = sounds[i % 8]
        for (part in 0 until 4) {
            // A beat's sound starts just before its mark.
            val from = (marks[i % MARKS] + (part - 0.4) * quarter).toInt().coerceAtLeast(clock - filled)
            val to = (marks[i % MARKS] + (part + 0.6) * quarter).toInt()
            for (band in 0 until 3) {
                var sum = 0f
                for (bin in from until to) sum += bands[bin % WINDOW * 3 + band]
                sound[part * 3 + band] = if (to > from) sum / (to - from) else 0f
            }
        }
        level += (sqrt(sound.sumOf { (it * it).toDouble() }).toFloat() - level) / min(32, i + 1)
        claps[i % 4] += (sound[1] + sound[2] - claps[i % 4]) / 16
        if (i >= 7) {
            var change = 0f
            for (k in 0 until 12) {
                var difference = 0f
                for (back in 0 until 8) difference += if (back < 4) sounds[(i - back) % 8][k] else -sounds[(i - back) % 8][k]
                change += difference * difference
            }
            changes[(i - 3) % 9] = sqrt(change) / 4
            val middle = i - 7
            // Only the biggest change within four beats on either side counts.
            if (middle >= 4 && changes[middle % 9] == changes.max())
                evidence[middle % 4] += (changes[middle % 9] / max(level, 0.001f)).pow(1.5f)
        }
        // Limited, so that a mix that is not in step can still move the bar.
        val most = evidence.max()
        if (most > 3) for (place in 0 until 4) evidence[place] *= 3 / most
        val clap = 4 * (claps[1] + claps[3] - claps[0] - claps[2]) / max(level, 0.001f)
        fun score(place: Int) = evidence[place] + if (place % 2 == 0) clap else -clap
        val (best, second) = (0 until 4).sortedByDescending(::score)
        if (score(best) - score(if (one < 0) second else one) > 0.8f) one = best
    }

    /** The period whose multiples repeat best; the bar counts most, so a syncopated rhythm keeps its own tempo. */
    private fun tempo(n: Int, mean: Float, rate: Double): Double {
        for (lag in 0..MAX_LAG) {
            var sum = 0f
            for (i in lag until n) sum += (signal[i] - mean) * (signal[i - lag] - mean)
            lags[lag] = sum / (n - lag * 0.999f)
        }
        var found = 0.0
        var top = -1.0
        for (step in 0 until 400) {
            val bpm = MAX_BPM * exp(step / 399.0 * ln(MIN_BPM / MAX_BPM))
            val p = 60 * rate / bpm
            val score = 0.5 * lagAt(p) + lagAt(2 * p) + 2 * lagAt(4 * p) + lagAt(8 * p)
            val octaves = ln(bpm / 135) / ln(2.0) / 0.8
            val weighted = max(0.0, score) * exp(-0.5 * octaves * octaves)
            if (weighted > top) {
                top = weighted
                found = p
            }
        }
        return found
    }

    private fun lagAt(lag: Double): Double {
        val at = lag.toInt()
        if (at >= MAX_LAG) return lags[MAX_LAG].toDouble()
        return lags[at] + (lag - at) * (lags[at + 1] - lags[at])
    }

    private class Comb(val value: Float, val period: Double, val phase: Double)

    /** The beats that best cover the rising edges: a period within [spread] of [around] and its phase within [phases]. */
    private inline fun comb(n: Int, around: Double, spread: Double, steps: Int, phaseStep: Double = 1.0,
                            phases: (Double) -> Pair<Double, Double>): Comb {
        var value = -1f
        var bestPeriod = around
        var bestPhase = 0.0
        for (step in 0 until steps) {
            val p = around * (1 - spread + 2 * spread * step / (steps - 1))
            val (from, to) = phases(p)
            val beats = ((n - 2 - max(0.0, to)) / p).toInt() + 1
            val fade = exp(-1.5 * p / n)
            var phase = from
            while (phase < to) {
                var weight = 1.0
                var total = 0.0
                var sum = 0.0
                var at = n - 1 - phase
                repeat(beats) {
                    sum += weight * signalAt(at, n)
                    total += weight
                    weight *= fade
                    at -= p
                }
                val mean = (sum / total).toFloat()
                if (mean > value) {
                    value = mean
                    bestPeriod = p
                    bestPhase = phase
                }
                phase += phaseStep
            }
        }
        return Comb(value, bestPeriod, bestPhase)
    }

    private fun signalAt(at: Double, n: Int): Double {
        val i = at.toInt()
        if (i >= n - 1) return signal[n - 1].toDouble()
        if (at <= 0) return signal[0].toDouble()
        return signal[i] + (at - i) * (signal[i + 1] - signal[i])
    }

    companion object {
        /** Where the native bin counter starts again. */
        const val SEQUENCE_WRAP = 1048576
        /** 8 s of bins. */
        private const val WINDOW = 1306
        /** Eight beats at [MIN_BPM]. */
        private const val MAX_LAG = 1121
        private const val MIN_BPM = 70.0
        private const val MAX_BPM = 180.0
        private const val SPOTS = 24
        /** More beats than fit in 8 s, and than fit on screen. */
        private const val MARKS = 32
        private const val VISIBLE = 12
        /** How far beats must stand out to be found, and to be followed once found. */
        private const val LOCK = 6f
        private const val KEEP = 3f
        /** How much clearer another beat must be before it replaces the one shown. */
        private const val HOLD = 1.5f
    }
}
