package com.audiopro.djmrec.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.audiopro.djmrec.ui.theme.AccentGreen
import com.audiopro.djmrec.ui.theme.BackgroundDark
import com.audiopro.djmrec.ui.theme.SurfaceDark
import com.audiopro.djmrec.ui.theme.TextSecondary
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

/**
 * Post-set editor: trim, fades, loudness normalization and export to MP3/WAV/FLAC. Writes a
 * new "(edit)" file in Music/DJMRec; the original recording is never changed.
 */
/** Keeps the editor session (playhead, zoom, mute, solo, levels, undo) while the screen is recreated, such as after a rotation. */
class SessionHolder : ViewModel() {
    internal var model: SessionModel? = null
    /** Whether the trim, fades or export choices differ from a fresh open, so closing would lose them. */
    internal var changed = false
}

@Composable
fun SetEditorDialog(recording: LibraryRecording, onClose: () -> Unit) {
    val context = LocalContext.current
    val session = viewModel<SessionHolder>()
    // Already open after a rotation: keep its analysis or export running instead of reading the set again.
    LaunchedEffect(recording.uri) { if (SetEditor.recording?.uri != recording.uri) SetEditor.open(context, recording) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val close = {
        SetEditor.close()
        session.model = null
        session.changed = false
        onClose()
    }
    // The trim, fades and export choices live only on this screen (mic sections save themselves), so ask before dropping them.
    val requestClose = {
        if (session.changed && SetEditor.state.value !is EditorState.Exported) confirmDiscard = true else close()
    }
    Dialog(onDismissRequest = { if (SetEditor.state.value !is EditorState.Exporting) requestClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = BackgroundDark) {
            val state by SetEditor.state.collectAsState()
            if (confirmDiscard) AlertDialog(
                onDismissRequest = { confirmDiscard = false },
                title = { Text(stringResource(R.string.editor_discard_title)) },
                text = { Text(stringResource(R.string.editor_discard_text)) },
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
                        Text(recording.displayName, style = MaterialTheme.typography.bodySmall, color = TextSecondary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                val current = state
                val analysis = when (current) {
                    is EditorState.Ready -> current.analysis
                    is EditorState.Exporting -> current.analysis
                    is EditorState.Exported -> current.analysis
                    is EditorState.Failed -> current.analysis
                    else -> null
                }
                when {
                    // One call site for every state with an analysis, so an export keeps the session (player, trim, scroll) as it is.
                    analysis != null -> SessionScreen(analysis, current, session, onClose = close)
                    current is EditorState.Failed ->
                        MessagePane(translated(current.message), action = stringResource(R.string.action_close), onAction = close)
                    else -> AnalyzingPane((current as? EditorState.Analyzing)?.progress ?: 0f)
                }
            }
        }
    }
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

/**
 * The whole editor on one screen: the session (every track on the timeline, the mic sections,
 * listening per track) with the export's trim, fades, loudness and format below it.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SessionScreen(analysis: EditorAnalysis, state: EditorState, session: SessionHolder, onClose: () -> Unit) {
    val context = LocalContext.current
    val trimDescription = stringResource(R.string.editor_trim_range)
    val duration = analysis.durationMillis.toFloat().coerceAtLeast(1f)
    var trimStart by rememberSaveable(analysis) { mutableFloatStateOf(0f) }
    var trimEnd by rememberSaveable(analysis) { mutableFloatStateOf(duration) }
    var fadeIn by rememberSaveable(analysis) { mutableFloatStateOf(0f) }
    var fadeOut by rememberSaveable(analysis) { mutableFloatStateOf(0f) }
    var target by rememberSaveable(analysis) { mutableStateOf(LoudnessTarget.OFF) }
    var format by rememberSaveable(analysis) { mutableStateOf(RecordingFormat.MP3) }
    val trackCount = analysis.recording.partTracks.size
    var includeTracks by rememberSaveable(analysis) { mutableStateOf(true) }
    var sampleRate by rememberSaveable(analysis) { mutableStateOf<Int?>(null) }
    var sixteenBit by rememberSaveable(analysis) { mutableStateOf(false) }
    // MP3 tops out at 48 kHz (mirrors Mp3Writer::encoderRateFor), so "Original" names the rate the file gets.
    val originalRate = if (format != RecordingFormat.MP3 || analysis.sampleRate in 32_000..48_000) analysis.sampleRate
        else if (analysis.sampleRate % 11_025 == 0) 44_100 else 48_000
    val rateChoices = listOf(48_000, 44_100).filter { it < originalRate }
    val rate = sampleRate?.takeIf { it in rateChoices }
    val canPickDepth = format != RecordingFormat.MP3 && analysis.bitsPerSample >= 24
    val exporting = state is EditorState.Exporting
    val keptMillis = (trimEnd - trimStart).roundToLong()
    // Loudness of the kept range comes from the analysis pass, so this is instant.
    val measured = remember(analysis, trimStart.roundToLong() / 1000, trimEnd.roundToLong() / 1000) {
        analysis.loudnessLufs(trimStart.roundToLong(), trimEnd.roundToLong())
    }
    val gainDb = EditMath.normalizationGainDb(measured, target.lufs)
    val settings = EditSettings(
        trimStartMillis = trimStart.roundToLong(),
        trimEndMillis = trimEnd.roundToLong(),
        fadeInMillis = fadeIn.roundToLong(),
        fadeOutMillis = fadeOut.roundToLong(),
        targetLufs = target.lufs,
        format = format,
        includeTracks = includeTracks,
        sampleRate = rate,
        bitDepth = if (canPickDepth && sixteenBit) 16 else 24
    )
    val names = listOf(stringResource(R.string.session_track_set), stringResource(R.string.mic_editor_lane_set),
        stringResource(R.string.mic_editor_tab_mic), stringResource(R.string.mic_editor_lane_mic))
    val model = remember(analysis) {
        session.model?.takeIf { it.analysis === analysis }
            ?: SessionModel(analysis, names[0], names[1], names[2], names[3]).also { session.model = it }
    }
    MicAutosave(model)
    val changed = trimStart > 0f || trimEnd < duration || fadeIn > 0f || fadeOut > 0f || target != LoudnessTarget.OFF ||
        format != RecordingFormat.MP3 || !includeTracks || rate != null || settings.bitDepth != 24
    SideEffect { session.changed = changed }

    /** Moves one trim edge, from the buttons or the timeline's flags. */
    fun setTrim(start: Boolean, millis: Long) {
        if (exporting) return
        val to = EditMath.trimEdge(start, millis.toFloat(), trimStart, trimEnd, duration)
        if (start) trimStart = to else trimEnd = to
    }

    SessionEditor(model, trimStart.roundToLong(), trimEnd.roundToLong(), ::setTrim, bottomBar = { pause ->
        ExportBar(state, format, keptMillis, onClose) {
            pause()
            model.save(context)
            SetEditor.export(context, analysis, settings)
        }
    }, trim = { listen ->
        EditorSection(stringResource(R.string.editor_trim)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TimeLabel(stringResource(R.string.editor_start), trimStart.roundToLong(), model.tenths)
                TimeLabel(stringResource(R.string.editor_length), keptMillis, model.tenths)
                TimeLabel(stringResource(R.string.editor_end), trimEnd.roundToLong(), model.tenths)
            }
            RangeSlider(
                value = trimStart..trimEnd,
                onValueChange = { range ->
                    trimStart = range.start
                    trimEnd = max(range.endInclusive, range.start + 1000f).coerceAtMost(duration)
                },
                valueRange = 0f..duration,
                enabled = !exporting,
                modifier = Modifier.semantics { contentDescription = trimDescription }
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { setTrim(true, model.playhead.longValue) }, enabled = !exporting,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.editor_set_start), textAlign = TextAlign.Center)
                }
                FilledTonalButton(onClick = { setTrim(false, model.playhead.longValue) }, enabled = !exporting,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.editor_set_end), textAlign = TextAlign.Center)
                }
            }
            Text(stringResource(R.string.editor_trim_hint), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ListenButton(stringResource(R.string.editor_listen_start), Modifier.weight(1f)) { listen(trimStart.roundToLong()) }
                ListenButton(stringResource(R.string.editor_listen_end), Modifier.weight(1f)) {
                    listen(max(trimStart.roundToLong(), trimEnd.roundToLong() - PREVIEW_MILLIS))
                }
            }
            Text(stringResource(R.string.editor_preview_hint),
                style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
    }) {
        EditorSection(stringResource(R.string.editor_fades)) {
            val maxFadeIn = min(10_000f, keptMillis / 2f)
            val maxFadeOut = min(30_000f, keptMillis / 2f)
            SliderRow(stringResource(R.string.editor_fade_in), fadeIn.coerceAtMost(maxFadeIn), 0f..maxFadeIn, !exporting) { fadeIn = it }
            SliderRow(stringResource(R.string.editor_fade_out), fadeOut.coerceAtMost(maxFadeOut), 0f..maxFadeOut, !exporting) { fadeOut = it }
        }
        EditorSection(stringResource(R.string.editor_loudness)) {
            Text(
                measured?.let { stringResource(R.string.editor_selection, it, peakDb(analysis.samplePeak)) }
                    ?: stringResource(R.string.editor_silent),
                style = MaterialTheme.typography.bodyMedium
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LoudnessTarget.entries.forEach { option ->
                    FilterChip(selected = target == option, onClick = { target = option }, enabled = !exporting,
                        label = { Text(stringResource(option.label, option.lufs?.toInt() ?: 0)) })
                }
            }
            Text(stringResource(target.hint), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            if (target.lufs != null && measured != null) {
                Text(stringResource(R.string.editor_level_change, gainDb),
                    style = MaterialTheme.typography.bodyMedium, color = AccentGreen)
            }
        }
        EditorSection(stringResource(R.string.editor_save_as)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(RecordingFormat.MP3 to "MP3 320 kbps", RecordingFormat.WAV to "WAV", RecordingFormat.FLAC to "FLAC")
                    .forEach { (option, label) ->
                        FilterChip(selected = format == option, onClick = { format = option }, enabled = !exporting,
                            label = { Text(label) })
                    }
            }
            Text(stringResource(R.string.editor_sample_rate), style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (listOf(null) + rateChoices).forEach { option ->
                    FilterChip(selected = rate == option, onClick = { sampleRate = option }, enabled = !exporting,
                        label = { Text(option?.let(::kiloHertz) ?: stringResource(R.string.editor_original_rate, kiloHertz(originalRate))) })
                }
            }
            if (canPickDepth) {
                Text(stringResource(R.string.editor_bit_depth), style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(false to "24-bit", true to "16-bit").forEach { (option, label) ->
                        FilterChip(selected = sixteenBit == option, onClick = { sixteenBit = option }, enabled = !exporting,
                            label = { Text(label) })
                    }
                }
            }
            Text(stringResource(R.string.editor_cdj_hint),
                style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            Text(stringResource(R.string.editor_saved_in, SetEditor.editedName(analysis.recording.title, format)),
                style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            if (trackCount > 0) {
                FilterChip(selected = includeTracks, onClick = { includeTracks = !includeTracks }, enabled = !exporting,
                    label = { Text(pluralStringResource(R.plurals.editor_also_trim, trackCount, trackCount)) })
                Text(stringResource(R.string.editor_tracks_hint),
                    style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }
    }
}

/** Export, its progress, or the saved edit with share and done. */
@Composable
private fun ExportBar(state: EditorState, format: RecordingFormat, keptMillis: Long, onClose: () -> Unit, onExport: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    Surface(color = SurfaceDark, shadowElevation = 8.dp) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (state) {
                is EditorState.Exporting -> {
                    Text(stringResource(R.string.editor_exporting, (state.progress * 100).toInt()), style = MaterialTheme.typography.labelLarge)
                    LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(onClick = SetEditor::cancel, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.editor_cancel_export))
                    }
                }
                is EditorState.Exported -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.CheckCircle, null, tint = AccentGreen)
                        Text(stringResource(R.string.editor_saved, state.displayName), style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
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
                    TextButton(onClick = SetEditor::backToEditing) { Text(stringResource(R.string.editor_another)) }
                }
                else -> {
                    if (state is EditorState.Failed) {
                        Text(translated(state.message), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    Button(
                        onClick = onExport,
                        enabled = keptMillis >= 1000,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    ) { Text(stringResource(R.string.editor_export, format.name)) }
                }
            }
        }
    }
}

@Composable
internal fun EditorSection(title: String, content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = SurfaceDark) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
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
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, enabled: Boolean,
                      onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(if (value < 50f) stringResource(R.string.editor_off) else String.format(Locale.US, "%.1f s", value / 1000f),
                style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace)
        }
        val description = stringResource(R.string.editor_length_description, label)
        Slider(value, onChange, enabled = enabled && range.endInclusive > 0f,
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
