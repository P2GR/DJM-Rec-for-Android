package com.audiopro.djmrec.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.audiopro.djmrec.R
import com.audiopro.djmrec.storage.TrackMarker
import com.audiopro.djmrec.ui.components.ThreeBandPaths
import com.audiopro.djmrec.ui.components.rulerLabel
import com.audiopro.djmrec.ui.theme.AccentAmber
import com.audiopro.djmrec.ui.theme.AccentGreen
import com.audiopro.djmrec.ui.theme.BackgroundDark
import com.audiopro.djmrec.ui.theme.TextPrimary
import com.audiopro.djmrec.ui.theme.TextSecondary
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

private val RulerHeight = 18.dp
private val LaneGap = 6.dp
private val BarSlot = 4.dp
/** About the recorder's column width, so a kick shows as a spike rather than a block. */
private val BandSlot = 0.75.dp
private val HandleReach = 24.dp
private val HandleWidth = 8.dp
private val FlagWidth = 12.dp
/** How far into the first lane a trim flag still takes the touch, so its target is 48 dp tall. */
private val FlagReach = 26.dp

/** Where each lane sits under the ruler, top to bottom in [SessionModel.lanes] order. */
internal class Rows(val tops: List<Dp>, val heights: List<Dp>, val height: Dp, val mic: Int?)

/** The mic lane keeps room for its section handles; the set and the tracks share the rest. */
internal fun rowsOf(lanes: List<Lane>): Rows {
    val trackCount = lanes.count { it.kind == Lane.Kind.TRACK }
    val tops = mutableListOf<Dp>()
    val heights = mutableListOf<Dp>()
    var y = RulerHeight + 4.dp
    lanes.forEach { lane ->
        val height = when (lane.kind) {
            Lane.Kind.SET -> if (trackCount == 0) 64.dp else 44.dp
            Lane.Kind.TRACK -> (120f / trackCount).dp.coerceIn(22.dp, 36.dp)
            Lane.Kind.MIC -> 64.dp
        }
        tops += y
        heights += height
        y += height + LaneGap
    }
    return Rows(tops, heights, y, lanes.indexOfFirst { it.kind == Lane.Kind.MIC }.takeIf { it >= 0 })
}

/** What the timeline shows right now: the playhead in the middle, or the whole set with a moving playhead. */
private class View(model: SessionModel, width: Float) {
    val duration = model.durationMillis.toDouble()
    val whole = model.wholeSet
    val window = if (whole) duration else model.windowMillis.toDouble()
    // Just under the whole set the view is still sliding to the playhead, so a zoom never makes it jump.
    val start = if (whole) 0.0 else (model.playhead.longValue - window / 2) * min(1.0, (duration - window) / (duration / 2))
    private val scale = width / window

    fun x(millis: Double): Float = ((millis - start) * scale).toFloat()
    fun time(x: Float): Double = start + x / scale
}

/**
 * One lane per track around the playhead, each in its own colour and dimmed while it is not
 * heard; the trimmed-off ends are shaded. Swipe to scrub, tap to jump there and select the mic
 * section under the tap (or none), pinch to zoom, drag the selected section's edges or the trim
 * flags in the ruler.
 * Everything that moves is read in the draw phase, so playback redraws the canvas without
 * recomposing the screen.
 */
