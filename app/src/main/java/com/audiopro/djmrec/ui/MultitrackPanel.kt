package com.audiopro.djmrec.ui

import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.RadioButton
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.audiopro.djmrec.R
import com.audiopro.djmrec.translated
import com.audiopro.djmrec.audio.ChannelLevel
import com.audiopro.djmrec.audio.RecordingState
import com.audiopro.djmrec.audio.StereoLevels
import com.audiopro.djmrec.audio.TrackWaveformHistory
import com.audiopro.djmrec.ui.components.SlidingSheet
import com.audiopro.djmrec.ui.components.StereoVuMeter
import com.audiopro.djmrec.ui.components.TimelineRuler
import com.audiopro.djmrec.ui.components.TimelineWaveform
import com.audiopro.djmrec.ui.components.TrackMeter
import com.audiopro.djmrec.ui.theme.AccentAmber
import com.audiopro.djmrec.ui.theme.AccentRed
import com.audiopro.djmrec.ui.theme.BackgroundDark
import com.audiopro.djmrec.ui.theme.DjmRecMotion
import com.audiopro.djmrec.ui.theme.OutlineSubtle
import com.audiopro.djmrec.ui.theme.SurfaceVariantDark
import com.audiopro.djmrec.ui.theme.TextPrimary
import com.audiopro.djmrec.ui.theme.TextSecondary
import com.audiopro.djmrec.ui.theme.rememberReducedMotion
import java.util.Locale

private val TrackHeaderWidth = 164.dp
// Compact rows put the arm button beside the title, so their (wide, landscape) header grows.
private val TrackHeaderWidthCompact = 184.dp
private val TrackRowHeight = 88.dp
private val TrackRowHeightCompact = 64.dp
private val floorLevels = ChannelLevel(-60f, -60f, false).let { StereoLevels(it, it) }

/**
 * Advanced mode: every input pair of the device as a track lane with its own arm button,
 * gain and live 3-band waveform, with the master (the set itself) pinned on top.
 */
@Composable
fun MultitrackPanel(viewModel: MainViewModel, onOpenSetup: () -> Unit, modifier: Modifier = Modifier) {
    val tracks by viewModel.multitrackTracks.collectAsState()
    val levels by viewModel.trackLevels.collectAsState()
    val masterLevels by viewModel.levels.collectAsState()
    val state by viewModel.recordingState.collectAsState()
    val saving by viewModel.saving.collectAsState()
    val elapsed by viewModel.elapsedMillis.collectAsState()
    val active by viewModel.multitrackActive.collectAsState()
    val masterGain by viewModel.recordingGainDb.collectAsState()
    val failed by viewModel.failedTracks.collectAsState()
    val heard by viewModel.heardTracks.collectAsState()
    val secondsLeft by viewModel.secondsLeft.collectAsState()
    val revision = viewModel.timelineRevision.collectAsState()
    val recording = state is RecordingState.Recording || state is RecordingState.Paused
    val locked = saving || recording

    DisposableEffect(Unit) {
        viewModel.setMultitrackVisible(true)
        viewModel.setWaveformVisible(true)
        onDispose {
            viewModel.setMultitrackVisible(false)
            viewModel.setWaveformVisible(false)
        }
    }
    val timeline = viewModel.multitrackTimeline
    MultitrackContent(
        tracks = tracks,
        trackLevels = levels,
        masterLevels = masterLevels,
        historyFor = { if (it.isMaster) timeline.master else timeline.track(it.index) },
        noticeFor = { if (active) LaneNotice.of(it, failed, heard, elapsed.takeIf { recording }) else null },
        timeLeft = recordingTimeLeft(secondsLeft),
        revision = revision,
        spanMillis = timeline.master.capacity * timeline.master.columnMillis,
        elapsedMillis = elapsed,
        recording = recording,
        locked = locked,
        active = active,
        masterGainDb = masterGain,
        onArm = viewModel::setTrackArmed,
        onSource = viewModel::setTrackSource,
        onGain = viewModel::setTrackGainDb,
        onOpenSetup = onOpenSetup,
        modifier = modifier
    )
}

