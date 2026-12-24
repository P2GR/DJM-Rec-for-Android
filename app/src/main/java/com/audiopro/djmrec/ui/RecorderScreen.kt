package com.audiopro.djmrec.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.audiopro.djmrec.R
import com.audiopro.djmrec.translated
import com.audiopro.djmrec.audio.*
import com.audiopro.djmrec.ui.components.*
import com.audiopro.djmrec.ui.theme.*
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Fixed recording workspace; detailed controls live in a sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecorderScreen(viewModel: MainViewModel, onOpenLibrary: () -> Unit = {}) {
    val device by viewModel.deviceState.collectAsState()
    val state by viewModel.recordingState.collectAsState()
    val saving by viewModel.saving.collectAsState()
    val levels by viewModel.levels.collectAsState()
    val elapsed by viewModel.elapsedMillis.collectAsState()
    val awaitingAudio by viewModel.awaitingAudio.collectAsState()
    val limiterNow by viewModel.limiterReductionDb.collectAsState()
    // A kick sets the limiter off for a moment: keep its warning up between beats, like the clip light of the meters.
    var limiterReduction by remember { mutableFloatStateOf(0f) }
    val limiterWarning = if (limiterNow >= 3f) limiterNow else 0f
    LaunchedEffect(limiterWarning) {
        if (limiterWarning == 0f) delay(1_500)
        limiterReduction = limiterWarning
    }
    val waveform by viewModel.waveformEnabled.collectAsState()
    val smooth by viewModel.smoothWaveform.collectAsState()
    val confirmStop by viewModel.confirmStop.collectAsState()
    val health by viewModel.recordingHealth.collectAsState()
    val format by viewModel.selectedFormat.collectAsState()
    val gain by viewModel.recordingGainDb.collectAsState()
    val saved by viewModel.lastSaved.collectAsState()
    val advanced by viewModel.advancedMode.collectAsState()
    val multitrackActive by viewModel.multitrackActive.collectAsState()
    val multitrackTracks by viewModel.multitrackTracks.collectAsState()
    var setupOpen by rememberSaveable { mutableStateOf(false) }
    var stopPrompt by rememberSaveable { mutableStateOf(false) }
    var detailsOpen by rememberSaveable { mutableStateOf(false) }
    var inputsOpen by rememberSaveable { mutableStateOf(false) }
    // Hoisted to the view model so MainScreen can hide the app chrome for true fullscreen.
    var powerSave by viewModel.powerSaveActive
    val connectionNotice by viewModel.connectionNotice.collectAsState()
    val context = LocalContext.current
    val active = state is RecordingState.Recording || state is RecordingState.Paused
    val markers by viewModel.markerCount.collectAsState()
    val phoneMic by viewModel.phoneMicState.collectAsState()
    val phoneMicOn by viewModel.phoneMic.collectAsState()
    val micLane = active && phoneMic !is PhoneMicState.Off
    val signal = levels.recentPeakDb > -55
    // Keep-awake is owned by MainActivity (window flag) so it holds on every screen while a
    // recording is active; this screen no longer toggles it.
    if (inputsOpen) InputPicker(viewModel) { inputsOpen = false }
    if (setupOpen) SlidingSheet({ setupOpen = false }) { close ->
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.recorder_setup_title), style = MaterialTheme.typography.headlineSmall)
            RecordingSetupControls(viewModel)
            Button(onClick = close, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_done)) }
        }
    }
    if (stopPrompt) StopRecordingDialog(active, { stopPrompt = false }) { stopPrompt = false; powerSave = false; viewModel.stopRecording() }
    if (detailsOpen) AlertDialog(onDismissRequest = { detailsOpen = false }, title = { Text(stringResource(R.string.recorder_input_status)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text((state as? RecordingState.Error)?.message?.let { translated(it) } ?: health.text())
            Text(device?.allInOneProfile?.let { stringResource(it.setupHint) } ?: device?.pioneerMixerProfile?.let {
                if (it.isHardwareConfirmed) stringResource(R.string.recorder_confirmed_on, it.displayName)
                else stringResource(R.string.recorder_validation_pending, it.displayName)
            } ?: stringResource(R.string.recorder_cable_hint))
            if (health.freeBytes in 1 until Long.MAX_VALUE)
                Text(stringResource(R.string.recorder_free_space, health.freeBytes / 1_073_741_824.0))
        } }, confirmButton = { TextButton(onClick = { detailsOpen = false }) { Text(stringResource(R.string.action_ok)) } })
    val reducedMotion = rememberReducedMotion()
    val inputHeader: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(if (device != null) AccentGreen else TextSecondary, CircleShape))
            Column(Modifier.weight(1f).heightIn(min = 48.dp).clickable { inputsOpen = true }.padding(horizontal = 10.dp),
                verticalArrangement = Arrangement.Center) {
                Text(device?.productName ?: stringResource(R.string.recorder_connect_mixer), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium)
                Text(device?.let { "${it.preferredSampleRate / 1000f} kHz / ${it.bitResolution}-bit / USB" }
                    ?: stringResource(R.string.recorder_usb_audio_input), style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            }
            IconButton(onClick = { powerSave = true }) {
                Icon(Icons.Default.BatterySaver, stringResource(R.string.recorder_power_saving))
            }
            IconButton(onClick = { inputsOpen = true }) {
                Icon(Icons.Default.Usb, stringResource(R.string.recorder_choose_input))
            }
            FilledTonalIconButton(onClick = { setupOpen = true }) { Icon(Icons.Default.Tune, stringResource(R.string.recorder_setup_title)) }
        }
    }
    val signalPanel: @Composable () -> Unit = {
        Surface(Modifier.fillMaxSize(), shape = RoundedCornerShape(20.dp), color = SurfaceDark) {
            BoxWithConstraints(Modifier.padding(12.dp)) {
                val compact = maxHeight < 160.dp
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) {
                        val label = stringResource(when {
                            saving -> R.string.recorder_status_saving
                            state is RecordingState.Recording -> R.string.recorder_status_rec
                            state is RecordingState.Paused -> R.string.recorder_status_paused
                            state is RecordingState.Preparing -> R.string.recorder_status_arming
                            state is RecordingState.Monitoring -> if (signal) R.string.recorder_status_input_live else R.string.recorder_status_no_signal
                            else -> R.string.recorder_status_standby
                        })
                        AnimatedContent(targetState = label to active, label = "captureStatus",
                            transitionSpec = { DjmRecMotion.fadeTransform(reduced = reducedMotion) using SizeTransform(clip = false) }) { (status, red) ->
                            Text(status, color = if (red) AccentRed else AccentGreen,
                                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        }
                        // Read from the waveform, so only where that shows.
                        if (waveform && !compact) Tempo(viewModel)
                        else Text(stringResource(if (advanced && device != null) R.string.recorder_mode_multitrack else R.string.recorder_mode_meters),
                            style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                    AnimatedContent(advanced && device != null && !compact, Modifier.fillMaxWidth().weight(1f),
                        transitionSpec = {
                            val fade = DjmRecMotion.fadeTransform(reduced = reducedMotion)
                            // Lanes lose their tracks before they could fade out, and would show their "single pair" text.
                            if (targetState) fade else fade.targetContentEnter togetherWith fadeOut(snap())
                        }, label = "lanes") { lanes ->
                    if (lanes) {
                        // Advanced mode: one lane per input pair; the master lane carries the set's meter.
                        MultitrackPanel(viewModel, onOpenSetup = { setupOpen = true }, modifier = Modifier.fillMaxSize())
                    } else Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (waveform && !compact) {
                            LiveRgbWaveform(viewModel.waveformBins, viewModel.beats, Modifier.fillMaxWidth().weight(1f), smooth = smooth,
                                active = state is RecordingState.Monitoring || active, onVisible = viewModel::setWaveformVisible)
                            // The lanes stop the waveform when they have faded out, which is after this one started it.
                            LaunchedEffect(transition.currentState) { viewModel.setWaveformVisible(true) }
                        } else if (!compact) Spacer(Modifier.weight(1f))
                        StereoVuMeter(levels)
                    }
                    }
                }
            }
        }
    }
    // The mic's lane grows in under the waveform, which shrinks along with it.
    val signals: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier) {
            Box(Modifier.weight(1f)) { signalPanel() }
            AnimatedVisibility(micLane) { PhoneMicLane(phoneMic, Modifier.padding(top = 8.dp)) }
        }
    }
    val transport: @Composable (Boolean) -> Unit = { compact ->
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val failedTracks by viewModel.failedTracks.collectAsState()
        val tracksFailed = if (active && failedTracks.isNotEmpty()) pluralStringResource(R.plurals.recorder_tracks_failed, failedTracks.size,
            failedTracks.sorted().joinToString(", ") { "${it + 1}" }) else null
        val secondsLeft by viewModel.secondsLeft.collectAsState()
        val timeLeft = recordingTimeLeft(secondsLeft)
        if (!compact) {
            val healthText = listOfNotNull(health.text(), timeLeft).joinToString(" · ")
            val healthy = health.level == RecordingHealthLevel.GOOD || health.level == RecordingHealthLevel.SILENCE
            val message = when {
                saving -> stringResource(R.string.recorder_finalizing)
                state is RecordingState.Error -> translated((state as RecordingState.Error).message)
                active && (levels.left.isClipping || levels.right.isClipping) -> stringResource(R.string.recorder_clipping)
                active && limiterReduction >= 3f -> stringResource(R.string.recorder_limiter, limiterReduction)
                tracksFailed != null && healthy -> tracksFailed
                state is RecordingState.Recording && awaitingAudio && healthy -> stringResource(R.string.recorder_waiting_audio)
                active -> healthText
                device == null -> connectionNotice ?: stringResource(R.string.recorder_connect_hint)
                else -> healthText
            }
            val attention = saving || state is RecordingState.Error || tracksFailed != null ||
                (active && (levels.left.isClipping || levels.right.isClipping || limiterReduction >= 3f)) ||
                health.level == RecordingHealthLevel.LOW_BATTERY || health.level == RecordingHealthLevel.OVERHEATING
            Surface(shape = RoundedCornerShape(14.dp), color = SurfaceVariantDark.copy(alpha = 0.5f)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { detailsOpen = true }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(if (attention) Icons.Default.WarningAmber else Icons.Default.Info, null,
                        Modifier.size(18.dp), tint = if (attention) AccentAmber else TextSecondary)
                    FadingText(message, MaterialTheme.typography.bodySmall, TextSecondary, Modifier.weight(1f), maxLines = 2, atOnce = attention)
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp), tint = TextSecondary)
                }
            }
        }
        Column {
            Text(elapsedText(elapsed), style = MaterialTheme.typography.headlineLarge.copy(fontFamily = FontFamily.Monospace))
            val armedTracks = if (multitrackActive) multitrackTracks.count { it.armed } else 0
            // Landscape has no status line and little height: failed tracks take the format's place.
            if (!compact || tracksFailed == null) Text(listOfNotNull("${format.name} / ${if (gain > 0) "+" else ""}$gain dB",
                if (armedTracks > 0) pluralStringResource(R.plurals.recorder_extra_tracks, armedTracks, armedTracks) else null,
                // Before Record too, so it is clear the mic will run; while recording its own lane says so.
                if (phoneMicOn && !micLane) "+" + stringResource(R.string.mic_editor_tab_mic) else null
            ).joinToString(" / "), style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            if (compact) (tracksFailed ?: timeLeft)?.let {
                Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                    color = if (tracksFailed != null) AccentAmber else TextSecondary)
            }
        }
        AnimatedContent(
            targetState = active,
            transitionSpec = { DjmRecMotion.fadeTransform(reduced = reducedMotion) },
            label = "transport"
        ) { transportActive ->
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (transportActive) {
            // Track boundaries for the cue sheet and YouTube chapters; the audio is not split.
            OutlinedButton(onClick = viewModel::addTrackMarker, enabled = state is RecordingState.Recording && !saving,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Icon(Icons.Default.BookmarkAdd, null)
                Text(" " + if (markers == 0) stringResource(R.string.recorder_mark_track) else stringResource(R.string.recorder_mark_track_count, markers))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (transportActive) {
                OutlinedButton(onClick = { if (state is RecordingState.Paused) viewModel.resumeRecording() else viewModel.pauseRecording() },
                    enabled = !saving, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                    Icon(if (state is RecordingState.Paused) Icons.Default.PlayArrow else Icons.Default.Pause, null)
                    Text(stringResource(if (state is RecordingState.Paused) R.string.action_resume else R.string.action_pause))
                }
                Button(onClick = { if (confirmStop) stopPrompt = true else viewModel.stopRecording() }, enabled = !saving,
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                    if (saving) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Default.Stop, null)
                    Text(" " + stringResource(if (saving) R.string.recorder_saving else R.string.recorder_save_set))
                }
            } else {
                val withMicrophone = rememberMicrophoneAccess()
                Button(onClick = { withMicrophone(viewModel::startRecording) }, enabled = device != null && state !is RecordingState.Preparing && !saving,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = BackgroundDark)) {
                    if (state is RecordingState.Preparing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Default.FiberManualRecord, null)
                    Text(" " + stringResource(if (state is RecordingState.Preparing) R.string.recorder_arming else R.string.recorder_record_set), fontWeight = FontWeight.Bold)
                }
            }
        }
        }
        }
        }
    }
    // Power saving replaces the whole workspace: the waveform/meters leave composition (which
    // also stops the native waveform analyzer) while capture keeps running untouched.
    AnimatedContent(
        targetState = powerSave,
        // No size animation: while the bars slide back it is taller than the space left, which pushes the page under the top bar.
        transitionSpec = { DjmRecMotion.fadeTransform(reduced = reducedMotion) using null },
        label = "powerSave"
    ) { powerSaveOn ->
    if (powerSaveOn) {
        PowerSaveOverlay(
            recording = active,
            saving = saving,
            elapsedMillis = elapsed,
            onStop = {
                if (confirmStop) stopPrompt = true
                else { powerSave = false; viewModel.stopRecording() }
            },
            onClose = { powerSave = false }
        )
    } else BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (maxWidth >= 600.dp && maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1.2f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    inputHeader()
                    signals(Modifier.weight(1f))
                }
                Column(Modifier.weight(1f).align(Alignment.CenterVertically)) { transport(true) }
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                inputHeader()
                signals(Modifier.weight(1f))
                transport(false)
            }
        }
    }
    }
    saved?.let { recording ->
        AlertDialog(onDismissRequest = viewModel::dismissSavedRecording,
            title = { Text(stringResource(if (recording.notice != null) R.string.recorder_stopped_title else R.string.recorder_saved_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(listOfNotNull(recording.notice,
                    "${recording.name}\n${elapsedText(recording.durationMillis)} / Music/DJMRec",
                    recording.alsoSaved?.let { stringResource(R.string.recorder_mp3_copy, it) },
                    recording.tracksFolder?.takeIf { recording.tracksSaved > 0 }?.let {
                        pluralStringResource(R.plurals.recorder_track_files, recording.tracksSaved, recording.tracksSaved, it)
                    },
                    recording.tracksFolder?.takeIf { recording.phoneMicSaved }?.let { stringResource(R.string.phone_mic_saved, it) },
                    recording.silentTracks.keys.takeIf { it.isNotEmpty() }?.let {
                        pluralStringResource(R.plurals.recorder_silent_tracks, it.size, it.joinToString(", "))
                    }
                ).joinToString("\n\n"))
                if (recording.silentTracks.isNotEmpty()) OutlinedButton(onClick = viewModel::deleteSilentTracks) {
                    Text(pluralStringResource(R.plurals.recorder_delete_silent, recording.silentTracks.size, recording.silentTracks.size))
                }
                }
            },
            confirmButton = { TextButton(onClick = { viewModel.dismissSavedRecording(); onOpenLibrary() }) { Text(stringResource(R.string.recorder_open_sets)) } },
            dismissButton = { TextButton(onClick = viewModel::dismissSavedRecording) { Text(stringResource(R.string.action_done)) } })
    }
}

