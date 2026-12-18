package com.audiopro.djmrec.ui

import android.content.Context
import android.content.res.Resources
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.audiopro.djmrec.R
import com.audiopro.djmrec.editor.EditMath
import com.audiopro.djmrec.editor.EditorAnalysis
import com.audiopro.djmrec.editor.HopBands
import com.audiopro.djmrec.editor.MicAnalysis
import com.audiopro.djmrec.editor.MicEdit
import com.audiopro.djmrec.editor.MicEnvelope
import com.audiopro.djmrec.editor.SessionPlayer
import com.audiopro.djmrec.storage.LibraryTrack
import com.audiopro.djmrec.storage.MicMix
import com.audiopro.djmrec.storage.MicMixStore
import com.audiopro.djmrec.storage.MicSection
import com.audiopro.djmrec.storage.TrackMarker
import com.audiopro.djmrec.storage.TrackMarkerStore
import com.audiopro.djmrec.ui.components.rulerLabel
import com.audiopro.djmrec.ui.theme.AccentAmber
import com.audiopro.djmrec.ui.theme.AccentGreen
import com.audiopro.djmrec.ui.theme.BackgroundDark
import com.audiopro.djmrec.ui.theme.OutlineSubtle
import com.audiopro.djmrec.ui.theme.SurfaceDark
import com.audiopro.djmrec.ui.theme.SurfaceVariantDark
import com.audiopro.djmrec.ui.theme.TextPrimary
import com.audiopro.djmrec.ui.theme.TrackColors
import com.audiopro.djmrec.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** One row of the session: the set, a recorded track or the phone mic, and how it is heard while editing. */
@Stable
internal class Lane(
    val kind: Kind,
    val name: String,
    /** Short label drawn on the lane. */
    val tag: String,
    val color: Color,
    /** The mic's peak per 100 ms hop. */
    val hopPeaks: FloatArray?,
    /** The set's or a track's 3-band waveform (low, mid, high, 0-255, per [HopBands.HOP_MILLIS] hop). */
    val bands: ByteArray?,
    val track: LibraryTrack?,
    muted: Boolean
) {
    enum class Kind { SET, TRACK, MIC }

    var muted by mutableStateOf(muted)
    var solo by mutableStateOf(false)
    /** Listening level only; the export never uses it. */
    var levelDb by mutableFloatStateOf(0f)
}

/** The editor session's state. It lives as long as the editor's analysis, so the mic edits survive a recreated screen. */
@Stable
internal class SessionModel(val analysis: EditorAnalysis, setName: String, setTag: String, micName: String, micTag: String) {
    val mic: MicAnalysis? = analysis.mic
    val durationMillis = analysis.durationMillis.coerceAtLeast(1L)
    var edit by mutableStateOf(MicEdit(mic?.mix ?: MicMix()).select(0))
    /** Read it in draw lambdas or derived state only, so playback does not recompose the screen. */
    val playhead = mutableLongStateOf(mic?.mix?.sections?.firstOrNull()?.startMillis ?: 0L)
    var windowMillis by mutableLongStateOf(min(ONE_MINUTE, durationMillis))
        private set
    /** Where "Start mic section here" was tapped, until the section is ended or cancelled. */
    var openStart by mutableStateOf<Long?>(null)
    var alignFailed by mutableStateOf(mic != null && mic.mix.offsetMicros == null)
    /** Gain per millisecond of the set, for drawing the mic lane as it will sound. */
    val envelope by derivedStateOf { MicEnvelope(edit.sections, 1000) }
    val wholeSet: Boolean get() = windowMillis >= durationMillis
    /** Times show tenths while the edge steps are under a second, so a step is always visible. */
    val tenths: Boolean get() = stepMillis(windowMillis) < 1000
    @Volatile private var saved: MicMix? = mic?.mix