@Composable
internal fun SessionTimeline(
    model: SessionModel,
    markers: List<TrackMarker>,
    trimStart: Long,
    trimEnd: Long,
    onTrim: (start: Boolean, millis: Long) -> Unit,
    onSelect: (section: Int?) -> Unit,
    onSeek: (Long) -> Unit,
    onScrub: (started: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    /** Placed exactly over the set's lane. */
    setLane: Modifier = Modifier
) {
    val resources = LocalResources.current
    val measurer = rememberTextMeasurer(cacheSize = 32)
    val rulerStyle = MaterialTheme.typography.labelSmall.copy(color = TextSecondary)
    val tagStyle = MaterialTheme.typography.labelMedium.copy(color = TextPrimary)
    val gainStyle = MaterialTheme.typography.labelSmall.copy(color = AccentAmber)
    val trackLabels = remember(markers) {
        markers.indices.map { resources.getString(R.string.mic_editor_track, it + 1) to "${it + 1}" }
    }
    val description = stringResource(R.string.mic_editor_timeline)
    val select by rememberUpdatedState(onSelect)
    val seek by rememberUpdatedState(onSeek)
    val scrub by rememberUpdatedState(onScrub)
    val trim by rememberUpdatedState(onTrim)
    val trimRange by rememberUpdatedState(trimStart..trimEnd)
    val rows = remember(model) { rowsOf(model.lanes) }
    val lanePaths = remember(model) { model.lanes.map { LanePaths() } }
    Box(modifier.fillMaxWidth().height(rows.height)) {
        Canvas(
            Modifier.fillMaxWidth().height(rows.height)
                .semantics { contentDescription = description }
                // Drags here, a trim flag at the screen edge included, must not start the system's back swipe.
                .systemGestureExclusion()
                .pointerInput(model) {
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val width = size.width.toFloat()
                        val view = View(model, width)
                        val playheadAtDown = model.playhead.longValue
                        val handle = handleAt(model, rows, view, down.position)
                        val flag = trimFlagAt(rows, view, down.position, trimRange)
                        var mode = Gesture.NONE
                        var pinchFrom = 0f
                        var pinchWindow = 0L
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            if (pressed.size >= 2) {
                                val distance = (pressed[0].position - pressed[1].position).getDistance()
                                if (mode != Gesture.PINCH) {
                                    if (mode == Gesture.SCRUB) scrub(false)
                                    mode = Gesture.PINCH
                                    pinchFrom = distance
                                    pinchWindow = view.window.toLong()
                                } else if (distance > 0f) {
                                    model.zoomTo((pinchWindow * pinchFrom / distance).toLong())
                                }
                                event.changes.forEach { it.consume() }
                                continue
                            }
                            if (mode == Gesture.PINCH) continue
                            val change = pressed.first()
                            val delta = change.position - down.position
                            if (mode == Gesture.NONE) {
                                if (abs(delta.x) > slop && abs(delta.x) >= abs(delta.y)) {
                                    mode = when {
                                        flag != null -> Gesture.TRIM
                                        handle != null -> Gesture.EDGE
                                        else -> Gesture.SCRUB
                                    }
                                    if (mode == Gesture.SCRUB) scrub(true)
                                } else if (abs(delta.y) > slop) {
                                    return@awaitEachGesture // a vertical swipe scrolls the page
                                }
                            }
                            when (mode) {
                                Gesture.SCRUB -> {
                                    val to = if (view.whole) view.time(change.position.x)
                                        else playheadAtDown - delta.x / width * view.window
                                    model.playhead.longValue = to.toLong().coerceIn(0L, model.durationMillis)
                                    change.consume()
                                }
                                Gesture.TRIM -> {
                                    trim(flag == true, view.time(change.position.x).toLong())
                                    change.consume()
                                }
                                Gesture.EDGE -> {
                                    model.edit = model.edit.moveEdge(handle == true,
                                        view.time(change.position.x).toLong(), model.durationMillis)
                                    change.consume()
                                }
                                else -> Unit
                            }
                        }
                        when (mode) {
                            Gesture.NONE -> {
                                val at = view.time(down.position.x).toLong()
                                select(if (rows.mic != null && down.position.y >= rows.tops[rows.mic].toPx()) model.edit.indexAt(at) else null)
                                seek(at.coerceIn(0L, model.durationMillis))
                            }
                            Gesture.SCRUB -> scrub(false)
                            else -> Unit
                        }
                    }
                }
        ) {
            val view = View(model, size.width)
            drawLanes(rows)
            drawRuler(view, measurer, rulerStyle, trimStart, trimEnd)
            drawMarkers(view, rows, markers, trackLabels, measurer, tagStyle)
            drawBars(model, rows, view, lanePaths)
            // Half a handle past the lanes, so one at the very start or end still shows whole.
            clipRect(-HandleWidth.toPx() / 2f, 0f, size.width + HandleWidth.toPx() / 2f) {
                drawSections(model, rows, view, measurer, gainStyle) { resources.getString(R.string.mic_editor_db, dbText(it)) }
            }
            drawTrim(view, rows, trimStart, trimEnd)
            drawPlayhead(model, view)
        }
        Box(Modifier.offset(y = rows.tops.first()).fillMaxWidth().height(rows.heights.first()).then(setLane))
        model.lanes.forEachIndexed { index, lane ->
            LaneTag(lane.tag, if (model.heard(lane)) lane.color else TextSecondary, Modifier.offset(6.dp, rows.tops[index] + 3.dp))
        }
    }
}

