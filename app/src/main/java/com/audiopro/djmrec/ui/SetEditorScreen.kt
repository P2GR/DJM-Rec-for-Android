package com.audiopro.djmrec.ui

import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.annotation.StringRes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.audiopro.djmrec.R
import com.audiopro.djmrec.audio.RecordingFormat
import com.audiopro.djmrec.editor.EditMath
import com.audiopro.djmrec.editor.EditSettings
import com.audiopro.djmrec.editor.EditorAnalysis
import com.audiopro.djmrec.editor.EditorState
import com.audiopro.djmrec.editor.SetEditor
import com.audiopro.djmrec.storage.LibraryRecording
import com.audiopro.djmrec.translated
import com.audiopro.djmrec.ui.components.FormatSelector
import com.audiopro.djmrec.ui.theme.AccentGreen
import com.audiopro.djmrec.ui.theme.BackgroundDark
import com.audiopro.djmrec.ui.theme.DjmRecMotion
import com.audiopro.djmrec.ui.theme.SurfaceDark
import com.audiopro.djmrec.ui.theme.TextSecondary
import com.audiopro.djmrec.ui.theme.rememberReducedMotion
import java.util.Locale
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/** Loudness targets offered by the editor, quietest first, with a plain name and where they fit. */
private enum class LoudnessTarget(val lufs: Double?, @StringRes val label: Int, @StringRes val hint: Int) {
    OFF(null, R.string.editor_keep_level, R.string.editor_hint_off),
    PODCAST(-16.0, R.string.editor_target_quieter, R.string.editor_hint_podcast),
    STREAMING(-14.0, R.string.editor_target_streaming, R.string.editor_hint_streaming),
    LOUD(-11.0, R.string.editor_target_loud, R.string.editor_hint_loud)
}

/** Keeps the editor session (playhead, zoom, mute, solo, undo) while the screen is recreated, such as after a rotation. */
class SessionHolder : ViewModel() {
    internal var model: SessionModel? = null
    /** The trim, fades (start, end, in, out) and remix of the last export. */
    internal var exported: List<Any?>? = null
    /** Whether there is a trim, fade or remix that no export holds yet, so closing would lose it. */
    internal var changed = false
}

/**
 * Post-set editor: trim, fades, mic sections, a remix of the tracks, loudness normalization and export to MP3/WAV/FLAC.
 * Writes a new "(edit)" file in Music/DJMRec; the original recording is never changed.
 */
@Composable
fun SetEditorDialog(recording: LibraryRecording, onClose: () -> Unit) {
    val context = LocalContext.current
    val session = viewModel<SessionHolder>()
    // Already open after a rotation: keep its analysis or export running instead of reading the set again.
    LaunchedEffect(recording.uri) { if (SetEditor.recording?.uri != recording.uri) SetEditor.open(context, recording) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    var exportOpen by rememberSaveable { mutableStateOf(false) }
    val close = {
        SetEditor.close()
        session.model = null
        session.exported = null
        session.changed = false
        onClose()
    }
    // The trim, fades and remix live only on this screen (mic sections save themselves), so ask before dropping them.
    val requestClose = { if (session.changed) confirmDiscard = true else close() }
    Dialog(onDismissRequest = { if (SetEditor.state.value !is EditorState.Exporting) requestClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = BackgroundDark) {
            val state by SetEditor.state.collectAsState()
            if (confirmDiscard) AlertDialog(
                onDismissRequest = { confirmDiscard = false },
                title = { Text(stringResource(R.string.editor_discard_title)) },
                text = { Text(stringResource(if (session.model?.remix == true) R.string.editor_discard_remix_text else R.string.editor_discard_text)) },
                confirmButton = {
                    TextButton(onClick = { confirmDiscard = false; close() }) { Text(stringResource(R.string.editor_discard)) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.editor_keep_editing)) }
                }
            )
            Column(Modifier.fillMaxSize()) {
                // SurfaceDark like the main screens' top app bar.
                Row(Modifier.fillMaxWidth().background(SurfaceDark).padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = requestClose, enabled = state !is EditorState.Exporting) {
                        Icon(Icons.Default.Close, stringResource(R.string.editor_close))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.editor_title), style = MaterialTheme.typography.titleLarge)
                        Text(recording.label(context), style = MaterialTheme.typography.bodySmall, color = TextSecondary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (state.analysis != null) Button(onClick = { exportOpen = true }, modifier = Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.editor_export_title))
                    }
                }
                val reducedMotion = rememberReducedMotion()
                AnimatedContent(state, transitionSpec = { DjmRecMotion.fadeTransform(reduced = reducedMotion) },
                    contentKey = { (it.analysis != null) to (it is EditorState.Failed && it.analysis == null) }, label = "editor") { current ->
                    val analysis = current.analysis
                    when {
                        // One call site for every state with an analysis, so an export keeps the session (player, trim, scroll) as it is.
                        analysis != null -> SessionScreen(analysis, current, session, exportOpen, { exportOpen = it }, onClose = close)
                        current is EditorState.Failed ->
                            MessagePane(translated(current.message), action = stringResource(R.string.action_close), onAction = close)
                        else -> AnalyzingPane((current as? EditorState.Analyzing)?.progress ?: 0f)
                    }
                }
            }
        }
    }
}

