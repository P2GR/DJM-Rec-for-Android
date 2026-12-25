package com.audiopro.djmrec.ui

import android.content.Context
import android.content.res.Resources
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.audiopro.djmrec.R
import com.audiopro.djmrec.editor.EditMath
import com.audiopro.djmrec.editor.EditorAnalysis
import com.audiopro.djmrec.editor.HopBands
import com.audiopro.djmrec.editor.MicAnalysis
import com.audiopro.djmrec.editor.MicEdit
import com.audiopro.djmrec.editor.MicEnvelope
import com.audiopro.djmrec.editor.SessionPlayer
import com.audiopro.djmrec.playback.PlaybackFocus
import com.audiopro.djmrec.storage.LibraryTrack
import com.audiopro.djmrec.storage.MicMix
import com.audiopro.djmrec.storage.MicMixStore
import com.audiopro.djmrec.storage.MicSection
import com.audiopro.djmrec.storage.RecordingLibrary
import com.audiopro.djmrec.ui.components.rulerLabel
import com.audiopro.djmrec.ui.theme.AccentAmber
import com.audiopro.djmrec.ui.theme.AccentGreen
import com.audiopro.djmrec.ui.theme.BackgroundDark
import com.audiopro.djmrec.ui.theme.DjmRecMotion
import com.audiopro.djmrec.ui.theme.OutlineSubtle
import com.audiopro.djmrec.ui.theme.SurfaceDark
import com.audiopro.djmrec.ui.theme.TextPrimary
import com.audiopro.djmrec.ui.theme.TextSecondary
import com.audiopro.djmrec.ui.theme.TrackColors
import com.audiopro.djmrec.ui.theme.rememberReducedMotion
import com.audiopro.djmrec.usb.PioneerTrackRouting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToInt

/** One row of the session: the set, a recorded track or the phone mic, and whether it is heard while editing. */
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
    muted: Boolean,
    remixDb: Float? = null
) {
    enum class Kind { SET, TRACK, MIC }

    var muted by mutableStateOf(muted)
    var solo by mutableStateOf(false)
    /** A track's volume in a remix; null leaves it out. */
    var remixDb by mutableStateOf(remixDb)
}

/** The editor session's state. It lives as long as the editor's analysis, so the mic edits survive a recreated screen. */
@Stable
internal class SessionModel(val analysis: EditorAnalysis, setName: String, setTag: String, micName: String, micTag: String) {
    val mic: MicAnalysis? = analysis.mic
    val durationMillis = analysis.durationMillis.coerceAtLeast(1L)
    var edit by mutableStateOf(MicEdit(mic?.mix ?: MicMix()))
    /** Read it in draw lambdas or derived state only, so playback does not recompose the screen. */
    val playhead = mutableLongStateOf(0L)
    /** How much of the set the timeline shows; it opens on the whole set. */
    var windowMillis by mutableLongStateOf(durationMillis)
        private set
    val sectionGainDb: Float = mic?.sectionGainDb ?: 0f
    /** [sectionGainDb] as a factor. */
    val sectionGain: Double = EditMath.dbToLinear(sectionGainDb.toDouble())
    /** Gain per millisecond of the set, for drawing the mic lane as it will sound. */
    val envelope by derivedStateOf { MicEnvelope(edit.sections, 1000) }
    val wholeSet: Boolean get() = windowMillis >= durationMillis
    /** Times show tenths once the timeline is zoomed in far enough to place an edge that precisely. */
    val tenths: Boolean get() = windowMillis <= 60_000
    @Volatile private var saved: MicMix? = mic?.mix

