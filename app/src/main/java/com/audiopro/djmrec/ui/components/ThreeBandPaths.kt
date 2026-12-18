package com.audiopro.djmrec.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import com.audiopro.djmrec.editor.HopBands
import com.audiopro.djmrec.ui.theme.WaveformCdjAll
import com.audiopro.djmrec.ui.theme.WaveformCdjHi
import com.audiopro.djmrec.ui.theme.WaveformCdjLow
import com.audiopro.djmrec.ui.theme.WaveformCdjLowHi
import com.audiopro.djmrec.ui.theme.WaveformCdjLowMid
import com.audiopro.djmrec.ui.theme.WaveformCdjMid
import com.audiopro.djmrec.ui.theme.WaveformCdjMidHi
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * rekordbox's 3-band detail waveform (the CDJ-3000 "3Band" look). The analyzer's levels are
 * PWV7-style band values (byte / 128). Each band reaches its own distance from the axis -- low
 * and mid straight from their level, high through rekordbox's raised cosine -- and the regions
 * nest: every height takes the colour of the set of bands that reach it, so a column's base is
 * cream (all three) and its tip is the colour of the longest band alone.
 */
internal object ThreeBand {
    /** Extent of the high band: rekordbox's raised cosine C(h) = (1 - cos(pi h)) / 2. */
    fun highExtent(level: Float): Float =
        ((1.0 - cos(PI * level.coerceIn(0f, 1f))) / 2.0).toFloat()

    fun lowExtent(level: Float): Float = level.coerceIn(0f, 1f)
    fun midExtent(level: Float): Float = level.coerceIn(0f, 1f)

    /** Colours by the set of bands reaching a height: bit 0 low, bit 1 mid, bit 2 high. */
    val colours = arrayOf(
        WaveformCdjLow, WaveformCdjLow, WaveformCdjMid, WaveformCdjLowMid,
        WaveformCdjHi, WaveformCdjLowHi, WaveformCdjMidHi, WaveformCdjAll
    )

    /** Longest band first (ties go to low, then mid), as rekordbox's CDJ packing orders them. */
    fun longest(low: Float, mid: Float, high: Float): Int =
        if (low >= mid && low >= high) 0 else if (mid >= high) 1 else 2

    /** Shortest band, the tie order reversed so it never equals [longest]. */
    fun shortest(low: Float, mid: Float, high: Float): Int =
        if (high <= mid && high <= low) 2 else if (mid <= low) 1 else 0

    /**
     * [band]'s level (0-1) over the column from [from] to [from] + [length] ms of [bands] (low,
     * mid, high per [HopBands.HOP_MILLIS] hop, 0-255): the average of the hops that start in it,
     * or the hop under it when none does. Zoomed in, every kick keeps its own peak; zoomed out,
     * the set's shape shows instead of a solid block of its loudest hits.
     */
    fun columnLevel(bands: ByteArray, from: Double, length: Double, band: Int): Float {
        val hops = bands.size / 3
        var first = ceil(from / HopBands.HOP_MILLIS).toInt()
        var end = ceil((from + length) / HopBands.HOP_MILLIS).toInt()
        if (end <= first) {
            first = floor(from / HopBands.HOP_MILLIS).toInt()
            end = first + 1
        }
        first = first.coerceAtLeast(0)
        end = end.coerceAtMost(hops)
        if (end <= first) return 0f
        var sum = 0
        for (hop in first until end) sum += bands[hop * 3 + band].toInt() and 0xFF
        return sum / (255f * (end - first))
    }
}

/**
 * The nested regions as one path per band set. Each column is painted outside-in: the longest
 * band's span, then the two longest bands' span over it, then the all-three span, so the
 * regions share no anti-aliased seams.
 */
internal class ThreeBandPaths {
    private val paths = Array(8) { Path() }

    fun reset() = paths.forEach { it.reset() }

    /**
     * Adds the column from [x0] to [x1]. Extents are fractions of [height] above and below
     * [center]: at the left edge ([low], [mid], [high]) and at the right edge (the `next`
     * values), sorted per edge so a ramp between two columns stays continuous. The left edge
     * decides the colours.
     */
    fun addColumn(
        x0: Float, x1: Float, center: Float, height: Float,
        low: Float, mid: Float, high: Float,
        lowNext: Float = low, midNext: Float = mid, highNext: Float = high
    ) {
        val first = ThreeBand.longest(low, mid, high)
        val outer = 1 shl first
        val middle = 7 xor (1 shl ThreeBand.shortest(low, mid, high))
        val a1 = max(low, max(mid, high))
        val a3 = min(low, min(mid, high))
        val b1 = max(lowNext, max(midNext, highNext))
        val b3 = min(lowNext, min(midNext, highNext))
        span(paths[outer], x0, x1, center, a1 * height, b1 * height)
        span(paths[middle], x0, x1, center, (low + mid + high - a1 - a3) * height,
            (lowNext + midNext + highNext - b1 - b3) * height)
        span(paths[7], x0, x1, center, a3 * height, b3 * height)
    }

    /**
     * Adds the columns [first] to [last] of [length] ms each (column k starts at k * [length]
     * ms, drawn from [x] of its start) for [bands], as the editor's analysis makes them: each
     * column at [ThreeBand.columnLevel], ramping into the next as on the recorder.
     */
    fun addHops(bands: ByteArray, length: Double, first: Long, last: Long, x: (Double) -> Float, center: Float, height: Float) {
        val end = bands.size / 3 * HopBands.HOP_MILLIS.toDouble()
        fun low(at: Double) = ThreeBand.lowExtent(ThreeBand.columnLevel(bands, at, length, 0))
        fun mid(at: Double) = ThreeBand.midExtent(ThreeBand.columnLevel(bands, at, length, 1))
        fun high(at: Double) = ThreeBand.highExtent(ThreeBand.columnLevel(bands, at, length, 2))
        var from = first * length
        var low = low(from)
        var mid = mid(from)
        var high = high(from)
        repeat((last - first + 1).toInt()) {
            val to = from + length
            val lowNext = low(to)
            val midNext = mid(to)
            val highNext = high(to)
            if (to > 0.0 && from < end) addColumn(x(from), x(to) + 0.25f, center, height, low, mid, high, lowNext, midNext, highNext)
            from = to
            low = lowNext
            mid = midNext
            high = highNext
        }
    }

    /** Below full [alpha] the regions are dimmed as one layer within [bounds], so the nested spans do not show through. */
    fun draw(scope: DrawScope, alpha: Float = 1f, bounds: Rect = Rect(Offset.Zero, scope.size)) {
        if (alpha >= 1f) {
            for (set in DRAW_ORDER) scope.drawPath(paths[set], ThreeBand.colours[set])
            return
        }
        scope.drawIntoCanvas { canvas ->
            canvas.saveLayer(bounds, Paint().apply { this.alpha = alpha })
            for (set in DRAW_ORDER) scope.drawPath(paths[set], ThreeBand.colours[set])
            canvas.restore()
        }
    }

    private fun span(path: Path, x0: Float, x1: Float, center: Float, left: Float, right: Float) {
        if (left < MIN_SPAN && right < MIN_SPAN) return
        path.moveTo(x0, center - left)
        path.lineTo(x1, center - right)
        path.lineTo(x1, center + right)
        path.lineTo(x0, center + left)
        path.close()
    }

    private companion object {
        /** Single bands, then pairs, then all three: each layer lies inside the one before. */
        val DRAW_ORDER = intArrayOf(1, 2, 4, 3, 5, 6, 7)
        const val MIN_SPAN = 0.25f
    }
}