private enum class Gesture { NONE, SCRUB, EDGE, TRIM, PINCH }

/** True for the selected section's start handle, false for its end, null for neither. */
private fun Density.handleAt(model: SessionModel, rows: Rows, view: View, position: Offset): Boolean? {
    val section = model.edit.current ?: return null
    if (rows.mic == null || position.y < rows.tops[rows.mic].toPx()) return null
    val start = view.x(section.startMillis.toDouble())
    val end = view.x(section.endMillis.toDouble())
    val reach = HandleReach.toPx()
    if (end - start < reach) return null // too narrow to show handles
    val toStart = abs(position.x - start)
    val toEnd = abs(position.x - end)
    return when {
        toStart > reach && toEnd > reach -> null
        else -> toStart <= toEnd
    }
}

/** True for the trim start's flag, false for the end's, null for neither; the flags sit in the ruler, above the lanes. */
private fun Density.trimFlagAt(rows: Rows, view: View, position: Offset, trim: LongRange): Boolean? {
    if (position.y > (rows.tops.first() + FlagReach).toPx()) return null
    val toStart = abs(position.x - view.x(trim.first.toDouble()))
    val toEnd = abs(position.x - view.x(trim.last.toDouble()))
    val reach = HandleReach.toPx()
    return when {
        toStart > reach && toEnd > reach -> null
        else -> toStart <= toEnd
    }
}

@Composable
private fun LaneTag(text: String, color: Color, modifier: Modifier) {
    Surface(modifier.widthIn(max = 180.dp), shape = RoundedCornerShape(4.dp), color = BackgroundDark.copy(alpha = 0.75f)) {
        Text(text, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = color,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp))
    }
}

private fun DrawScope.drawLanes(rows: Rows) {
    val radius = CornerRadius(6.dp.toPx())
    rows.tops.indices.forEach { drawRoundRect(BackgroundDark, Offset(0f, rows.tops[it].toPx()), Size(size.width, rows.heights[it].toPx()), radius) }
}

/** Shades, lane by lane, the parts of the set the trim cuts off; each trim edge gets a line and a flag in the ruler, pointing inwards. */
private fun DrawScope.drawTrim(view: View, rows: Rows, trimStart: Long, trimEnd: Long) {
    val shade = BackgroundDark.copy(alpha = 0.7f)
    fun x(millis: Double) = view.x(millis).coerceIn(0f, size.width)
    val cuts = listOf(x(0.0) to x(trimStart.toDouble()), x(trimEnd.toDouble()) to x(view.duration))
    rows.tops.indices.forEach { row ->
        val top = rows.tops[row].toPx()
        val height = rows.heights[row].toPx()
        cuts.forEach { (from, to) -> if (to > from) drawRect(shade, Offset(from, top), Size(to - from, height)) }
    }
    val flag = Size(FlagWidth.toPx(), RulerHeight.toPx())
    val line = 2.dp.toPx()
    listOf(trimStart to true, trimEnd to false).forEach { (millis, start) ->
        val at = view.x(millis.toDouble())
        if (at < -flag.width || at > size.width + flag.width) return@forEach
        // Kept inside the canvas, so the edges of an untrimmed set still show at the whole-set zoom.
        val edge = at.coerceIn(line / 2f, size.width - line / 2f)
        drawLine(AccentGreen, Offset(edge, 0f), Offset(edge, size.height), strokeWidth = line)
        drawRoundRect(AccentGreen, Offset(if (start) edge else edge - flag.width, 0f), flag, CornerRadius(3.dp.toPx()))
    }
}

/** Ticks every 2 s to 30 min, so a window shows about five labels. */
internal fun tickMillis(windowMillis: Double): Long =
    listOf(1_000L, 2_000L, 5_000L, 10_000L, 30_000L, 60_000L, 120_000L, 300_000L, 600_000L, 1_800_000L, 3_600_000L)
        .firstOrNull { windowMillis / it <= 6 } ?: 7_200_000L