    /** The set, every readable track (they are already in the set, so they start muted), then the mic. */
    val lanes: List<Lane> = buildList {
        add(Lane(Lane.Kind.SET, setName, setTag, AccentGreen, null, analysis.hopBands, null, muted = false))
        analysis.tracks.filter { it.hopBands != null }.forEachIndexed { index, track ->
            add(Lane(Lane.Kind.TRACK, track.track.title, track.track.title, TrackColors[index % TrackColors.size],
                null, track.hopBands, track.track, muted = true,
                remixDb = if (PioneerTrackRouting.startsInRemix(RecordingLibrary.setNameOf(track.track.title).substringAfter(' '))) 0f else null))
        }
        mic?.let { add(Lane(Lane.Kind.MIC, micName, micTag, AccentAmber, it.hopPeaks, null, it.track, muted = false)) }
    }
    val unreadable: List<LibraryTrack> = analysis.tracks.filter { it.hopBands == null }.map { it.track }
    private val soloing by derivedStateOf { lanes.any { it.solo } }
    /** The tracks, each at its own volume, take the set's place. */
    var remix by mutableStateOf(false)
        private set
    /** What a remix exports: the tracks that are not off, at their volume in dB; null exports the set. */
    val remixTracks by derivedStateOf {
        if (!remix) null else lanes.mapNotNull { lane -> lane.remixDb?.let { db -> lane.track?.to(db) } }
    }

    /** Switches between the set and its remix; what is heard follows. */
    fun useRemix(on: Boolean) {
        remix = on
        lanes.forEach {
            it.solo = false
            if (it.kind != Lane.Kind.MIC) it.muted = on == (it.kind == Lane.Kind.SET)
        }
    }

    private fun off(lane: Lane) = remix && lane.kind == Lane.Kind.TRACK && lane.remixDb == null

    fun heard(lane: Lane): Boolean = !off(lane) && if (soloing) lane.solo else !lane.muted

    /** Listening gains in [SessionPlayer]'s order: the set, the tracks, then the mic (silent without one). */
    val gains by derivedStateOf {
        val heard = lanes.map { if (heard(it)) EditMath.dbToLinear((if (remix) it.remixDb ?: 0f else 0f).toDouble()) else 0.0 }
        (if (mic == null) heard + 0.0 else heard).toDoubleArray()
    }

    /** What the player plays: the mix, or all of the mic while it is soloed, to find the moments worth adding. */
    val heardMix by derivedStateOf {
        if (lanes.none { it.kind == Lane.Kind.MIC && it.solo }) edit.mix
        else edit.mix.copy(sections = listOf(MicSection(0, durationMillis, sectionGainDb)))
    }

    fun zoomTo(millis: Long) {
        windowMillis = millis.coerceIn(min(10_000L, durationMillis), durationMillis)
    }