/** Stateless multitrack view: everything it shows comes in as parameters. */
@Composable
fun MultitrackContent(
    tracks: List<MultitrackTrack>,
    trackLevels: List<StereoLevels>,
    masterLevels: StereoLevels,
    historyFor: (MultitrackTrack) -> TrackWaveformHistory,
    noticeFor: (MultitrackTrack) -> LaneNotice?,
    timeLeft: String?,
    revision: State<Long>,
    spanMillis: Double,
    elapsedMillis: Long,
    recording: Boolean,
    locked: Boolean,
    active: Boolean,
    masterGainDb: Int,
    onArm: (track: Int, armed: Boolean) -> Unit,
    onSource: (track: Int, source: Int) -> Unit,
    onGain: (track: Int, gainDb: Float, persist: Boolean) -> Unit,
    onOpenSetup: () -> Unit,
    modifier: Modifier = Modifier
) {
    var sheetTrack by rememberSaveable { mutableStateOf<Int?>(null) }
    if (tracks.isEmpty()) {
        Box(modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            Text(
                stringResource(R.string.multitrack_single_pair),
                style = MaterialTheme.typography.bodyMedium, color = TextSecondary
            )
        }
        return
    }

    // Master first, then the other pairs in USB order.
    val ordered = remember(tracks) { tracks.sortedByDescending { it.isMaster } }
    val armedCount = tracks.count { it.armed && !it.isMaster }
    val reducedMotion = rememberReducedMotion()
    BoxWithConstraints(modifier) {
        // Short panels (landscape phones) switch to one-line rows so more lanes stay visible.
        val compact = maxHeight < 420.dp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.width(if (compact) TrackHeaderWidthCompact else TrackHeaderWidth).padding(start = 8.dp)) {
                    // Landscape has no status line below the lanes, so the time left shows here.
                    Text(timeLeft?.takeIf { compact } ?: stringResource(R.string.multitrack_tracks), style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold, color = TextSecondary, maxLines = 1)
                    AnimatedContent(active, transitionSpec = { DjmRecMotion.fadeTransform(reducedMotion) }, label = "armedCount") { open ->
                        Text(if (open) pluralStringResource(R.plurals.multitrack_armed, armedCount, armedCount) else stringResource(R.string.multitrack_starting),
                            style = MaterialTheme.typography.labelSmall, color = TextSecondary, maxLines = 1)
                    }
                }
                TimelineRuler(
                    spanMillis = spanMillis,
                    elapsedMillis = elapsedMillis,
                    recording = recording,
                    modifier = Modifier.weight(1f).fillMaxHeight().padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            HorizontalDivider(color = OutlineSubtle)
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                items(ordered, key = { it.index }) { track ->
                    TrackRow(
                        track = track,
                        levels = if (track.isMaster) masterLevels else trackLevels.getOrNull(track.index) ?: floorLevels,
                        history = historyFor(track),
                        notice = noticeFor(track),
                        reducedMotion = reducedMotion,
                        revision = revision,
                        masterGainDb = masterGainDb,
                        recording = recording,
                        locked = locked,
                        compact = compact,
                        onArm = { onArm(track.index, it) },
                        onSource = { onSource(track.index, it) },
                        onOpenTrack = { if (track.isMaster) onOpenSetup() else sheetTrack = track.index }
                    )
                    HorizontalDivider(color = OutlineSubtle)
                }
            }
        }
    }

    val sheetFor = sheetTrack?.let { index -> tracks.firstOrNull { it.index == index && !it.isMaster } }
    if (sheetFor != null) {
        TrackSheet(
            track = sheetFor,
            levels = trackLevels.getOrNull(sheetFor.index) ?: floorLevels,
            enabled = !locked,
            onSource = { onSource(sheetFor.index, it) },
            onGain = { value, persist -> onGain(sheetFor.index, value, persist) },
            onDismiss = { sheetTrack = null }
        )
    }
}