    /** The set, every readable track (they are already in the set, so they start muted), then the mic. */
    val lanes: List<Lane> = buildList {
        add(Lane(Lane.Kind.SET, setName, setTag, AccentGreen, null, analysis.hopBands, null, muted = false))
        analysis.tracks.filter { it.hopBands != null }.forEachIndexed { index, track ->
            add(Lane(Lane.Kind.TRACK, track.track.title, track.track.title, TrackColors[index % TrackColors.size],
                null, track.hopBands, track.track, muted = true))
        }
        mic?.let { add(Lane(Lane.Kind.MIC, micName, micTag, AccentAmber, it.hopPeaks, null, it.track, muted = false)) }
    }
    val unreadable: List<LibraryTrack> = analysis.tracks.filter { it.hopBands == null }.map { it.track }
    private val soloing by derivedStateOf { lanes.any { it.solo } }

    fun heard(lane: Lane): Boolean = if (soloing) lane.solo else !lane.muted

    /** Listening gains in [SessionPlayer]'s order: the set, the tracks, then the mic (silent without one). */
    val gains by derivedStateOf {
        val heard = lanes.map { if (heard(it)) EditMath.dbToLinear(it.levelDb.toDouble()) else 0.0 }
        (if (mic == null) heard + 0.0 else heard).toDoubleArray()
    }

    fun zoomTo(millis: Long) {
        windowMillis = millis.coerceIn(min(TEN_SECONDS, durationMillis), durationMillis)
    }

    /** Writes the mix if it changed since the last save; safe from any thread. */
    fun save(context: Context) {
        val mic = mic ?: return
        val mix = edit.mix
        mic.mix = mix
        if (mix == saved) return
        runCatching { MicMixStore.write(context, analysis.recording.uri, mix) }
            .onSuccess { saved = mix }
            .onFailure { Log.w("SessionEditor", "Could not save the mic sections", it) }
    }

    companion object {
        const val TEN_SECONDS = 10_000L
        const val ONE_MINUTE = 60_000L
    }
}

/** Saves the mic edits shortly after each change, and when the editor closes. */
@Composable
internal fun MicAutosave(model: SessionModel) {
    val context = LocalContext.current.applicationContext
    val mix = model.edit.mix
    LaunchedEffect(mix) {
        delay(400)
        withContext(Dispatchers.IO) { model.save(context) }
    }
    DisposableEffect(model) { onDispose { model.save(context) } }
}

/** Zoom presets: the whole set, then fixed windows. */
private val ZoomPresets = listOf(
    Triple(null, R.string.mic_editor_zoom_set, R.string.mic_editor_zoom_set_description),
    Triple(600_000L, R.string.mic_editor_zoom_10m, R.string.mic_editor_zoom_10m_description),
    Triple(60_000L, R.string.mic_editor_zoom_1m, R.string.mic_editor_zoom_1m_description),
    Triple(10_000L, R.string.mic_editor_zoom_10s, R.string.mic_editor_zoom_10s_description)
)

// Height of the fixed header around the timeline, and the least room it must leave to scroll below it.
private val HeaderChrome = 280.dp
private val MinScroll = 180.dp