/** Asks before a set is finished and saved; the camera view asks the same. */
@Composable
internal fun StopRecordingDialog(active: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    // A recording can end by itself while this asks, such as when the mixer is unplugged.
    LaunchedEffect(active) { if (!active) onDismiss() }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.recorder_stop_title)) }, text = { Text(stringResource(R.string.recorder_stop_detail)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.action_stop_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.recorder_keep_recording)) } })
}

@Composable
internal fun RecordingSetupControls(viewModel: MainViewModel) {
    val live by viewModel.liveStreamState.collectAsState()
    val device by viewModel.deviceState.collectAsState()
    val state by viewModel.recordingState.collectAsState()
    val saving by viewModel.saving.collectAsState()
    val format by viewModel.selectedFormat.collectAsState()
    val gain by viewModel.recordingGainDb.collectAsState()
    val pair by viewModel.usbChannelOffset.collectAsState()
    val enabled = !saving && !live.isActive && (state is RecordingState.Idle || state is RecordingState.Monitoring || state is RecordingState.Error)
    // What unfolds sits in one item with the row it belongs to, and holds its own gap, so the rest moves along smoothly.
    Column {
        AnimatedVisibility(!enabled) {
            Text(stringResource(R.string.recorder_settings_locked), Modifier.padding(bottom = 12.dp),
                style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        Text(stringResource(R.string.recorder_file_format), style = MaterialTheme.typography.titleSmall)
    }
    Column {
        FormatSelector(format, viewModel.availableFormats, enabled, viewModel::selectFormat)
        Unfolding(format.takeIf { it != RecordingFormat.MP3 }) { master ->
            val mp3Copy by viewModel.mp3Copy.collectAsState()
            Row(Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.recorder_mp3_copy_title), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.recorder_mp3_copy_detail, master.name),
                        style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                Switch(mp3Copy, viewModel::setMp3Copy, enabled = enabled)
            }
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.recorder_gain, "${if (gain > 0) "+" else ""}$gain"), modifier = Modifier.weight(1f))
        TextButton(onClick = { viewModel.setRecordingGainDb(0) }, enabled = enabled) { Text(stringResource(R.string.action_reset_gain)) }
    }
    val gainDescription = stringResource(R.string.recorder_gain_description)
    Slider(gain.toFloat(), { viewModel.setRecordingGainDb(it.toInt()) }, enabled = enabled,
        valueRange = 0f..12f, steps = 11, modifier = Modifier.semantics { contentDescription = gainDescription })
    Text(stringResource(R.string.recorder_gain_hint), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
    val phoneMic by viewModel.phoneMic.collectAsState()
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.phone_mic_setting_title), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.phone_mic_setting_detail),
                    style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            Switch(phoneMic, viewModel::setPhoneMic, enabled = enabled)
        }
        AnimatedVisibility(phoneMic) {
            Text(stringResource(R.string.phone_mic_setting_note), Modifier.padding(top = 12.dp),
                style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
    }
    val advanced by viewModel.advancedMode.collectAsState()
    val multitrackCapable = device?.let { it.requiresIsoCapture && MultitrackLayout.isAvailable(it.channelCount) }
    HorizontalDivider(color = OutlineSubtle)
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.recorder_advanced), style = MaterialTheme.typography.bodyMedium)
                Text(
                    when (multitrackCapable) {
                        false -> stringResource(R.string.recorder_advanced_single_pair)
                        else -> stringResource(R.string.recorder_advanced_detail)
                    },
                    style = MaterialTheme.typography.bodySmall, color = TextSecondary
                )
            }
            val advancedDescription = stringResource(R.string.recorder_advanced_description)
            Switch(advanced, viewModel::setAdvancedMode, enabled = enabled,
                modifier = Modifier.semantics { contentDescription = advancedDescription })
        }
        AnimatedVisibility(advanced && multitrackCapable == true) {
            Text(stringResource(R.string.recorder_track_files_note), Modifier.padding(top = 12.dp),
                style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
    }
    if (device?.requiresIsoCapture == true) {
        FadingText(stringResource(if (advanced) R.string.recorder_master_pair else R.string.recorder_stereo_pair),
            MaterialTheme.typography.titleSmall, LocalContentColor.current)
        ChannelPairSelector(pair, device!!.channelCount / 2, enabled, viewModel::setUsbChannelOffset)
        FadingText(when {
            advanced -> stringResource(R.string.recorder_pair_auto_advanced)
            else -> device?.allInOneProfile?.recordChannelOffset?.let { stringResource(R.string.recorder_pair_auto_return, it + 1, it + 2) }
                ?: if (device?.pioneerMixerProfile == null) stringResource(R.string.recorder_pair_auto_default)
                else stringResource(R.string.recorder_pair_auto_pioneer)
        }, MaterialTheme.typography.bodySmall, TextSecondary)
    }
}