@Composable
private fun TrackRow(
    track: MultitrackTrack,
    levels: StereoLevels,
    history: TrackWaveformHistory,
    notice: LaneNotice?,
    reducedMotion: Boolean,
    revision: State<Long>,
    masterGainDb: Int,
    recording: Boolean,
    locked: Boolean,
    compact: Boolean,
    onArm: (Boolean) -> Unit,
    onSource: (Int) -> Unit,
    onOpenTrack: () -> Unit
) {
    val number = track.index + 1
    val gainText = if (track.isMaster) formatGain(masterGainDb.toFloat(), decimals = false) else formatGain(track.gainDb)
    val gainDescription = if (track.isMaster) stringResource(R.string.multitrack_master_gain, gainText)
        else stringResource(R.string.multitrack_track_gain, number, gainText)
    val subtitle = translated(track.subtitle)
    val waveformDescription = stringResource(R.string.multitrack_waveform, number, subtitle)
    val peak = maxOf(levels.left.peakDb, levels.right.peakDb).toInt()
    val levelDescription = if (levels.left.isClipping || levels.right.isClipping) stringResource(R.string.multitrack_level_clipping, number, peak)
        else stringResource(R.string.multitrack_level, number, peak)
    Row(Modifier.fillMaxWidth().height(if (compact) TrackRowHeightCompact else TrackRowHeight)) {
        if (compact) {
            // One line: arm, then the title and gain; the header opens the track sheet.
            Row(
                Modifier.width(TrackHeaderWidthCompact).fillMaxHeight()
                    .background(SurfaceVariantDark.copy(alpha = 0.35f))
                    .clickable(enabled = track.isMaster || !locked, role = Role.Button,
                        onClickLabel = stringResource(if (track.isMaster) R.string.multitrack_open_setup else R.string.multitrack_track_settings)) { onOpenTrack() }
                    .padding(start = 2.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArmControl(track, number, recording, locked, onArm)
                Column(Modifier.weight(1f)) {
                    TrackTitle(track, number, showDropdown = false, enabled = !locked)
                    Text(gainText, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = TextSecondary, maxLines = 1,
                        modifier = Modifier.semantics { contentDescription = gainDescription })
                }
            }
        } else {
            Column(
                Modifier.width(TrackHeaderWidth).fillMaxHeight()
                    .background(SurfaceVariantDark.copy(alpha = 0.35f))
                    .padding(start = 4.dp, end = 4.dp, top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                SourceSelector(track, number, enabled = !locked, onSource = onSource)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ArmControl(track, number, recording, locked, onArm)
                    GainChip(text = gainText, description = gainDescription,
                        enabled = track.isMaster || !locked, onClick = onOpenTrack)
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 6.dp, vertical = if (compact) 4.dp else 6.dp)) {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                TimelineWaveform(
                    history = history,
                    revision = revision,
                    dimmed = !track.armed && !track.isMaster || notice == LaneNotice.NOT_RECORDING,
                    recording = recording,
                    modifier = Modifier.fillMaxSize().semantics {
                        contentDescription = waveformDescription
                    }
                )
                Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    LaneLabel(subtitle, TextSecondary, Modifier.weight(1f, fill = false))
                    AnimatedContent(notice, transitionSpec = { DjmRecMotion.fadeTransform(reducedMotion) }, label = "laneNotice") { shown ->
                        if (shown != null) LaneLabel(stringResource(shown.text),
                            if (shown == LaneNotice.NOT_RECORDING) AccentAmber else TextPrimary,
                            if (shown == LaneNotice.NOT_RECORDING) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            TrackMeter(levels, Modifier.fillMaxWidth().height(if (compact) 6.dp else 8.dp).semantics {
                contentDescription = levelDescription
            })
        }
    }
}

/** Small text on top of a lane's waveform. */
@Composable
private fun LaneLabel(text: String, color: Color, modifier: Modifier) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = modifier.background(BackgroundDark.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
            .padding(horizontal = 4.dp, vertical = 1.dp))
}

/**
 * Arm toggle for a track. The master is always recorded; its badge toggles a raw copy, the
 * pair as it arrives (0 dB, no limiter) saved as a track next to the set.
 */
@Composable
private fun ArmControl(track: MultitrackTrack, number: Int, recording: Boolean, locked: Boolean, onArm: (Boolean) -> Unit) {
    if (track.isMaster) {
        val rawDescription = stringResource(R.string.multitrack_raw)
        val rawState = stringResource(if (track.armed) R.string.multitrack_on else R.string.multitrack_off)
        Box(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 2.dp)
                .toggleable(value = track.armed, enabled = !locked, role = Role.Switch, onValueChange = onArm)
                .semantics {
                    contentDescription = rawDescription
                    stateDescription = rawState
                },
            contentAlignment = Alignment.Center
        ) {
            Surface(shape = RoundedCornerShape(6.dp), color = AccentRed.copy(alpha = if (track.armed) 0.32f else 0.16f)) {
                Text(stringResource(if (track.armed) R.string.multitrack_master_raw else R.string.multitrack_master), style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold, color = AccentRed, maxLines = 1, softWrap = false,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp))
            }
        }
        return
    }
    val armDescription = stringResource(R.string.multitrack_record_track, number, translated(track.title))
    val armState = stringResource(if (track.armed) R.string.multitrack_armed_state else R.string.multitrack_not_armed)
    IconToggleButton(
        checked = track.armed,
        onCheckedChange = onArm,
        enabled = !locked,
        modifier = Modifier.semantics {
            contentDescription = armDescription
            stateDescription = armState
        }
    ) {
        Crossfade(track.armed, animationSpec = tween(DjmRecMotion.FAST), label = "arm") { armed ->
            Icon(
                if (armed) Icons.Default.FiberManualRecord else Icons.Default.RadioButtonUnchecked,
                contentDescription = null,
                tint = when {
                    !armed -> TextSecondary
                    locked && !recording -> AccentRed.copy(alpha = 0.5f)
                    else -> AccentRed
                }
            )
        }
    }
}

@Composable
private fun TrackTitle(track: MultitrackTrack, number: Int, showDropdown: Boolean, enabled: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$number", style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
            color = TextSecondary, modifier = Modifier.width(16.dp))
        Text(translated(track.title), style = MaterialTheme.typography.titleSmall, color = TextPrimary,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (track.routingError != null) {
            Icon(Icons.Default.WarningAmber, stringResource(R.string.multitrack_routing_problem), Modifier.padding(start = 2.dp).size(16.dp), tint = AccentAmber)
        }
        if (showDropdown && track.sourceOptions.isNotEmpty()) {
            Icon(Icons.Default.ArrowDropDown, null, Modifier.size(20.dp),
                tint = if (enabled) TextSecondary else TextSecondary.copy(alpha = 0.4f))
        }
    }
}