/**
 * The editor session on one screen: the timeline (one lane per track) and transport stay at the
 * top while [trim], the mic section, the track cards and [settings] scroll below; on a short
 * screen everything scrolls. Plays the session from any point; [trim] gets a way to listen from a
 * position, [bottomBar] one to pause before exporting. The timeline's trim flags call [onTrim].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SessionEditor(
    model: SessionModel,
    trimStart: Long,
    trimEnd: Long,
    onTrim: (start: Boolean, millis: Long) -> Unit,
    bottomBar: @Composable (pause: () -> Unit) -> Unit,
    trim: @Composable (listen: (Long) -> Unit) -> Unit,
    settings: @Composable () -> Unit
) {
    val context = LocalContext.current.applicationContext
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val player = remember(model) {
        SessionPlayer(context, model.analysis.recording, model.lanes.filter { it.kind == Lane.Kind.TRACK }.mapNotNull { it.track },
            model.mic?.track, model.analysis.sampleRate)
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player) { snapshotFlow { model.edit.mix }.collect { player.update(it) } }
    LaunchedEffect(player) { snapshotFlow { model.gains }.collect { player.setGains(it) } }
    var playing by remember { mutableStateOf(false) }
    LaunchedEffect(playing) {
        while (playing) {
            withFrameMillis { }
            model.playhead.longValue = player.positionMillis().coerceAtMost(model.durationMillis)
            if (!player.playing) playing = false
        }
    }
    // A change other than delete, split or join ends the chance to undo.
    LaunchedEffect(model) { snapshotFlow { model.edit.undo == null }.collect { if (it) snackbar.currentSnackbarData?.dismiss() } }
    val markers by produceState(emptyList<TrackMarker>(), model) {
        value = withContext(Dispatchers.IO) { TrackMarkerStore.read(context, model.analysis.recording.uri) }
    }
    var listOpen by rememberSaveable { mutableStateOf(false) }
    var alignOpen by rememberSaveable { mutableStateOf(false) }
    var resumeAfterScrub by remember { mutableStateOf(false) }

    fun seek(millis: Long) {
        val to = millis.coerceIn(0L, model.durationMillis)
        model.playhead.longValue = to
        if (playing) player.play(to)
    }
    fun togglePlay() {
        if (playing) {
            player.pause()
            model.playhead.longValue = player.positionMillis()
            playing = false
        } else {
            if (model.playhead.longValue >= model.durationMillis) model.playhead.longValue = 0
            player.play(model.playhead.longValue)
            playing = true
        }
    }
    fun listen(from: Long) {
        seek(from)
        if (!playing) togglePlay()
    }
    fun pause() {
        if (playing) togglePlay()
    }
    fun scrub(started: Boolean) {
        if (started) {
            resumeAfterScrub = playing
            if (playing) togglePlay()
        } else if (resumeAfterScrub) {
            resumeAfterScrub = false
            togglePlay()
        }
    }
    fun jumpTo(index: Int) {
        model.edit = model.edit.select(index)
        seek(model.edit.sections[index].startMillis)
        if (model.wholeSet) model.zoomTo(SessionModel.ONE_MINUTE)
    }
    fun commit(next: MicEdit, @StringRes message: Int?) {
        model.edit = next
        if (message == null) return
        val text = resources.getString(message)
        val undo = resources.getString(R.string.mic_editor_undo)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showSnackbar(text, undo, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                model.edit = model.edit.undone()
            }
        }
    }
    fun align() {
        val offset = model.mic?.autoOffsetMicros
        model.alignFailed = offset == null
        if (offset != null) model.edit = model.edit.withOffset(offset)
    }

    // Wide screens (landscape, tablets) put the zoom chips beside the time, saving a row of height.
    val header: @Composable (wide: Boolean) -> Unit = { wide ->
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(shape = RoundedCornerShape(20.dp), color = SurfaceDark) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PlayheadText(model, Modifier.weight(1f))
                        if (wide) ZoomChips(model)
                        if (model.mic != null) SectionsButton(model) { listOpen = true }
                    }
                    SessionMinimap(model, ::seek, ::scrub)
                    if (!wide) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { ZoomChips(model) }
                    SessionTimeline(model, markers, trimStart, trimEnd, onTrim, ::seek, ::scrub)
                }
            }
            Transport(
                playing = playing,
                hasSections = model.edit.sections.isNotEmpty(),
                onPrevious = { model.edit.previousIndex(model.playhead.longValue)?.let(::jumpTo) },
                onBack = { seek(model.playhead.longValue - 10_000) },
                onPlay = ::togglePlay,
                onForward = { seek(model.playhead.longValue + 10_000) },
                onNext = { model.edit.nextIndex(model.playhead.longValue)?.let(::jumpTo) }
            )
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val timeline = remember(model) { rowsOf(model.lanes).height }
        // About what the time, four zoom chips and the sections button need on one row.
        val wide = maxWidth >= 720.dp
        // Room for the export bar (about 96 dp) is left out of what may scroll; a wide header has no chip row.
        val pinned = maxHeight - 96.dp - HeaderChrome + (if (wide) 56.dp else 0.dp) - timeline >= MinScroll
        Column(Modifier.fillMaxSize()) {
            if (pinned) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)) { header(wide) }
                HorizontalDivider(color = OutlineSubtle)
            }
            Box(Modifier.weight(1f)) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (!pinned) header(wide)
                    // Trimming is the job every set has, so it comes first.
                    trim(::listen)
                    if (model.mic != null) {
                        PunchButton(model) {
                            val open = model.openStart ?: return@PunchButton
                            model.openStart = null
                            model.edit.add(open, model.playhead.longValue, model.durationMillis)?.let { (next, joined) ->
                                commit(next, if (joined) R.string.mic_editor_joined else null)
                            }
                        }
                        SectionPanel(
                            model = model,
                            onDelete = { model.edit.delete()?.let { commit(it, R.string.mic_editor_deleted) } },
                            onSplit = { model.edit.split(model.playhead.longValue)?.let { commit(it, R.string.mic_editor_split_done) } },
                            onPlaySection = { section -> listen(max(0L, section.startMillis - 3_000)) }
                        )
                    }
                    TrackCards(model, alignOpen, onToggleAlign = { alignOpen = !alignOpen }, onAlign = ::align)
                    settings()
                    Spacer(Modifier.height(24.dp))
                }
                SnackbarHost(snackbar, Modifier.fillMaxWidth().align(Alignment.BottomCenter))
            }
            bottomBar(::pause)
        }
    }
    if (listOpen) SectionsSheet(model, markers, onDismiss = { listOpen = false }) { index ->
        listOpen = false
        jumpTo(index)
    }
}

/** One card per track: mute, solo and a listening level; the mic's card also holds its line-up. */
@Composable
private fun TrackCards(model: SessionModel, alignOpen: Boolean, onToggleAlign: () -> Unit, onAlign: () -> Unit) {
    // The set alone has nothing to mute or solo against.
    val lanes = model.lanes.takeIf { it.size > 1 }.orEmpty()
    if (lanes.isEmpty() && model.unreadable.isEmpty() && !model.analysis.micUnreadable) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.session_tracks_title), style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 4.dp))
        lanes.forEach { lane ->
            TrackCard(model, lane) {
                if (lane.kind == Lane.Kind.MIC) {
                    AlignChip(model, alignOpen, onToggleAlign)
                    if (alignOpen) AlignPanel(model, onAlign)
                }
            }
        }
        model.unreadable.forEach { track ->
            Surface(shape = RoundedCornerShape(16.dp), color = SurfaceDark) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(track.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.session_track_unreadable), style = MaterialTheme.typography.bodySmall,
                        color = AccentAmber)
                }
            }
        }
        if (model.analysis.micUnreadable) {
            Text(stringResource(R.string.mic_editor_unreadable), style = MaterialTheme.typography.bodySmall, color = AccentAmber,
                modifier = Modifier.padding(horizontal = 4.dp))
        }
        if (lanes.isNotEmpty()) {
            val hint = if (lanes.any { it.kind == Lane.Kind.TRACK }) R.string.session_tracks_muted_hint else R.string.session_tracks_hint
            Text(stringResource(hint), style = MaterialTheme.typography.bodySmall, color = TextSecondary,
                modifier = Modifier.padding(horizontal = 4.dp))
        }
    }
}