/** Ticks with their times; a time a trim flag would cover is left out. */
private fun DrawScope.drawRuler(view: View, measurer: TextMeasurer, style: TextStyle, trimStart: Long, trimEnd: Long) {
    val flags = listOf(view.x(trimStart.toDouble()), view.x(trimEnd.toDouble()))
    val flag = FlagWidth.toPx()
    val tick = tickMillis(view.window)
    val bottom = RulerHeight.toPx()
    var t = ceil(max(0.0, view.start) / tick) * tick
    val end = min(view.duration, view.start + view.window)
    while (t <= end) {
        val x = view.x(t)
        drawLine(TextSecondary.copy(alpha = 0.5f), Offset(x, bottom - 5.dp.toPx()), Offset(x, bottom))
        val layout = measurer.measure(rulerLabel(t.toLong() / 1000), style)
        val left = x - layout.size.width / 2f
        val right = left + layout.size.width
        if (left > 0f && right < size.width && flags.none { it > left - flag && it < right + flag }) {
            drawText(layout, topLeft = Offset(left, -2.dp.toPx()))
        }
        t += tick
    }
}

private fun DrawScope.drawMarkers(view: View, rows: Rows, markers: List<TrackMarker>, labels: List<Pair<String, String>>,
                                  measurer: TextMeasurer, style: TextStyle) {
    val top = rows.tops.first().toPx()
    val bottom = top + rows.heights.first().toPx()
    val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
    markers.forEachIndexed { index, marker ->
        val x = view.x(marker.positionMillis.toDouble())
        if (x < 0f || x > size.width) return@forEachIndexed
        drawLine(TextPrimary.copy(alpha = 0.28f), Offset(x, top), Offset(x, bottom), strokeWidth = 1.dp.toPx(), pathEffect = dash)
        val room = (markers.getOrNull(index + 1)?.let { view.x(it.positionMillis.toDouble()) } ?: Float.MAX_VALUE) - x
        val text = when {
            room >= 70.dp.toPx() -> labels[index].first
            room >= 28.dp.toPx() -> labels[index].second
            else -> return@forEachIndexed
        }
        val layout = measurer.measure(text, style)
        val pad = 4.dp.toPx()
        val origin = Offset(x + 3.dp.toPx(), bottom - layout.size.height - 3.dp.toPx())
        drawRoundRect(BackgroundDark.copy(alpha = 0.8f), origin, Size(layout.size.width + 2 * pad, layout.size.height.toFloat()),
            CornerRadius(4.dp.toPx()))
        drawText(layout, topLeft = origin + Offset(pad, 0f))
    }
}

/** Loudest 100 ms hop between [from] and [to] ms (at least the hop under [from]). */
private fun peakIn(hops: FloatArray, from: Double, to: Double): Float {
    val first = floor(from / 100).toInt().coerceAtLeast(0)
    val last = max(first + 1, ceil(to / 100).toInt()).coerceAtMost(hops.size)
    var peak = 0f
    for (i in first until last) peak = max(peak, hops[i])
    return peak
}

/** A lane's 3-band columns, rebuilt only when the view moves, zooms or resizes. */
private class LanePaths {
    val paths = ThreeBandPaths()
    var builtFor: List<Any>? = null
}

/**
 * Columns on absolute time buckets, so they slide instead of shimmering; a lane that is not
 * heard is dimmed. The set and the tracks show the recorder's 3-band waveform. The mic is grey
 * outside sections, at the level a new section would get so its loud moments stand out, and amber
 * inside, scaled by the section's gain and fades.
 */