/** Track number and source; a dropdown when the mixer lets the app route this pair. */
@Composable
private fun SourceSelector(track: MultitrackTrack, number: Int, enabled: Boolean, onSource: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val routable = track.sourceOptions.isNotEmpty()
    Box {
        Box(
            Modifier.fillMaxWidth().heightIn(min = 32.dp)
                .clickable(enabled = routable && enabled, role = Role.Button, onClickLabel = stringResource(R.string.multitrack_change_source)) { expanded = true }
                .padding(start = 4.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            TrackTitle(track, number, showDropdown = true, enabled = enabled)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            track.routingError?.let { error ->
                Text(translated(error), style = MaterialTheme.typography.bodySmall, color = AccentAmber,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).width(240.dp))
            }
            track.sourceOptions.forEach { option ->
                val selected = option.code == track.selectedSource
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(option.label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                            Text(option.detail, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                    },
                    leadingIcon = {
                        if (selected) Icon(Icons.Default.Check, stringResource(R.string.multitrack_selected)) else Spacer(Modifier.size(24.dp))
                    },
                    onClick = {
                        expanded = false
                        if (!selected) onSource(option.code)
                    }
                )
            }
        }
    }
}

@Composable
private fun GainChip(text: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        color = SurfaceVariantDark,
        modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = description }
    ) {
        Box(Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
            Text(text, style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                color = if (enabled) TextPrimary else TextSecondary, maxLines = 1)
        }
    }
}