@Composable
private fun TrackCard(model: SessionModel, lane: Lane, extra: @Composable () -> Unit) {
    val heard = model.heard(lane)
    val level = stringResource(R.string.mic_editor_db, dbText(lane.levelDb))
    val levelDescription = stringResource(R.string.session_level_description, lane.name)
    Surface(shape = RoundedCornerShape(16.dp), color = SurfaceDark) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 4.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(10.dp).background(if (heard) lane.color else TextSecondary, CircleShape))
                Text(lane.name, style = MaterialTheme.typography.titleSmall, color = if (heard) TextPrimary else TextSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                ToggleChip(stringResource(R.string.session_mute), stringResource(R.string.session_mute_description, lane.name),
                    lane.muted) { lane.muted = it }
                ToggleChip(stringResource(R.string.session_solo), stringResource(R.string.session_solo_description, lane.name),
                    lane.solo) { lane.solo = it }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.AutoMirrored.Filled.VolumeUp, null, Modifier.size(18.dp), tint = TextSecondary)
                Slider(
                    value = lane.levelDb,
                    onValueChange = { lane.levelDb = it.roundToInt().toFloat() },
                    valueRange = MIN_LISTEN_DB..MAX_LISTEN_DB,
                    colors = (if (heard) lane.color else lane.color.copy(alpha = 0.4f)).let { tint ->
                        SliderDefaults.colors(thumbColor = tint, activeTrackColor = tint, inactiveTrackColor = lane.color.copy(alpha = 0.24f))
                    },
                    modifier = Modifier.weight(1f).semantics {
                        contentDescription = levelDescription
                        stateDescription = level
                    }
                )
                Text(level, style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace,
                    textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 56.dp))
            }
            extra()
        }
    }
}