    /** Zooms in even steps the eye can follow; at once when animations are off. */
    suspend fun glideTo(millis: Long) {
        val from = ln(windowMillis.toFloat())
        val to = ln(millis.toFloat())
        animate(from, to, animationSpec = tween(DjmRecMotion.BASE)) { value, _ -> zoomTo(if (value == to) millis else exp(value).toLong()) }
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

/** The tools under the timeline. */
private enum class Panel(@StringRes val title: Int) {
    TRIM(R.string.editor_trim),
    MIC(R.string.mic_editor_tab),
    TRACKS(R.string.session_tracks_title)
}

/**
 * The editor session on one screen: the timeline (one lane per track) and transport, with one tool
 * at a time below them ([trim], the mic's sections or the tracks to hear), which shrinks them to a
 * strip as it scrolls; on a wide screen the tools sit beside it. [trim] gets a way to listen from a
 * position. The timeline's trim flags call [onTrim]. Playback pauses on [hold].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SessionEditor(
    model: SessionModel,
    trimStart: Long,
    trimEnd: Long,
    onTrim: (start: Boolean, millis: Long) -> Unit,
    hold: Boolean,
    trim: @Composable (listen: (Long) -> Unit) -> Unit
) {
    val context = LocalContext.current.applicationContext
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val player = remember(model) {
        SessionPlayer(context, model.analysis.recording, model.lanes.filter { it.kind == Lane.Kind.TRACK }.mapNotNull { it.track },
            model.mic, model.analysis.sampleRate)
    }
    LaunchedEffect(player) { snapshotFlow { model.heardMix }.collect { player.update(it, model.playhead.longValue) } }
    LaunchedEffect(player) { snapshotFlow { model.gains }.collect { player.setGains(it) } }
    var playing by remember { mutableStateOf(false) }
    fun stopSound() {
        if (!playing) return
        player.pause()
        model.playhead.longValue = player.positionMillis()
        playing = false
    }
    fun startSound() {
        if (playing) return
        if (model.playhead.longValue >= model.durationMillis) model.playhead.longValue = 0
        player.play(model.playhead.longValue)
        playing = true
    }
    val focus = remember(player) { PlaybackFocus(context, pause = ::stopSound, resume = ::startSound) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(player, lifecycle) {
        // Out of sight there is nothing to stop it with.
        val hidden = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                stopSound()
                focus.release()
            }
        }
        lifecycle.addObserver(hidden)
        onDispose {
            lifecycle.removeObserver(hidden)
            focus.release()
            player.release()
        }
    }
    LaunchedEffect(playing) {
        while (playing) {
            withFrameMillis { }
            model.playhead.longValue = player.positionMillis().coerceAtMost(model.durationMillis)
            if (!player.playing) {
                playing = false
                focus.release()
            }
        }
    }
    // A change other than delete or split ends the chance to undo.
    LaunchedEffect(model) { snapshotFlow { model.edit.undo == null }.collect { if (it) snackbar.currentSnackbarData?.dismiss() } }
    val panels = Panel.entries.filter {
        when (it) {
            Panel.TRIM -> true
            Panel.MIC -> model.mic != null
            // The set alone has nothing to mute or solo against.
            Panel.TRACKS -> model.lanes.size > 1 || model.unreadable.isNotEmpty() || model.analysis.micUnreadable
        }
    }
    var panel by rememberSaveable { mutableStateOf(Panel.TRIM) }
    var resumeAfterScrub by remember { mutableStateOf(false) }

    fun seek(millis: Long) {
        val to = millis.coerceIn(0L, model.durationMillis)
        model.playhead.longValue = to
        if (playing) player.play(to)
    }
    fun togglePlay() {
        if (playing) {
            stopSound()
            focus.release()
        } else if (focus.take()) startSound()
    }
    fun listen(from: Long) {
        seek(from)
        if (!playing) togglePlay()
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
    fun select(index: Int?) {
        model.edit = model.edit.select(index)
        if (index != null) panel = Panel.MIC
    }
    /** Zooms in when the selected section would be too small to grab. */
    fun reveal() {
        val length = model.edit.current?.let { it.endMillis - it.startMillis } ?: return
        if (model.windowMillis > 9 * length) scope.launch { model.glideTo(3 * length) }
    }
    fun jumpTo(index: Int) {
        select(index)
        seek(model.edit.sections[index].startMillis)
        reveal()
    }
    /** Applies a delete or split, with a snackbar to undo it. */
    fun commit(next: MicEdit, @StringRes message: Int) {
        model.edit = next
        val text = resources.getString(message)
        val undo = resources.getString(R.string.mic_editor_undo)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showSnackbar(text, undo, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                model.edit = model.edit.undone()
            }
        }
    }
    LaunchedEffect(hold) { if (hold && playing) togglePlay() }

