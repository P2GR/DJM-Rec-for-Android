package com.audiopro.djmrec.ui.components

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.audiopro.djmrec.audio.ChannelLevel
import com.audiopro.djmrec.audio.StereoLevels
import com.audiopro.djmrec.audio.TrackWaveformHistory
import com.audiopro.djmrec.ui.theme.AccentRed
import com.audiopro.djmrec.ui.theme.BackgroundDark
import com.audiopro.djmrec.ui.theme.DjmRecMotion
import com.audiopro.djmrec.ui.theme.MeterAmber
import com.audiopro.djmrec.ui.theme.MeterGreen
import com.audiopro.djmrec.ui.theme.MeterRed
import com.audiopro.djmrec.ui.theme.SurfaceVariantDark
import com.audiopro.djmrec.ui.theme.TextSecondary
import kotlin.math.floor
import kotlinx.coroutines.delay

/**
 * One track lane of the multitrack timeline: rekordbox's 3-band detail waveform (see
 * [ThreeBand]) scrolling right to left, newest audio at the playhead on the right edge.
 * Only the draw phase reads [revision], so new data redraws the lane without recomposing.
 */
@Composable
fun TimelineWaveform(
    history: TrackWaveformHistory,
    revision: State<Long>,
    dimmed: Boolean,
    recording: Boolean,
    modifier: Modifier = Modifier
) {
    val cache = remember(history) { TimelinePathCache() }
    val alpha = animateFloatAsState(if (dimmed) 0.35f else 1f, tween(DjmRecMotion.FAST), label = "laneAlpha")
    Canvas(modifier) {
        drawRoundRect(BackgroundDark, cornerRadius = CornerRadius(6.dp.toPx()))
        val center = size.height / 2f
        drawLine(TextSecondary.copy(alpha = 0.12f), Offset(0f, center), Offset(size.width, center))
        cache.ensureBuilt(history, revision.value, size)
        cache.paths.draw(this, alpha.value)
        drawPlayhead(recording)
    }
}

private fun DrawScope.drawPlayhead(recording: Boolean) {
    val x = size.width - 1.dp.toPx()
    drawLine(
        if (recording) AccentRed else TextSecondary.copy(alpha = 0.6f),
        Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.5.dp.toPx()
    )
}

/** Band regions, rebuilt only when the history or size changes. */
private class TimelinePathCache {
    val paths = ThreeBandPaths()
    private var builtRevision = -1L
    private var builtSize = Size.Zero

    fun ensureBuilt(history: TrackWaveformHistory, revision: Long, size: Size) {
        if (revision == builtRevision && size == builtSize) return
        paths.reset()
        val columnWidth = size.width / history.capacity
        val center = size.height / 2f
        val count = history.size
        for (index in 0 until count) {
            val x = size.width - (count - index) * columnWidth
            if (x + columnWidth < 0f) continue
            paths.addColumn(x, x + columnWidth + 0.5f, center, center * 0.92f,
                ThreeBand.lowExtent(history.value(index, 1)),
                ThreeBand.midExtent(history.value(index, 2)),
                ThreeBand.highExtent(history.value(index, 3)))
        }
        builtRevision = revision
        builtSize = size
    }
}

/**
 * Time axis above the lanes. While recording, ticks move with the set's elapsed time
 * (labels every 10 s); otherwise it shows how far back the live input history reaches.
 */