/** Mute or solo: a chip whose label is the DAW letter and whose description names the track. */
@Composable
private fun ToggleChip(label: String, description: String, on: Boolean, onChange: (Boolean) -> Unit) {
    FilterChip(selected = on, onClick = { onChange(!on) },
        label = { Text(label, Modifier.semantics { contentDescription = description }, fontWeight = FontWeight.Bold) })
}

private const val MIN_LISTEN_DB = -24f
private const val MAX_LISTEN_DB = 6f

/** "1:12:42 / 2:47:12"; tenths when zoomed in. Only this text recomposes as the playhead moves. */
@Composable
private fun PlayheadText(model: SessionModel, modifier: Modifier) {
    val position by remember(model) {
        derivedStateOf { clockText(model.playhead.longValue, tenths = model.tenths) }
    }
    val full = stringResource(R.string.mic_editor_position, position, clockText(model.durationMillis))
    val start = full.indexOf(position)
    Text(
        buildAnnotatedString {
            append(full)
            // Everything but the playhead reads secondary.
            if (start >= 0) {
                addStyle(SpanStyle(color = TextSecondary), 0, start)
                addStyle(SpanStyle(color = TextSecondary), start + position.length, full.length)
            }
        },
        style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace, modifier = modifier
    )
}

@Composable
private fun SectionsButton(model: SessionModel, onOpen: () -> Unit) {
    val count = model.edit.sections.size
    val showList = stringResource(R.string.mic_editor_show_list)
    OutlinedButton(
        onClick = onOpen,
        border = BorderStroke(1.dp, AccentAmber.copy(alpha = 0.55f)),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentAmber),
        contentPadding = PaddingValues(horizontal = 12.dp),
        modifier = Modifier.heightIn(min = 48.dp).semantics { onClick(label = showList) { onOpen(); true } }
    ) {
        Text(pluralStringResource(R.plurals.mic_editor_section_count, count, count))
        Icon(Icons.AutoMirrored.Filled.List, null, Modifier.padding(start = 6.dp).size(18.dp))
    }
}

@Composable
private fun ZoomChips(model: SessionModel) {
    // A window as long as the set would only repeat "Set".
    ZoomPresets.filter { (window) -> window == null || window < model.durationMillis }.forEach { (window, label, description) ->
        val text = stringResource(description)
        FilterChip(
            selected = if (window == null) model.wholeSet else !model.wholeSet && model.windowMillis == window,
            onClick = { model.zoomTo(window ?: model.durationMillis) },
            // On the label, so the description lands on the chip's own (merged) node rather than a wrapper.
            label = { Text(stringResource(label), Modifier.semantics { contentDescription = text }) }
        )
    }
}

@Composable
private fun AlignChip(model: SessionModel, open: Boolean, onClick: () -> Unit) {
    val offset = model.edit.mix.offsetMicros
    val text = when {
        offset == null -> stringResource(R.string.mic_editor_not_aligned)
        else -> stringResource(R.string.mic_editor_offset, offsetValue(offset))
    }
    val color = if (offset == null) AccentAmber else AccentGreen
    val description = stringResource(R.string.mic_editor_align_description, text)
    FilterChip(
        selected = open,
        onClick = onClick,
        label = { Text(text, fontFamily = if (offset != null) FontFamily.Monospace else null) },
        leadingIcon = {
            when {
                offset == null -> Icon(Icons.Default.WarningAmber, null, Modifier.size(18.dp), tint = color)
                else -> Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = color)
            }
        },
        colors = FilterChipDefaults.filterChipColors(labelColor = color, selectedLabelColor = color),
        modifier = Modifier.semantics { contentDescription = description }
    )
}