    val collapse = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val morph = remember { WaveMorph() }
    val timeline: @Composable (collapsed: () -> Float) -> Unit = { collapsed ->
        Surface(shape = RoundedCornerShape(20.dp), color = SurfaceDark) {
            Column(Modifier.fillMaxWidth().graphicsLayer { with(morph) { squash(collapsed()) } }.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PlayheadText(model, Modifier.weight(1f))
                    ZoomButtons(model)
                }
                SessionTimeline(model, trimStart, trimEnd, onTrim, ::select, ::seek, ::scrub,
                    Modifier.padding(top = 8.dp), setLane = Modifier.onPlaced { morph.lane = it }.drawBehind {
                        // Makes way for the strip's waveform.
                        if (model.wholeSet) drawRect(BackgroundDark, alpha = morph.takeover(collapsed()))
                    })
                // Zoomed out, the timeline itself is the overview.
                AnimatedVisibility(!model.wholeSet) {
                    SessionMinimap(model, trimStart, trimEnd, ::seek, ::scrub, Modifier.padding(top = 8.dp), Modifier.onPlaced { morph.overview = it }
                        .graphicsLayer { alpha = if (collapsed() > 0f) 0f else 1f })
                }
            }
        }
    }
    val strip: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.mic_editor_show_timeline)) { scope.launch { collapse.state.expand() } }.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val from = { if (model.wholeSet) morph.lane else morph.overview }
            val late = Modifier.graphicsLayer { with(morph) { ride(from(), collapse.state.collapsedFraction) } }
            PlayButton(playing, ::togglePlay, late.size(48.dp))
            SessionMinimap(model, trimStart, trimEnd, ::seek, ::scrub, Modifier.weight(1f), Modifier.onPlaced { morph.strip = it }
                .graphicsLayer { with(morph) { grow(from(), collapse.state.collapsedFraction) } })
            val position by remember(model) { derivedStateOf { clockText(model.playhead.longValue) } }
            // As wide as the longest time, so the waveform keeps its width.
            Text(position.padStart(clockText(model.durationMillis).length), style = MaterialTheme.typography.labelLarge,
                fontFamily = FontFamily.Monospace, modifier = late.padding(end = 4.dp))
        }
    }
    val transport: @Composable () -> Unit = {
        Transport(playing, onBack = { seek(model.playhead.longValue - 10_000) }, onPlay = ::togglePlay,
            onForward = { seek(model.playhead.longValue + 10_000) })
    }
    val tabs: @Composable () -> Unit = {
        if (panels.size > 1) PrimaryTabRow(panels.indexOf(panel), containerColor = BackgroundDark,
            divider = { HorizontalDivider(color = OutlineSubtle) }) {
            panels.forEach {
                Tab(selected = it == panel, onClick = { panel = it }, unselectedContentColor = TextSecondary,
                    text = { Text(stringResource(it.title), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis) })
            }
        }
    }
    val reducedMotion = rememberReducedMotion()
    // Each tool slides in from its tab's side and scrolls on its own.
    val tools: @Composable (Modifier) -> Unit = { modifier ->
        AnimatedContent(panel, modifier, transitionSpec = {
            DjmRecMotion.pageTransform(targetState > initialState, reduced = reducedMotion)
        }, label = "tools") { shown ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (shown) {
                    Panel.TRIM -> trim(::listen)
                    Panel.MIC -> MicPanel(model, onAdded = ::reveal, onJump = ::jumpTo, onCommit = ::commit)
                    Panel.TRACKS -> TracksPanel(model)
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        BoxWithConstraints {
            // Same split as the recorder's landscape layout.
            if (maxWidth >= 600.dp && maxWidth > maxHeight) Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1.2f).padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { timeline { 0f } }
                    transport()
                }
                Column(Modifier.weight(1f)) {
                    tabs()
                    tools(Modifier.weight(1f))
                }
            } else Column(Modifier.fillMaxSize().nestedScroll(collapse.nestedScrollConnection)) {
                CollapsingTimeline(collapse.state, morph, { timeline { collapse.state.collapsedFraction } }, transport, strip)
                tabs()
                tools(Modifier.weight(1f))
            }
        }
        SnackbarHost(snackbar, Modifier.fillMaxWidth().align(Alignment.BottomCenter))
    }
}

/** Where the set's waveform sits in the open timeline (its lane, or the overview while zoomed in) and in the strip. */
private class WaveMorph {
    var root: LayoutCoordinates? = null
    var lane by mutableStateOf<LayoutCoordinates?>(null)
    var overview by mutableStateOf<LayoutCoordinates?>(null)
    var strip by mutableStateOf<LayoutCoordinates?>(null)
    /** The strip's height as a share of the open card's. */
    var slim = 1f

    /** The open card's content: pressed together with the card while it fades. */
    fun GraphicsLayerScope.squash(fraction: Float) {
        transformOrigin = TransformOrigin(0f, 0f)
        scaleY = lerp(1f, slim, fraction)
        alpha = 1f - 2f * fraction
    }

    /** How far the strip's waveform has replaced the set's lane, which it does in the first tenth. */
    fun takeover(fraction: Float) = (10f * fraction).coerceAtMost(1f)