/** The tempo of the incoming sound; dashes until the beat is sure, as on a CDJ. */
@Composable
private fun Tempo(viewModel: MainViewModel) {
    val bpm by remember(viewModel) {
        viewModel.beats.map { beats -> beats?.takeIf { it.sure }?.let { String.format(Locale.US, "%.1f", it.bpm) } }.distinctUntilChanged()
    }.collectAsState(null)
    Row(if (bpm == null) Modifier.clearAndSetSemantics { } else Modifier.semantics(mergeDescendants = true) { },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text((bpm ?: "--.-").padStart(5), style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace),
            fontWeight = FontWeight.Bold, color = if (bpm == null) TextSecondary else TextPrimary)
        Text("BPM", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
    }
}

/**
 * The phone mic while a set records with it: amber like the other attention-but-not-recording
 * accents, status and a one-bar meter, under the signal panel.
 */
@Composable
private fun PhoneMicLane(mic: PhoneMicState, modifier: Modifier) {
    val recording = mic as? PhoneMicState.Recording
    val status = when (mic) {
        is PhoneMicState.Recording -> stringResource(R.string.phone_mic_status_recording)
        is PhoneMicState.Paused -> stringResource(if (mic.silenced) R.string.phone_mic_status_silenced else R.string.phone_mic_status_paused)
        is PhoneMicState.Failed -> stringResource(R.string.phone_mic_status_failed, stringResource(mic.reason.text))
        PhoneMicState.Off -> ""
    }
    // Typographic minus (U+2212) in the readout.
    val level = recording?.let { "${it.peakDb.roundToInt()} dB".replace('-', '\u2212') }
    val levelDescription = stringResource(R.string.phone_mic_level_description, level ?: "\u221260 dB")
    val attention = mic is PhoneMicState.Failed || (mic as? PhoneMicState.Paused)?.silenced == true
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = SurfaceDark) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Mic, null, Modifier.size(16.dp), tint = AccentAmber)
                Text(stringResource(R.string.phone_mic_lane), color = AccentAmber,
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                // Announced on state changes only; the level is on the meter below.
                Text(listOfNotNull(status, level).joinToString(" · "), Modifier.weight(1f).semantics {
                    contentDescription = status
                    liveRegion = LiveRegionMode.Polite
                }, style = MaterialTheme.typography.labelMedium, color = if (attention) AccentAmber else TextSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            MonoTrackMeter(recording?.let { ChannelLevel(it.peakDb, it.rmsDb, isClipping = it.peakDb > -0.1f) } ?: ChannelLevel(-60f, -60f, false),
                Modifier.fillMaxWidth().height(8.dp).semantics { contentDescription = levelDescription })
        }
    }
}

/** [RecordingHealth.message] in the app language. */
@Composable
internal fun RecordingHealth.text(): String = if (textRes != 0) stringResource(textRes, textArg) else translated(message)

internal fun elapsedText(millis: Long): String {
    val seconds = millis.coerceAtLeast(0) / 1000
    return String.format(Locale.US, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
}