@Composable
private fun AlignPanel(model: SessionModel, onAuto: () -> Unit) {
    val offset = model.edit.mix.offsetMicros
    fun nudge(micros: Long) {
        model.edit = model.edit.withOffset((offset ?: 0L) + micros)
        model.alignFailed = false
    }
    Surface(shape = RoundedCornerShape(16.dp), color = SurfaceVariantDark) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(if (model.alignFailed) R.string.mic_editor_align_failed else R.string.mic_editor_align_hint),
                style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalIconButton(onClick = { nudge(-1_000) }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Remove, stringResource(R.string.mic_editor_mic_earlier))
                }
                Text(stringResource(R.string.mic_editor_offset, offsetValue(offset ?: 0L)), style = MaterialTheme.typography.labelLarge,
                    fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 64.dp))
                FilledTonalIconButton(onClick = { nudge(1_000) }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Add, stringResource(R.string.mic_editor_mic_later))
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onAuto, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.mic_editor_auto))
                }
            }
        }
    }
}

@Composable
private fun Transport(
    playing: Boolean,
    hasSections: Boolean,
    onPrevious: () -> Unit,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onForward: () -> Unit,
    onNext: () -> Unit
) {
    val back = stringResource(R.string.mic_editor_back_10_description)
    val forward = stringResource(R.string.mic_editor_forward_10_description)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        // Amber like the mic sections they jump between, so they don't read as previous/next track.
        if (hasSections) IconButton(onClick = onPrevious) {
            Icon(Icons.Default.SkipPrevious, stringResource(R.string.mic_editor_previous), tint = AccentAmber)
        }
        FilledTonalButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 12.dp),
            modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = back }) {
            Text(stringResource(R.string.mic_editor_back_10), fontFamily = FontFamily.Monospace)
        }
        FilledIconButton(onClick = onPlay, modifier = Modifier.size(56.dp)) {
            Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                stringResource(if (playing) R.string.mic_editor_pause else R.string.mic_editor_play))
        }
        FilledTonalButton(onClick = onForward, contentPadding = PaddingValues(horizontal = 12.dp),
            modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = forward }) {
            Text(stringResource(R.string.mic_editor_forward_10), fontFamily = FontFamily.Monospace)
        }
        if (hasSections) IconButton(onClick = onNext) {
            Icon(Icons.Default.SkipNext, stringResource(R.string.mic_editor_next), tint = AccentAmber)
        }
    }
}

/** "Start mic section here"; while one is open, "End mic section" with its length so far. */
@Composable
private fun PunchButton(model: SessionModel, onEnd: () -> Unit) {
    val open = model.openStart
    if (open == null) {
        OutlinedButton(
            onClick = { model.openStart = model.playhead.longValue },
            border = BorderStroke(1.5.dp, AccentAmber),
            colors = ButtonDefaults.outlinedButtonColors(containerColor = AccentAmber.copy(alpha = 0.08f), contentColor = AccentAmber),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        ) {
            Icon(Icons.Default.Mic, null, Modifier.size(20.dp))
            Text(" " + stringResource(R.string.mic_editor_start_section))
        }
    } else {
        val resources = LocalResources.current
        val length by remember(model, open) { derivedStateOf { resources.micDuration(abs(model.playhead.longValue - open)) } }
        Button(
            onClick = onEnd,
            colors = ButtonDefaults.buttonColors(containerColor = AccentAmber, contentColor = BackgroundDark),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        ) {
            Icon(Icons.Default.Mic, null, Modifier.size(20.dp))
            Text(" " + stringResource(R.string.mic_editor_end_section, length))
        }
    }
}