    /** The strip's waveform: over the one it replaces at [fraction] 0, in its own place at 1. */
    fun GraphicsLayerScope.grow(from: LayoutCoordinates?, fraction: Float) {
        // The overview looks the same, so that one hands over at once.
        if (from === lane) alpha = takeover(fraction)
        val (start, end) = bounds(from) ?: return
        transformOrigin = TransformOrigin(0f, 0f)
        // Sideways first, so the button and the time appear beside it.
        val narrowed = (fraction / BESIDE).coerceAtMost(1f)
        scaleX = lerp(start.width / end.width, 1f, narrowed)
        scaleY = lerp(start.height / end.height, 1f, fraction)
        translationX = lerp(start.left - end.left, 0f, narrowed)
        translationY = lerp(start.top - end.top, 0f, fraction)
    }

    /** The strip's button and time: level with its waveform on the way up. */
    fun GraphicsLayerScope.ride(from: LayoutCoordinates?, fraction: Float) {
        alpha = (fraction - BESIDE) / (1f - BESIDE)
        val (start, end) = bounds(from) ?: return
        translationY = lerp(start.center.y - end.center.y, 0f, fraction)
    }

    private fun bounds(from: LayoutCoordinates?): Pair<Rect, Rect>? {
        val root = root ?: return null
        val to = strip ?: return null
        if (!root.isAttached || !to.isAttached || from?.isAttached != true) return null
        return root.localBoundingBoxOf(from, clipBounds = false) to Rect(root.localPositionOf(to), to.size.toSize())
    }

    private companion object {
        /** From here on the waveform leaves room for the button and the time. */
        const val BESIDE = 0.55f
    }
}