private fun DrawScope.drawBars(model: SessionModel, rows: Rows, view: View, lanePaths: List<LanePaths>) {
    val slot = BarSlot.toPx()
    val count = max(1, (size.width / slot).toInt())
    val bucket = view.window / count
    val barWidth = max(1f, slot * 0.7f)
    val radius = CornerRadius(barWidth / 2f)
    val envelope = model.envelope
    val offset = (model.edit.mix.offsetMicros ?: 0L) / 1000.0
    val dim = TextSecondary.copy(alpha = 0.35f)
    val first = floor(view.start / bucket).toLong()
    val bandCount = max(1, (size.width / BandSlot.toPx()).toInt())
    val bandBucket = view.window / bandCount
    val bandFirst = floor(view.start / bandBucket).toLong()
    model.lanes.forEachIndexed { index, lane ->
        val top = rows.tops[index].toPx()
        val height = rows.heights[index].toPx()
        val alpha = if (model.heard(lane)) 1f else 0.3f
        lane.bands?.let { bands ->
            val cache = lanePaths[index]
            val key = listOf(view.start, view.window, size, top, height)
            // shortcut: rebuilt every frame while zoomed playback scrolls; build in time and translate, as RgbWaveform does, if slow phones stutter.
            if (cache.builtFor != key) {
                cache.paths.reset()
                cache.paths.addHops(bands, bandBucket, bandFirst, bandFirst + bandCount + 1, view::x, top + height / 2f, height * 0.45f)
                cache.builtFor = key
            }
            cache.paths.draw(this, alpha, Rect(0f, top, size.width, top + height))
            return@forEachIndexed
        }
        val hops = lane.hopPeaks ?: return@forEachIndexed
        clipRect(0f, top, size.width, top + height) {
            for (k in first..first + count + 1) {
                val from = k * bucket
                val to = from + bucket
                if (to <= 0.0 || from >= view.duration) continue
                val x = view.x(from)
                val gain = envelope.gainAt(((from + to) / 2).toLong())
                val mic = peakIn(hops, from + offset, to + offset) * (if (gain > 0.0) gain else model.sectionGain).toFloat()
                // A -6 dBFS peak, where new sections put the loud moments, fills the lane.
                val bar = (mic * height * 1.8f).coerceIn(2f, height * 0.95f)
                drawRoundRect(if (gain > 0.0) lane.color.copy(alpha = alpha) else dim, Offset(x, top + (height - bar) / 2f),
                    Size(barWidth, bar), radius)
            }
        }
    }
}

private fun DrawScope.drawSections(model: SessionModel, rows: Rows, view: View, measurer: TextMeasurer, style: TextStyle,
                                   gainText: (Float) -> String) {
    val micRow = rows.mic ?: return
    val top = rows.tops[micRow].toPx()
    val height = rows.heights[micRow].toPx()
    val radius = CornerRadius(6.dp.toPx())
    val edit = model.edit
    edit.sections.forEachIndexed { index, section ->
        val left = view.x(section.startMillis.toDouble())
        val right = view.x(section.endMillis.toDouble())
        if (right < 0f || left > size.width) return@forEachIndexed
        val width = max(2.dp.toPx(), right - left)
        val selected = index == edit.selected
        drawRoundRect(AccentAmber.copy(alpha = 0.16f), Offset(left, top), Size(width, height), radius)
        drawRoundRect(if (selected) TextPrimary else AccentAmber.copy(alpha = 0.8f), Offset(left, top), Size(width, height), radius,
            style = Stroke((if (selected) 2.dp else 1.5.dp).toPx()))
        if (selected && width >= HandleReach.toPx()) {
            val handle = Size(HandleWidth.toPx(), 48.dp.toPx())
            val y = top + (height - handle.height) / 2f
            drawRoundRect(TextPrimary, Offset(left - handle.width / 2f, y), handle, CornerRadius(handle.width / 2f))
            drawRoundRect(TextPrimary, Offset(left + width - handle.width / 2f, y), handle, CornerRadius(handle.width / 2f))
        }
        if (width >= 64.dp.toPx()) {
            val layout = measurer.measure(gainText(section.gainDb), style)
            val pad = 4.dp.toPx()
            val origin = Offset(min(left + width, size.width) - layout.size.width - 2 * pad - 4.dp.toPx(),
                top + height - layout.size.height - 4.dp.toPx())
            drawRoundRect(BackgroundDark.copy(alpha = 0.8f), origin, Size(layout.size.width + 2 * pad, layout.size.height.toFloat()),
                CornerRadius(4.dp.toPx()))
            drawText(layout, topLeft = origin + Offset(pad, 0f))
        }
    }
}