/** The selected section's controls; the open section's card; or what to do when nothing is selected. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SectionPanel(model: SessionModel, onDelete: () -> Unit, onSplit: () -> Unit, onPlaySection: (MicSection) -> Unit) {
    val open = model.openStart
    val edit = model.edit
    val section = edit.current
    val index = edit.selected
    when {
        open != null -> EditorSection(stringResource(R.string.mic_editor_adding)) {
            Text(stringResource(R.string.mic_editor_adding_hint, clockText(open)), style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary)
            TextButton(onClick = { model.openStart = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.action_cancel))
            }
        }
        section == null || index == null -> EditorSection(stringResource(R.string.mic_editor_empty_title)) {
            Text(stringResource(R.string.mic_editor_empty_hint), style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
        }
        else -> EditorSection(stringResource(R.string.mic_editor_section_title, index + 1, edit.sections.size)) {
            val resources = LocalResources.current
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.mic_editor_range, clockText(section.startMillis, model.tenths),
                    clockText(section.endMillis, model.tenths), resources.micDuration(section.endMillis - section.startMillis)),
                    style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace, color = TextSecondary,
                    modifier = Modifier.weight(1f))
                if (section.markedLive) MarkedLiveTag()
                IconButton(onClick = onDelete) {
                    Icon(Icons.Outlined.Delete, stringResource(R.string.mic_editor_delete), tint = TextSecondary)
                }
            }
            VolumeRow(section.gainDb) { model.edit = model.edit.withGain(it) }
            EdgeSteppers(model, section)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val canSplit by remember(model) { derivedStateOf { model.edit.canSplit(model.playhead.longValue) } }
                OutlinedButton(onClick = onSplit, enabled = canSplit, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.mic_editor_split))
                }
                val fade = secondsValue(section.fadeMillis)
                val fadeDescription = stringResource(R.string.mic_editor_fade_description,
                    stringResource(R.string.mic_editor_step_seconds, fade))
                AssistChip(
                    onClick = { model.edit = model.edit.cycleFade() },
                    label = { Text(stringResource(R.string.mic_editor_fade, stringResource(R.string.mic_editor_step_seconds, fade))) },
                    modifier = Modifier.semantics { contentDescription = fadeDescription }
                )
                FilledTonalButton(onClick = { onPlaySection(section) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp))
                    Text(" " + stringResource(R.string.mic_editor_play_section))
                }
            }
        }
    }
}

@Composable
private fun MarkedLiveTag() {
    Surface(shape = RoundedCornerShape(6.dp), color = AccentAmber.copy(alpha = 0.16f)) {
        Text(stringResource(R.string.mic_editor_marked_live), style = MaterialTheme.typography.labelMedium, color = AccentAmber,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp))
    }
}

/** Laid out like the editor's fade sliders; 1 dB steps, read out as "-6 dB" by TalkBack. */
@Composable
private fun VolumeRow(gainDb: Float, onChange: (Float) -> Unit) {
    val value = stringResource(R.string.mic_editor_db, dbText(gainDb))
    val description = stringResource(R.string.mic_editor_volume_description)
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.mic_editor_volume), style = MaterialTheme.typography.bodyMedium)
            Text(value, style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace)
        }
        Slider(
            value = gainDb,
            onValueChange = { onChange(it.roundToInt().toFloat()) },
            valueRange = MicEdit.MIN_GAIN_DB..MicEdit.MAX_GAIN_DB,
            steps = (MicEdit.MAX_GAIN_DB - MicEdit.MIN_GAIN_DB).toInt() - 1,
            colors = SliderDefaults.colors(thumbColor = AccentAmber, activeTrackColor = AccentAmber,
                inactiveTrackColor = AccentAmber.copy(alpha = 0.24f),
                activeTickColor = BackgroundDark.copy(alpha = 0.4f), inactiveTickColor = AccentAmber.copy(alpha = 0.5f)),
            modifier = Modifier.semantics {
                contentDescription = description
                stateDescription = value
            }
        )
    }
}

/** Tap alternative to dragging the edges: steps of 10 s down to 0.1 s, following the zoom. */
@Composable
private fun EdgeSteppers(model: SessionModel, section: MicSection) {
    val step by remember(model) { derivedStateOf { stepMillis(model.windowMillis) } }
    val amount = stringResource(R.string.mic_editor_step_seconds, secondsValue(step))
    fun move(start: Boolean, delta: Long) {
        val from = if (start) section.startMillis else section.endMillis
        model.edit = model.edit.moveEdge(start, from + delta, model.durationMillis)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
        Column {
            Text(stringResource(R.string.mic_editor_start), style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                StepButton(Icons.Default.ChevronLeft, stringResource(R.string.mic_editor_start_earlier, amount)) { move(true, -step) }
                StepButton(Icons.Default.ChevronRight, stringResource(R.string.mic_editor_start_later, amount)) { move(true, step) }
            }
        }
        Text(stringResource(R.string.mic_editor_step, amount), style = MaterialTheme.typography.labelSmall, color = TextSecondary,
            modifier = Modifier.padding(bottom = 16.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(stringResource(R.string.mic_editor_end), style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                StepButton(Icons.Default.ChevronLeft, stringResource(R.string.mic_editor_end_earlier, amount)) { move(false, -step) }
                StepButton(Icons.Default.ChevronRight, stringResource(R.string.mic_editor_end_later, amount)) { move(false, step) }
            }
        }
    }
}

@Composable
private fun StepButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    FilledTonalIconButton(onClick = onClick, modifier = Modifier.size(48.dp)) { Icon(icon, description) }
}