/**
 * The timeline and transport, which shrink into the [strip] (play, the set's waveform, the time) as the
 * tools below scroll up, and open again once those are back at the top. Only layout and drawing follow
 * the finger; nothing recomposes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CollapsingTimeline(bar: TopAppBarState, morph: WaveMorph, timeline: @Composable () -> Unit,
                               transport: @Composable () -> Unit, strip: @Composable () -> Unit) {
    Layout(contents = listOf(timeline, transport, strip),
        // A swipe on the timeline itself collapses it too.
        modifier = Modifier.scrollable(rememberScrollableState { 0f }, Orientation.Vertical).clipToBounds()
            .padding(horizontal = 16.dp, vertical = 8.dp).onPlaced { morph.root = it }) { (cards, transports, strips), constraints ->
        val loose = constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
        val card = cards.first().measure(loose)
        val buttons = transports.first().measure(loose)
        val row = strips.first().measure(loose)
        val gap = 8.dp.roundToPx()
        val open = card.height + gap + buttons.height
        // Collapsed stays collapsed when the open timeline changes size, such as when a zoom adds the overview.
        val collapsed = bar.collapsedFraction == 1f
        bar.heightOffsetLimit = (row.height - open).toFloat()
        if (collapsed) bar.heightOffset = bar.heightOffsetLimit
        morph.slim = row.height / card.height.toFloat()
        val fraction = bar.collapsedFraction
        // Taller than a very short window: its top stays in view.
        layout(card.width, (open + bar.heightOffset.roundToInt()).coerceAtMost(constraints.maxHeight)) {
            val bottom = lerp(card.height, row.height, fraction)
            card.placeWithLayer(0, 0) {
                clip = true
                shape = GenericShape { size, _ -> addRoundRect(RoundRect(0f, 0f, size.width, bottom.toFloat(), CornerRadius(20.dp.toPx()))) }
            }
            if (fraction < 1f) buttons.placeWithLayer(0, bottom + gap) { alpha = 1f - 2f * fraction }
            if (fraction > 0f) row.place(0, (bottom - row.height) / 2)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
private suspend fun TopAppBarState.expand() =
    animate(heightOffset, 0f, animationSpec = tween(DjmRecMotion.BASE)) { value, _ -> heightOffset = value }

/** Adds mic sections, then moves, levels, splits and deletes the selected one, and holds the mic's timing. */
@Composable
private fun MicPanel(model: SessionModel, onAdded: () -> Unit, onJump: (Int) -> Unit, onCommit: (MicEdit, Int) -> Unit) {
    val edit = model.edit
    val section = edit.current
    // The selected section comes first, so all of its controls fit under the timeline.
    if (section == null) AddMic(model, onAdded)
    if (edit.sections.isNotEmpty()) {
        val title = edit.selected?.let { stringResource(R.string.mic_editor_section_title, it + 1, edit.sections.size) }
            ?: pluralStringResource(R.plurals.mic_editor_section_count, edit.sections.size, edit.sections.size)
        EditorSection(title, actions = {
            val previous by remember(model) { derivedStateOf { model.edit.previousIndex(model.playhead.longValue) } }
            val next by remember(model) { derivedStateOf { model.edit.nextIndex(model.playhead.longValue) } }
            IconButton(onClick = { previous?.let(onJump) }, enabled = previous != null) {
                Icon(Icons.Default.ChevronLeft, stringResource(R.string.mic_editor_previous))
            }
            IconButton(onClick = { next?.let(onJump) }, enabled = next != null) {
                Icon(Icons.Default.ChevronRight, stringResource(R.string.mic_editor_next))
            }
        }) {
            if (section == null) Text(stringResource(R.string.mic_editor_pick_hint), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            else SectionControls(model, section, onCommit)
        }
    }
    if (section != null) AddMic(model, onAdded)
    RemoveMusic(model)
    MicTiming(model)
}

/** Adds the mic from the playhead, or through the whole set while there are no sections yet. */
@Composable
private fun AddMic(model: SessionModel, onAdded: () -> Unit) {
    val empty = model.edit.sections.isEmpty()
    val canAdd by remember(model) {
        derivedStateOf { model.edit.add(model.playhead.longValue, model.durationMillis, model.sectionGainDb) != null }
    }
    fun added(next: MicEdit?) {
        model.edit = next ?: return
        onAdded()
    }
    EditorSection {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { added(model.edit.add(model.playhead.longValue, model.durationMillis, model.sectionGainDb)) },
                enabled = canAdd, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Icon(Icons.Default.Mic, null, Modifier.size(18.dp))
                Text(" " + stringResource(R.string.mic_editor_add), textAlign = TextAlign.Center)
            }
            if (empty) OutlinedButton(onClick = { added(model.edit.addWhole(model.durationMillis, model.sectionGainDb)) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text(stringResource(R.string.mic_editor_add_whole), textAlign = TextAlign.Center)
            }
        }
        if (empty) Text(stringResource(R.string.mic_editor_add_hint), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
    }
}

/** The selected section: where it runs, its volume, and its edges set at the playhead like the trim's. */
@Composable
private fun SectionControls(model: SessionModel, section: MicSection, onCommit: (MicEdit, Int) -> Unit) {
    val resources = LocalResources.current
    val canSplit by remember(model) { derivedStateOf { model.edit.canSplit(model.playhead.longValue) } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.mic_editor_range, clockText(section.startMillis, model.tenths),
            clockText(section.endMillis, model.tenths), resources.micDuration(section.endMillis - section.startMillis)),
            style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace, color = TextSecondary,
            modifier = Modifier.weight(1f))
        IconButton(onClick = { model.edit.split(model.playhead.longValue)?.let { onCommit(it, R.string.mic_editor_split_done) } },
            enabled = canSplit) {
            Icon(Icons.Default.ContentCut, stringResource(R.string.mic_editor_split))
        }
        IconButton(onClick = { model.edit.delete()?.let { onCommit(it, R.string.mic_editor_deleted) } }) {
            Icon(Icons.Outlined.Delete, stringResource(R.string.mic_editor_delete))
        }
    }
    VolumeRow(section.gainDb, stringResource(R.string.mic_editor_volume_description)) { model.edit = model.edit.withGain(it) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(true to R.string.editor_set_start, false to R.string.editor_set_end).forEach { (start, label) ->
            // Only where the section keeps its least length, so a tap never moves an edge somewhere else.
            val fits by remember(model, section) {
                derivedStateOf {
                    if (start) model.playhead.longValue <= section.endMillis - MicEdit.MIN_LENGTH_MILLIS
                    else model.playhead.longValue >= section.startMillis + MicEdit.MIN_LENGTH_MILLIS
                }
            }
            FilledTonalButton(onClick = { model.edit = model.edit.moveEdge(start, model.playhead.longValue, model.durationMillis) },
                enabled = fits, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text(stringResource(label), textAlign = TextAlign.Center)
            }
        }
    }
}