/** Source (when routable) and gain for one track, with its live meter. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrackSheet(
    track: MultitrackTrack,
    levels: StereoLevels,
    enabled: Boolean,
    onSource: (Int) -> Unit,
    onGain: (Float, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var value by remember(track.index) { mutableFloatStateOf(track.gainDb) }
    SlidingSheet(onDismiss) { close ->
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.multitrack_track_title, track.index + 1), style = MaterialTheme.typography.headlineSmall)
            Text("${translated(track.title)} · ${track.channels.usbLabel}", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            if (!enabled) Text(stringResource(R.string.multitrack_locked), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            if (track.sourceOptions.isNotEmpty()) {
                Text(stringResource(R.string.multitrack_mixer_source), style = MaterialTheme.typography.titleSmall)
                track.routingError?.let { Text(translated(it), style = MaterialTheme.typography.bodySmall, color = AccentAmber) }
                Column(Modifier.selectableGroup()) {
                    track.sourceOptions.forEach { option ->
                        val selected = option.code == track.selectedSource
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .selectable(selected = selected, enabled = enabled, role = Role.RadioButton) {
                                    if (!selected) onSource(option.code)
                                },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = selected, onClick = null, enabled = enabled)
                            Column(Modifier.padding(start = 8.dp)) {
                                Text(option.label, style = MaterialTheme.typography.bodyMedium)
                                Text(option.detail, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            }
                        }
                    }
                }
                HorizontalDivider(color = OutlineSubtle)
            }
            Text(stringResource(R.string.multitrack_gain), style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatGain(value), style = MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.weight(1f))
                TextButton(onClick = { value = 0f; onGain(0f, true) }, enabled = enabled) { Text(stringResource(R.string.action_reset_gain)) }
            }
            val gainDescription = stringResource(R.string.multitrack_gain_description, track.index + 1)
            Slider(
                value = value,
                onValueChange = { value = it; onGain(it, false) },
                onValueChangeFinished = { onGain(value, true) },
                valueRange = -24f..12f,
                steps = 71,
                enabled = enabled,
                modifier = Modifier.semantics { contentDescription = gainDescription }
            )
            Text(stringResource(R.string.multitrack_gain_hint),
                style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            StereoVuMeter(levels)
            Button(onClick = close, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_done)) }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** "Room for 3 hr, 10 min" in the app language; null while unknown and in the last minute, which has its own warning. */
@Composable
internal fun recordingTimeLeft(seconds: Long?): String? {
    val minutes = (seconds ?: 0L) / 60
    if (minutes == 0L) return null
    val locale = LocalConfiguration.current.locales[0]
    val time = remember(minutes, locale) {
        val parts = listOf(Measure(minutes / 60, MeasureUnit.HOUR), Measure(minutes % 60, MeasureUnit.MINUTE))
        MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.SHORT)
            .formatMeasures(*parts.filter { it.number != 0L }.toTypedArray())
    }
    return stringResource(R.string.recorder_time_left, time)
}

private fun formatGain(db: Float, decimals: Boolean = true): String {
    val sign = if (db > 0f) "+" else ""
    return if (decimals) String.format(Locale.US, "%s%.1f dB", sign, db) else String.format(Locale.US, "%s%.0f dB", sign, db)
}