/** Every mic section of the set; tapping one jumps there. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SectionsSheet(model: SessionModel, markers: List<TrackMarker>, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val resources = LocalResources.current
    val edit = model.edit
    val total = edit.sections.sumOf { it.endMillis - it.startMillis }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.mic_editor_list_title), style = MaterialTheme.typography.headlineSmall)
                Text(pluralStringResource(R.plurals.mic_editor_list_summary, edit.sections.size, edit.sections.size,
                    resources.micDuration(total)), style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            }
            IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, stringResource(R.string.mic_editor_close_list)) }
        }
        LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(edit.sections) { index, section ->
                val selected = index == edit.selected
                val track = markers.count { it.positionMillis <= section.startMillis }
                val meta = listOfNotNull(
                    resources.micDuration(section.endMillis - section.startMillis),
                    if (track > 0) stringResource(R.string.mic_editor_during_track, track) else null,
                    if (section.markedLive) stringResource(R.string.mic_editor_marked_live_meta) else null
                ).joinToString(" · ")
                Surface(
                    onClick = { onPick(index) },
                    shape = RoundedCornerShape(16.dp),
                    color = if (selected) AccentAmber.copy(alpha = 0.12f) else BackgroundDark,
                    border = if (selected) BorderStroke(1.5.dp, AccentAmber) else null
                ) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(28.dp).background(if (selected) AccentAmber else SurfaceVariantDark, CircleShape),
                            contentAlignment = Alignment.Center) {
                            Text("${index + 1}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                                color = if (selected) BackgroundDark else MaterialTheme.colorScheme.onSurface)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.mic_editor_span, clockText(section.startMillis), clockText(section.endMillis)),
                                style = MaterialTheme.typography.bodyLarge, fontFamily = FontFamily.Monospace)
                            Text(meta, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                        Text(stringResource(R.string.mic_editor_db, dbText(section.gainDb)), style = MaterialTheme.typography.labelLarge,
                            fontFamily = FontFamily.Monospace, color = AccentAmber)
                    }
                }
            }
        }
    }
}

/** "1:12:42", or "12:42" under an hour (the timeline ruler's style), with tenths when asked. */
internal fun clockText(millis: Long, tenths: Boolean = false): String {
    val value = millis.coerceAtLeast(0)
    val base = rulerLabel(value / 1000)
    return if (tenths) "$base.${value / 100 % 10}" else base
}

/** "34 s" or "1 min 10 s". */
internal fun Resources.micDuration(millis: Long): String {
    val seconds = (millis + 500) / 1000
    return if (seconds < 60) getString(R.string.mic_editor_seconds, seconds.toInt())
        else getString(R.string.mic_editor_minutes_seconds, (seconds / 60).toInt(), (seconds % 60).toInt())
}

/** Signed whole decibels, "-6", "0" or "+3", as the app writes gains. */
internal fun dbText(gainDb: Float): String = gainDb.roundToInt().let { if (it > 0) "+$it" else "$it" }

/** Signed whole milliseconds of a mic offset, "+38". */
private fun offsetValue(micros: Long): String = (micros / 1000.0).roundToInt().let { if (it >= 0) "+$it" else "$it" }

/** "10", "0.5": seconds without a trailing ".0". */
private fun secondsValue(millis: Long): String =
    if (millis % 1000 == 0L) "${millis / 1000}" else String.format(Locale.US, "%.1f", millis / 1000.0)

/** Edge step for the timeline window: 10 s for the whole set down to 0.1 s at 10 s. */
internal fun stepMillis(windowMillis: Long): Long = when {
    windowMillis > 600_000 -> 10_000
    windowMillis > 60_000 -> 1_000
    windowMillis > 10_000 -> 500
    else -> 100
}