/** Takes the set's music out of the mic, and shows how far that is for the parts that are heard. */
@Composable
private fun RemoveMusic(model: SessionModel) {
    val clean = model.mic?.clean
    val on = clean != null && model.edit.mix.withoutMusic
    EditorSection {
        SwitchRow(stringResource(R.string.mic_editor_remove_music),
            stringResource(if (clean == null) R.string.mic_editor_remove_music_unavailable else R.string.mic_editor_remove_music_hint),
            on, enabled = clean != null) { model.edit = model.edit.withoutMusic(it) }
        val progress = clean?.progress?.collectAsState()?.value ?: 1f
        AnimatedVisibility(on && progress < 1f) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LinearProgressIndicator({ progress }, Modifier.fillMaxWidth())
                Text(stringResource(R.string.mic_editor_removing_music, (progress * 100).toInt()),
                    style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }
    }
}

/** How late the mic hears the set, lined up automatically; nudged here when mic sections sound doubled. */
@Composable
private fun MicTiming(model: SessionModel) {
    val offset = model.edit.mix.offsetMicros
    val auto = model.mic?.autoOffsetMicros
    fun move(micros: Long) {
        model.edit = model.edit.withOffset(micros)
    }
    EditorSection(stringResource(R.string.mic_editor_timing), actions = {
        if (auto != null && auto != offset) TextButton(onClick = { move(auto) }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.mic_editor_auto))
        }
        IconButton(onClick = { move((offset ?: 0L) - 1_000) }) {
            Icon(Icons.Default.Remove, stringResource(R.string.mic_editor_mic_earlier))
        }
        Text(stringResource(R.string.mic_editor_offset, offsetValue(offset ?: 0L)), style = MaterialTheme.typography.labelLarge,
            fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 64.dp))
        IconButton(onClick = { move((offset ?: 0L) + 1_000) }) {
            Icon(Icons.Default.Add, stringResource(R.string.mic_editor_mic_later))
        }
    }) {
        Text(stringResource(if (offset == null) R.string.mic_editor_align_failed else R.string.mic_editor_align_hint),
            style = MaterialTheme.typography.bodySmall, color = if (offset == null) AccentAmber else TextSecondary)
    }
}

/** Mute and solo per track, for listening only, and the remix: a volume per track, which the export uses too. */
@Composable
private fun TracksPanel(model: SessionModel) {
    val hasTracks = model.lanes.any { it.kind == Lane.Kind.TRACK }
    if (hasTracks) EditorSection {
        SwitchRow(stringResource(R.string.session_remix), stringResource(R.string.session_remix_hint), model.remix, onChange = model::useRemix)
    }
    EditorSection {
        if (model.lanes.size > 1) model.lanes.forEach { lane ->
            val heard = model.heard(lane)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(10.dp).background(if (heard) lane.color else TextSecondary, CircleShape))
                Text(lane.name, style = MaterialTheme.typography.bodyMedium, color = if (heard) TextPrimary else TextSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                ToggleChip(stringResource(R.string.session_mute), stringResource(R.string.session_mute_description, lane.name),
                    lane.muted) { lane.muted = it }
                ToggleChip(stringResource(R.string.session_solo), stringResource(R.string.session_solo_description, lane.name),
                    lane.solo) { lane.solo = it }
            }
            val endMillis = if (lane.kind == Lane.Kind.TRACK) lane.bands!!.size / 3L * HopBands.HOP_MILLIS else model.durationMillis
            if (endMillis < model.durationMillis - 1_000) Text(stringResource(R.string.session_track_stops, clockText(endMillis)),
                style = MaterialTheme.typography.bodySmall, color = AccentAmber)
            if (model.remix && lane.kind == Lane.Kind.TRACK) VolumeRow(lane.remixDb, stringResource(R.string.session_track_volume_description, lane.name),
                max = REMIX_MAX_DB, onOff = { lane.remixDb = null }) { lane.remixDb = it }
        }
        model.unreadable.forEach { track ->
            Column {
                Text(track.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.session_track_unreadable), style = MaterialTheme.typography.bodySmall, color = AccentAmber)
            }
        }
        if (model.analysis.micUnreadable) {
            Text(stringResource(R.string.mic_editor_unreadable), style = MaterialTheme.typography.bodySmall, color = AccentAmber)
        }
        if (model.lanes.size > 1) {
            val hint = when {
                model.remix -> R.string.session_remix_tracks_hint
                hasTracks -> R.string.session_tracks_muted_hint
                else -> R.string.session_tracks_hint
            }
            Text(stringResource(hint), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
    }
}