/** The read set, in every state that has one. */
private val EditorState.analysis: EditorAnalysis?
    get() = when (this) {
        is EditorState.Ready -> analysis
        is EditorState.Exporting -> analysis
        is EditorState.Exported -> analysis
        is EditorState.Failed -> analysis
        else -> null
    }

@Composable
private fun AnalyzingPane(progress: Float) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.editor_reading), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.editor_reading_hint),
            style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 16.dp))
        Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = TextSecondary,
            modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun MessagePane(message: String, action: String, onAction: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(message, style = MaterialTheme.typography.bodyLarge)
        Button(onClick = onAction, modifier = Modifier.padding(top = 16.dp).heightIn(min = 48.dp)) { Text(action) }
    }
}

/** The session (timeline, trim, mic sections, tracks) and the sheet that exports it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionScreen(analysis: EditorAnalysis, state: EditorState, session: SessionHolder, exportOpen: Boolean,
                          onExportOpen: (Boolean) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val duration = analysis.durationMillis.toFloat().coerceAtLeast(1f)
    var trimStart by rememberSaveable(analysis) { mutableFloatStateOf(0f) }
    var trimEnd by rememberSaveable(analysis) { mutableFloatStateOf(duration) }
    var fadeIn by rememberSaveable(analysis) { mutableFloatStateOf(0f) }
    var fadeOut by rememberSaveable(analysis) { mutableFloatStateOf(0f) }
    var target by rememberSaveable(analysis) { mutableStateOf(LoudnessTarget.OFF) }
    var format by rememberSaveable(analysis) { mutableStateOf(RecordingFormat.MP3) }
    // The mic is already in the edit where it has sections, so its own file alone is not worth a trimmed copy.
    var includeTracks by rememberSaveable(analysis) { mutableStateOf(analysis.tracks.isNotEmpty()) }
    var sampleRate by rememberSaveable(analysis) { mutableStateOf<Int?>(null) }
    var sixteenBit by rememberSaveable(analysis) { mutableStateOf(false) }
    val keptMillis = (trimEnd - trimStart).roundToLong()
    val names = listOf(stringResource(R.string.session_track_set), stringResource(R.string.mic_editor_lane_set),
        stringResource(R.string.mic_editor_tab_mic), stringResource(R.string.mic_editor_lane_mic))
    val model = remember(analysis) {
        session.model?.takeIf { it.analysis === analysis }
            ?: SessionModel(analysis, names[0], names[1], names[2], names[3]).also { session.model = it }
    }
    MicAutosave(model)
    val remix = model.remixTracks
    val edit = listOf(trimStart, trimEnd, fadeIn, fadeOut, remix)
    SideEffect {
        if (state is EditorState.Exported) session.exported = edit
        session.changed = edit != listOf(0f, duration, 0f, 0f, null) && edit != session.exported
    }

    /** Moves one trim edge, from the buttons or the timeline's flags. */
    fun setTrim(start: Boolean, millis: Long) {
        val to = EditMath.trimEdge(start, millis.toFloat(), trimStart, trimEnd, duration)
        if (start) trimStart = to else trimEnd = to
    }

    SessionEditor(model, trimStart.roundToLong(), trimEnd.roundToLong(), ::setTrim, hold = exportOpen) { listen ->
        EditorSection {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TimeLabel(stringResource(R.string.editor_start), trimStart.roundToLong(), model.tenths)
                TimeLabel(stringResource(R.string.editor_length), keptMillis, model.tenths)
                TimeLabel(stringResource(R.string.editor_end), trimEnd.roundToLong(), model.tenths)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(true to R.string.editor_set_start, false to R.string.editor_set_end).forEach { (start, label) ->
                    FilledTonalButton(onClick = { setTrim(start, model.playhead.longValue) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Text(stringResource(label), textAlign = TextAlign.Center)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ListenButton(stringResource(R.string.editor_listen_start), Modifier.weight(1f)) { listen(trimStart.roundToLong()) }
                ListenButton(stringResource(R.string.editor_listen_end), Modifier.weight(1f)) {
                    listen(max(trimStart.roundToLong(), trimEnd.roundToLong() - PREVIEW_MILLIS))
                }
            }
            Text(stringResource(R.string.editor_trim_hint), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        EditorSection(stringResource(R.string.editor_fades)) {
            val maxFadeIn = min(10_000f, keptMillis / 2f)
            val maxFadeOut = min(30_000f, keptMillis / 2f)
            SliderRow(stringResource(R.string.editor_fade_in), fadeIn.coerceAtMost(maxFadeIn), 0f..maxFadeIn) { fadeIn = it }
            SliderRow(stringResource(R.string.editor_fade_out), fadeOut.coerceAtMost(maxFadeOut), 0f..maxFadeOut) { fadeOut = it }
            Text(stringResource(R.string.editor_preview_hint), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
    }

    if (!exportOpen) return
    val exporting = state is EditorState.Exporting
    // Styled like Recording setup. An export keeps it open, with its progress and the way to cancel it.
    ModalBottomSheet(
        onDismissRequest = {
            SetEditor.backToEditing()
            onExportOpen(false)
        },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetGesturesEnabled = !exporting,
        // Kept below the status bar: with its own top inset, a sheet that ends there resizes as it moves and can
        // vanish when an export shrinks it, with the progress and the cancel button.
        modifier = Modifier.statusBarsPadding(),
        contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom) },
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !exporting, shouldDismissOnClickOutside = !exporting)
    ) {
        Column(Modifier.fillMaxWidth().animateContentSize().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.editor_export_title), style = MaterialTheme.typography.headlineSmall)
            when (state) {
                is EditorState.Exporting -> ExportProgress(state)
                is EditorState.Exported -> ExportDone(state, onClose)
                else -> {
                    // MP3 tops out at 48 kHz (mirrors Mp3Writer::encoderRateFor), so "Original" names the rate the file gets.
                    val originalRate = if (format != RecordingFormat.MP3 || analysis.sampleRate in 32_000..48_000) analysis.sampleRate
                        else if (analysis.sampleRate % 11_025 == 0) 44_100 else 48_000
                    val rateChoices = listOf(48_000, 44_100).filter { it < originalRate }
                    val rate = sampleRate?.takeIf { it in rateChoices }
                    val canPickDepth = format != RecordingFormat.MP3 && analysis.bitsPerSample >= 24
                    // Loudness of the kept range comes from the analysis pass, so this is instant.
                    val measured = remember(analysis, trimStart, trimEnd) {
                        analysis.loudnessLufs(trimStart.roundToLong(), trimEnd.roundToLong())
                    }
                    val trackCount = analysis.recording.partTracks.size
                    Text(stringResource(R.string.recorder_file_format), style = MaterialTheme.typography.titleSmall)
                    FormatSelector(format, RecordingFormat.entries, enabled = true, onSelect = { format = it })
                    if (rateChoices.isNotEmpty()) Choices(stringResource(R.string.editor_sample_rate), listOf(null) + rateChoices, rate,
                        { it?.let(::kiloHertz) ?: stringResource(R.string.editor_original_rate, kiloHertz(originalRate)) }) { sampleRate = it }
                    if (canPickDepth) Choices(stringResource(R.string.editor_bit_depth), listOf(false, true), sixteenBit,
                        { if (it) "16-bit" else "24-bit" }) { sixteenBit = it }
                    if (format == RecordingFormat.WAV) Hint(stringResource(R.string.editor_cdj_hint))
                    Choices(stringResource(R.string.editor_loudness), LoudnessTarget.entries, target,
                        { stringResource(it.label, it.lufs?.toInt() ?: 0) }) { target = it }
                    Hint(stringResource(target.hint))
                    // What was measured is the set, not its remix.
                    if (remix != null) Hint(stringResource(R.string.editor_remix_export))
                    else Text(
                        measured?.let { stringResource(R.string.editor_selection, it, peakDb(analysis.samplePeak)) }
                            ?: stringResource(R.string.editor_silent),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (remix == null && target.lufs != null && measured != null) {
                        Text(stringResource(R.string.editor_level_change, EditMath.normalizationGainDb(measured, target.lufs)),
                            style = MaterialTheme.typography.bodyMedium, color = AccentGreen)
                    }
                    if (analysis.tracks.isNotEmpty()) SwitchRow(pluralStringResource(R.plurals.editor_also_trim, trackCount, trackCount),
                        stringResource(R.string.editor_tracks_hint), includeTracks) { includeTracks = it }
                    Hint(stringResource(R.string.editor_saved_in, SetEditor.editedName(analysis.recording.title, format)))
                    if (state is EditorState.Failed) {
                        Text(translated(state.message), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (remix?.isEmpty() == true) {
                        Text(stringResource(R.string.editor_remix_empty), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    }
                    Button(
                        onClick = {
                            model.save(context)
                            SetEditor.export(context, analysis, EditSettings(
                                trimStartMillis = trimStart.roundToLong(),
                                trimEndMillis = trimEnd.roundToLong(),
                                fadeInMillis = fadeIn.roundToLong(),
                                fadeOutMillis = fadeOut.roundToLong(),
                                targetLufs = target.lufs,
                                format = format,
                                includeTracks = includeTracks,
                                sampleRate = rate,
                                bitDepth = if (canPickDepth && sixteenBit) 16 else 24,
                                remix = remix
                            ))
                        },
                        enabled = keptMillis >= 1000 && remix?.isEmpty() != true,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    ) { Text(stringResource(R.string.editor_export, format.name)) }
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
}

/** A switch with, where its title needs it, what it does; the whole row toggles it. */
@Composable
internal fun SwitchRow(title: String, hint: String?, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, enabled, Role.Switch, onValueChange = onChange),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            if (hint != null) Hint(hint)
        }
        Switch(on, null, enabled = enabled)
    }
}

/** A titled row of chips to pick one of [options]. */
@Composable
internal fun <T> Choices(title: String, options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit) {
    Column {
        Text(title, style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { FilterChip(selected = it == selected, onClick = { onSelect(it) }, label = { Text(label(it)) }) }
        }
    }
}

@Composable
private fun ExportProgress(state: EditorState.Exporting) {
    Text(stringResource(R.string.editor_exporting, (state.progress * 100).toInt()), style = MaterialTheme.typography.labelLarge)
    LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
    OutlinedButton(onClick = SetEditor::cancel, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(stringResource(R.string.editor_cancel_export))
    }
}

/** The saved edit, with share, done and another version. */
@Composable
private fun ExportDone(state: EditorState.Exported, onClose: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Default.CheckCircle, null, tint = AccentGreen)
        Text(stringResource(R.string.editor_saved, state.displayName), style = MaterialTheme.typography.bodyMedium)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = {
            val share = Intent(Intent.ACTION_SEND).apply {
                type = mimeFor(state.displayName)
                putExtra(Intent.EXTRA_STREAM, state.uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching { context.startActivity(Intent.createChooser(share, resources.getString(R.string.editor_share_title))) }
        }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
            Icon(Icons.Default.Share, null); Text(" " + stringResource(R.string.action_share))
        }
        Button(onClick = onClose, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(stringResource(R.string.action_done)) }
    }
    TextButton(onClick = SetEditor::backToEditing, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.editor_another)) }
}

/** A card of the editor or the settings, with an optional title row that ends in [actions]. */
@Composable
internal fun EditorSection(title: String? = null, actions: @Composable RowScope.() -> Unit = {}, content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = SurfaceDark) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                actions()
            }
            content()
        }
    }
}

@Composable
private fun TimeLabel(label: String, millis: Long, tenths: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        Text(clockText(millis, tenths), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(if (value < 50f) stringResource(R.string.editor_off) else String.format(Locale.US, "%.1f s", value / 1000f),
                style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace)
        }
        val description = stringResource(R.string.editor_length_description, label)
        Slider(value, onChange, enabled = range.endInclusive > 0f,
            valueRange = 0f..max(range.endInclusive, 1f),
            modifier = Modifier.semantics { contentDescription = description })
    }
}

@Composable
private fun ListenButton(label: String, modifier: Modifier, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = modifier.heightIn(min = 48.dp)) {
        Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp))
        Text(" $label", textAlign = TextAlign.Center)
    }
}

private const val PREVIEW_MILLIS = 8_000L

private fun kiloHertz(rate: Int): String = if (rate % 1000 == 0) "${rate / 1000} kHz" else "${rate / 1000.0} kHz"

private fun peakDb(peak: Double): Double = if (peak <= 0.0) -120.0 else 20.0 * log10(peak)

private fun mimeFor(fileName: String): String = when (fileName.substringAfterLast('.').lowercase()) {
    "wav" -> "audio/wav"
    "flac" -> "audio/flac"
    else -> "audio/mpeg"
}