private fun DrawScope.drawPlayhead(model: SessionModel, view: View) {
    val x = view.x(model.playhead.longValue.toDouble())
    val top = RulerHeight.toPx() - 6.dp.toPx()
    drawLine(TextPrimary, Offset(x, top), Offset(x, size.height), strokeWidth = 2.dp.toPx())
    val half = 5.dp.toPx()
    drawPath(Path().apply {
        moveTo(x - half, top - 2.dp.toPx()); lineTo(x + half, top - 2.dp.toPx()); lineTo(x, top + 6.dp.toPx()); close()
    }, TextPrimary)
}

/**
 * The whole set: its waveform with the trimmed-off ends shaded, amber ticks for the mic sections, the
 * timeline's window and the playhead. Tap or drag to jump anywhere.
 */
@Composable
internal fun SessionMinimap(model: SessionModel, trimStart: Long, trimEnd: Long, onSeek: (Long) -> Unit, onScrub: (started: Boolean) -> Unit,
                            modifier: Modifier = Modifier, drawing: Modifier = Modifier) {
    val description = stringResource(R.string.mic_editor_overview)
    val seek by rememberUpdatedState(onSeek)
    val scrub by rememberUpdatedState(onScrub)
    fun timeAt(x: Float, width: Int) = (x / width * model.durationMillis).toLong().coerceIn(0L, model.durationMillis)
    Box(
        modifier.fillMaxWidth().height(48.dp)
            .semantics { contentDescription = description }
            .pointerInput(model) { detectTapGestures { seek(timeAt(it.x, size.width)) } }
            .pointerInput(model) {
                detectHorizontalDragGestures(
                    onDragStart = { scrub(true); model.playhead.longValue = timeAt(it.x, size.width) },
                    onDragEnd = { scrub(false) },
                    onDragCancel = { scrub(false) }
                ) { change, _ ->
                    change.consume()
                    model.playhead.longValue = timeAt(change.position.x, size.width)
                }
            }
            .padding(vertical = 6.dp)
            .then(drawing)
            .drawWithCache {
                val columns = max(1, (size.width / BandSlot.toPx()).toInt())
                val length = model.durationMillis.toDouble() / columns
                val paths = ThreeBandPaths()
                paths.addHops(model.analysis.hopBands, length, 0, columns - 1L, { (it / length * size.width / columns).toFloat() },
                    size.height / 2f, size.height * 0.45f)
                onDrawBehind { drawMinimap(model, paths, trimStart, trimEnd) }
            }
    )
}

private fun DrawScope.drawMinimap(model: SessionModel, paths: ThreeBandPaths, trimStart: Long, trimEnd: Long) {
    val width = size.width
    val duration = model.durationMillis.toFloat().coerceAtLeast(1f)
    fun x(millis: Long) = millis / duration * width
    drawRoundRect(BackgroundDark, cornerRadius = CornerRadius(8.dp.toPx()))
    // Dimmed under the window's frame only.
    paths.draw(this, if (model.wholeSet) 1f else 0.6f)
    val shade = BackgroundDark.copy(alpha = 0.7f)
    drawRect(shade, size = Size(x(trimStart), size.height))
    drawRect(shade, Offset(x(trimEnd), 0f), Size(width - x(trimEnd), size.height))
    val tickTop = size.height - 8.dp.toPx()
    model.edit.sections.forEach { section ->
        drawRect(AccentAmber, Offset(x(section.startMillis), tickTop),
            Size(max(2.dp.toPx(), x(section.endMillis) - x(section.startMillis)), 6.dp.toPx()))
    }
    if (!model.wholeSet) {
        val half = model.windowMillis / 2
        val playhead = model.playhead.longValue
        val left = x((playhead - half).coerceAtLeast(0))
        val right = x((playhead + half).coerceAtMost(model.durationMillis))
        val box = Size(max(4.dp.toPx(), right - left), size.height)
        drawRoundRect(TextPrimary.copy(alpha = 0.08f), Offset(left, 0f), box, CornerRadius(4.dp.toPx()))
        drawRoundRect(TextPrimary, Offset(left, 0f), box, CornerRadius(4.dp.toPx()), style = Stroke(1.5.dp.toPx()))
    }
    val playX = x(model.playhead.longValue).coerceIn(0f, width - 2.dp.toPx())
    drawRect(TextPrimary, Offset(playX, 0f), Size(2.dp.toPx(), size.height))
}