/** Mute or solo: a chip whose label is the DAW letter and whose description names the track. */
@Composable
private fun ToggleChip(label: String, description: String, on: Boolean, onChange: (Boolean) -> Unit) {
    FilterChip(selected = on, onClick = { onChange(!on) },
        label = { Text(label, Modifier.semantics { contentDescription = description }, fontWeight = FontWeight.Bold) })
}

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

/** Timeline windows the zoom buttons stop at, between the whole set and the closest look. */
private val ZoomStops = listOf(600_000L, 60_000L, 10_000L)

@Composable
private fun ZoomButtons(model: SessionModel) {
    val scope = rememberCoroutineScope()
    val closer = ZoomStops.firstOrNull { it < model.windowMillis }
    IconButton(onClick = { scope.launch { model.glideTo(ZoomStops.lastOrNull { it > model.windowMillis } ?: model.durationMillis) } },
        enabled = !model.wholeSet) {
        Icon(Icons.Default.ZoomOut, stringResource(R.string.editor_zoom_out))
    }
    IconButton(onClick = { closer?.let { scope.launch { model.glideTo(it) } } }, enabled = closer != null) {
        Icon(Icons.Default.ZoomIn, stringResource(R.string.editor_zoom_in))
    }
}

@Composable
private fun Transport(playing: Boolean, onBack: () -> Unit, onPlay: () -> Unit, onForward: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Default.Replay10, stringResource(R.string.mic_editor_back_10_description))
        }
        PlayButton(playing, onPlay, Modifier.size(56.dp))
        FilledTonalIconButton(onClick = onForward, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Default.Forward10, stringResource(R.string.mic_editor_forward_10_description))
        }
    }
}

@Composable
private fun PlayButton(playing: Boolean, onPlay: () -> Unit, modifier: Modifier) {
    FilledIconButton(onClick = onPlay, modifier = modifier) {
        Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
            stringResource(if (playing) R.string.mic_editor_pause else R.string.mic_editor_play))
    }
}

/** The loudest a track gets in a remix. */
private const val REMIX_MAX_DB = 12f

/** Laid out like the editor's fade sliders; whole dB, read out as "-6 dB" by TalkBack. With [onOff] the lowest position is Off. */
@Composable
private fun VolumeRow(gainDb: Float?, description: String, max: Float = MicEdit.MAX_GAIN_DB, onOff: (() -> Unit)? = null, onChange: (Float) -> Unit) {
    val value = if (gainDb == null) stringResource(R.string.editor_off) else stringResource(R.string.mic_editor_db, dbText(gainDb))
    val min = if (onOff == null) MicEdit.MIN_GAIN_DB else MicEdit.MIN_GAIN_DB - 1f
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.mic_editor_volume), style = MaterialTheme.typography.bodyMedium)
            Text(value, style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace)
        }
        Slider(
            value = gainDb ?: min,
            onValueChange = { position ->
                val db = position.roundToInt().toFloat()
                if (onOff != null && db <= min) onOff() else onChange(db)
            },
            valueRange = min..max,
            modifier = Modifier.semantics {
                contentDescription = description
                stateDescription = value
            }
        )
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