@Composable
fun TimelineRuler(
    spanMillis: Double,
    elapsedMillis: Long,
    recording: Boolean,
    modifier: Modifier = Modifier
) {
    val measurer = rememberTextMeasurer()
    val style = TextStyle(color = TextSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
    Canvas(modifier) {
        if (spanMillis <= 0.0) return@Canvas
        val baseline = size.height
        fun xFor(ageMillis: Double) = (size.width - ageMillis / spanMillis * size.width).toFloat()
        if (recording) {
            val now = elapsedMillis.toDouble()
            var tick = floor(now / 5_000.0) * 5_000.0
            while (tick >= 0 && now - tick <= spanMillis) {
                val x = xFor(now - tick)
                val major = (tick.toLong() / 5_000L) % 2L == 0L
                drawLine(TextSecondary.copy(alpha = if (major) 0.7f else 0.35f),
                    Offset(x, baseline - (if (major) 8.dp else 4.dp).toPx()), Offset(x, baseline))
                if (major) {
                    val layout = measurer.measure(rulerLabel(tick.toLong() / 1000L), style)
                    val left = (x - layout.size.width / 2f).coerceIn(0f, size.width - layout.size.width)
                    if (left + layout.size.width < size.width - 14.dp.toPx()) drawText(layout, topLeft = Offset(left, 0f))
                }
                tick -= 5_000.0
            }
        } else {
            for (seconds in listOf(30, 20, 10)) {
                if (seconds * 1000.0 > spanMillis) continue
                val x = xFor(seconds * 1000.0)
                drawLine(TextSecondary.copy(alpha = 0.5f), Offset(x, baseline - 6.dp.toPx()), Offset(x, baseline))
                val layout = measurer.measure("-${seconds}s", style)
                drawText(layout, topLeft = Offset((x - layout.size.width / 2f).coerceAtLeast(0f), 0f))
            }
        }
        // Playhead marker: a small downward triangle at "now".
        val tip = size.width - 1.dp.toPx()
        val half = 4.dp.toPx()
        val marker = Path().apply {
            moveTo(tip - half, baseline - 8.dp.toPx()); lineTo(tip + half, baseline - 8.dp.toPx()); lineTo(tip, baseline); close()
        }
        drawPath(marker, if (recording) AccentRed else TextSecondary)
    }
}

/** "0:50", or "1:24:10" once a set passes the hour. */
internal fun rulerLabel(totalSeconds: Long): String {
    val seconds = (totalSeconds % 60).toString().padStart(2, '0')
    val minutes = totalSeconds / 60 % 60
    val hours = totalSeconds / 3600
    return if (hours > 0) "$hours:${minutes.toString().padStart(2, '0')}:$seconds" else "$minutes:$seconds"
}

/** Compact two-bar track meter (L above R), moving like the main [StereoVuMeter]. */
@Composable
fun TrackMeter(levels: StereoLevels, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        MonoTrackMeter(levels.left, Modifier.fillMaxWidth().weight(1f))
        MonoTrackMeter(levels.right, Modifier.fillMaxWidth().weight(1f))
    }
}

/**
 * One bar: RMS fill, a tick at the held peak and, past 0 dB, a clip light. Everything that moves
 * is read while drawing, so a lane never recomposes for its meter's animation.
 */
@Composable
fun MonoTrackMeter(level: ChannelLevel, modifier: Modifier = Modifier) {
    val rms = animateFloatAsState(fraction(level.rmsDb), tween(RMS_GLIDE_MS), label = "trackRms")
    val hold = remember { MeterHold() }
    val held = remember { mutableStateOf(level) }
    LaunchedEffect(level) {
        held.value = hold.accept(level, SystemClock.uptimeMillis())
        // In unbroken silence no newer reading comes to end the hold.
        delay(PEAK_HOLD_MS)
        held.value = hold.accept(level, SystemClock.uptimeMillis())
    }
    Canvas(modifier) { drawMeterBar(rms.value, fraction(held.value.peakDb), held.value.isClipping) }
}

/** The peak and clip hold of the main meter, for one bar. */
internal class MeterHold {
    private var peakDb = Float.NEGATIVE_INFINITY
    private var peakAt = 0L
    private var clipUntil = Long.MIN_VALUE

    /** [level] with the loudest peak of the last [PEAK_HOLD_MS] and a clip that stays lit for [CLIP_LATCH_MS]. */
    fun accept(level: ChannelLevel, nowMillis: Long): ChannelLevel {
        if (level.peakDb >= peakDb || nowMillis - peakAt >= PEAK_HOLD_MS) {
            peakDb = level.peakDb
            peakAt = nowMillis
        }
        if (level.isClipping) clipUntil = nowMillis + CLIP_LATCH_MS
        return level.copy(peakDb = peakDb, isClipping = nowMillis < clipUntil)
    }
}

private const val FLOOR_DB = -60f
private const val CEILING_DB = 3f

private fun fraction(db: Float) = ((db - FLOOR_DB) / (CEILING_DB - FLOOR_DB)).coerceIn(0f, 1f)

private fun meterColor(fraction: Float): Color = when {
    fraction >= fraction(0f) -> MeterRed
    fraction >= fraction(-6f) -> MeterAmber
    else -> MeterGreen
}

private fun DrawScope.drawMeterBar(rms: Float, peak: Float, clipping: Boolean) {
    val radius = CornerRadius(size.height / 2f)
    drawRoundRect(SurfaceVariantDark, cornerRadius = radius)
    if (rms * size.width > 0.5f) drawRoundRect(meterColor(rms), size = Size(rms * size.width, size.height), cornerRadius = radius)
    val tick = 2.dp.toPx()
    if (peak * size.width > 1f) {
        drawRect(meterColor(peak), Offset((peak * size.width - tick).coerceAtLeast(0f), 0f), Size(tick, size.height))
    }
    if (clipping) {
        val zero = fraction(0f) * size.width
        drawRoundRect(MeterRed, Offset(zero, 0f), Size(size.width - zero, size.height), radius)
    }
}
