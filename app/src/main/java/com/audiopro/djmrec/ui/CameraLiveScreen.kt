package com.audiopro.djmrec.ui

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.SystemClock
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.audiopro.djmrec.R
import com.audiopro.djmrec.audio.RecordingState
import com.audiopro.djmrec.translated
import com.audiopro.djmrec.streaming.LivePlatform
import com.audiopro.djmrec.streaming.LiveStreamStatus
import com.audiopro.djmrec.streaming.YouTubeBroadcastStatus
import com.audiopro.djmrec.ui.components.StereoVuMeter
import com.audiopro.djmrec.ui.theme.AccentAmber
import com.audiopro.djmrec.ui.theme.AccentRed
import com.audiopro.djmrec.ui.theme.DjmRecMotion
import com.audiopro.djmrec.ui.theme.rememberReducedMotion
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Landscape controls column; the camera picture gets the rest of the width. */
private val SIDE_PANEL_WIDTH = 280.dp

/** These Compose overlays are local UI siblings of the camera surface, never encoder filters. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CameraLiveScreen(viewModel: MainViewModel) {
    val live by viewModel.liveStreamState.collectAsState()
    val youtube by viewModel.youtubeBroadcastState.collectAsState()
    val recording by viewModel.recordingState.collectAsState()
    val recordingActive = recording is RecordingState.Recording || recording is RecordingState.Paused
    val elapsed by viewModel.elapsedMillis.collectAsState()
    val gain by viewModel.recordingGainDb.collectAsState()
    val saving by viewModel.saving.collectAsState()
    val askBeforeStop by viewModel.confirmStop.collectAsState()
    var stopPrompt by rememberSaveable { mutableStateOf(false) }
    var confirmEnd by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var grid by rememberSaveable { mutableStateOf(false) }
    var awake by rememberSaveable { mutableStateOf(true) }
    var controlsShown by rememberSaveable { mutableStateOf(true) }
    val reducedMotion = rememberReducedMotion()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val view = LocalView.current
    val context = LocalContext.current
    val resources = LocalResources.current

    fun openUrl(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }
    fun shareUrl(url: String) {
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, resources.getString(R.string.live_share_text, url))
        }
        runCatching { context.startActivity(Intent.createChooser(share, resources.getString(R.string.live_share_broadcast))) }
    }

    // True fullscreen camera while a set is running; an edge swipe still reveals system bars.
    DisposableEffect(context) {
        val activity = context as? Activity
        val controller = activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }
    DisposableEffect(view, awake) {
        val previous = view.keepScreenOn
        view.keepScreenOn = awake
        onDispose { view.keepScreenOn = previous }
    }
    LaunchedEffect(Unit) { while (true) { now = SystemClock.elapsedRealtime(); delay(1000) } }
    // Back leaves the console WITHOUT ending the stream — the console is a view on a running
    // service stream. Ending the stream is always the explicit red button.
    BackHandler {
        when {
            settings -> settings = false
            !controlsShown -> controlsShown = true
            else -> viewModel.cameraConsoleOpen.value = false
        }
    }
    val liveTime = cameraTime(if (live.startedAtMillis > 0) now - live.startedAtMillis else 0)
    val platformName = live.platform?.label?.let { translated(it) }.orEmpty()
    val signedGain = if (gain > 0) "+$gain" else "$gain"

    val statusPanel: @Composable () -> Unit = {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically) {
            FlowRow(itemVerticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Leaves this view while the stream keeps running: only the red End stream button stops the show.
                IconButton(onClick = { viewModel.cameraConsoleOpen.value = false }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.camera_exit))
                }
                LiveDot(live.status)
                Text(
                    when {
                        live.status == LiveStreamStatus.LIVE && live.localOnly -> stringResource(R.string.camera_rec_phone)
                        live.status == LiveStreamStatus.LIVE -> stringResource(R.string.camera_live_on, platformName)
                        else -> live.status.text()
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(liveTime, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelMedium)
            }
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                youtube.viewerCount?.let { count ->
                    Surface(shape = RoundedCornerShape(50), color = Color.White.copy(alpha = 0.14f)) {
                        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Default.Visibility, stringResource(R.string.camera_watching),
                                modifier = Modifier.size(14.dp))
                            Text(formatViewerCount(count), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                youtube.watchUrl?.let { url ->
                    IconButton(onClick = { shareUrl(url) }) {
                        Icon(Icons.Default.Share, stringResource(R.string.camera_share_link))
                    }
                }
                IconButton(onClick = { controlsShown = false }) {
                    Icon(Icons.Default.Fullscreen, stringResource(R.string.camera_hide_controls))
                }
            }
        }
        CameraAudioMeter(viewModel)
        // Quiet while all is well: a line here means there is something to know.
        when {
            live.cameraLost -> stringResource(R.string.camera_taken)
            live.overheated -> stringResource(R.string.camera_overheating)
            live.status != LiveStreamStatus.LIVE -> translated(live.message)
            live.localOnly -> live.videoMessage?.let { translated(it) }
            live.platform == LivePlatform.YOUTUBE && youtube.status != YouTubeBroadcastStatus.LIVE -> translated(youtube.message)
            youtube.healthIssues.isNotEmpty() -> youtube.healthIssues.first()
            else -> live.videoMessage?.let { translated(it) }
        }?.let { Text(it, style = MaterialTheme.typography.labelMedium, maxLines = 2) }
    }
    val controlsPanel: @Composable () -> Unit = {
        // The recording and its button stay together, so its Stop is not taken for ending the stream.
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically) {
            Text(when (recording) {
                is RecordingState.Recording -> stringResource(R.string.camera_rec_time, cameraTime(elapsed))
                is RecordingState.Paused -> stringResource(R.string.camera_paused_time, cameraTime(elapsed))
                else -> stringResource(R.string.camera_not_recording)
            }, fontFamily = FontFamily.Monospace.takeIf { recordingActive }, style = MaterialTheme.typography.labelLarge)
            OutlinedButton(
                onClick = {
                    if (!recordingActive) viewModel.startRecording()
                    else if (askBeforeStop) stopPrompt = true
                    else viewModel.stopRecording()
                },
                enabled = !saving && (recordingActive || recording is RecordingState.Monitoring),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
            ) {
                Icon(if (recordingActive) Icons.Default.Stop else Icons.Default.FiberManualRecord, null)
                Text(" " + stringResource(if (recordingActive) R.string.action_stop else R.string.camera_rec))
            }
        }
        Text(listOfNotNull(
            stringResource(R.string.camera_gain, signedGain),
            "${live.bitrateBitsPerSecond / 1000} kbps".takeIf { !live.localOnly },
            stringResource(R.string.camera_saving_video).takeIf { live.recordingVideo }
        ).joinToString(" · "), style = MaterialTheme.typography.labelMedium)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
            verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = viewModel::switchLiveCamera, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.Cameraswitch, stringResource(R.string.camera_switch))
            }
            Button(onClick = { confirmEnd = true }, enabled = live.status != LiveStreamStatus.ENDING,
                colors = ButtonDefaults.buttonColors(containerColor = AccentRed)) {
                Icon(Icons.Default.Stop, null); Text(stringResource(if (live.localOnly) R.string.live_stop_video else R.string.live_end_stream))
            }
            IconButton(onClick = { settings = true }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.Settings, stringResource(R.string.camera_stream_controls))
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // Landscape puts the controls in a column beside the picture, never over it.
        // It only fades: a sliding column would resize the camera surface on every frame.
        val sidePanel = landscape && controlsShown
        val appear = fadeIn(tween(if (reducedMotion) DjmRecMotion.FAST else DjmRecMotion.BASE))
        val vanish = fadeOut(tween(if (reducedMotion) DjmRecMotion.FAST else DjmRecMotion.EXIT))
        Box(Modifier.fillMaxSize().padding(end = if (sidePanel) SIDE_PANEL_WIDTH else 0.dp)) {
            AndroidView(
                factory = {
                    SurfaceView(it).apply {
                        // The surface goes when the app is hidden and comes back with it.
                        holder.addCallback(object : SurfaceHolder.Callback {
                            override fun surfaceCreated(holder: SurfaceHolder) = Unit
                            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) =
                                viewModel.attachLivePreview(this@apply)
                            override fun surfaceDestroyed(holder: SurfaceHolder) = viewModel.detachLivePreview(this@apply)
                        })
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
            if (grid) Canvas(Modifier.fillMaxSize()) {
                for (i in 1..2) {
                    drawLine(Color.White.copy(alpha = 0.35f), Offset(size.width * i / 3, 0f), Offset(size.width * i / 3, size.height))
                    drawLine(Color.White.copy(alpha = 0.35f), Offset(0f, size.height * i / 3), Offset(size.width, size.height * i / 3))
                }
            }
            // Tapping the picture hides or shows the controls, so the whole preview can be checked.
            val previewDescription = stringResource(R.string.camera_preview)
            Box(Modifier.fillMaxSize()
                .clickable(interactionSource = null, indication = null,
                    onClickLabel = stringResource(if (controlsShown) R.string.camera_hide_controls else R.string.camera_show_controls)) {
                    controlsShown = !controlsShown
                }
                .semantics { contentDescription = previewDescription })
        }
        AnimatedVisibility(!controlsShown, Modifier.align(Alignment.TopStart), enter = appear, exit = vanish) {
            Surface(Modifier.padding(12.dp),
                color = Color.Black.copy(alpha = 0.78f), contentColor = Color.White, shape = RoundedCornerShape(50)) {
                Row(Modifier.clickable(role = Role.Button) { controlsShown = true }
                    .heightIn(min = 48.dp).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LiveDot(live.status)
                    Text(liveTime, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelMedium)
                    Icon(Icons.Default.FullscreenExit, null, Modifier.size(18.dp))
                    Text(stringResource(R.string.camera_show_controls), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        if (landscape) AnimatedVisibility(controlsShown, Modifier.align(Alignment.CenterEnd), enter = appear, exit = vanish) {
            Surface(Modifier.width(SIDE_PANEL_WIDTH).fillMaxHeight(),
                color = Color.Black, contentColor = Color.White) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    statusPanel()
                    controlsPanel()
                }
            }
        } else {
            AnimatedVisibility(controlsShown, Modifier.align(Alignment.TopCenter),
                enter = if (reducedMotion) appear else appear + slideInVertically { -it / 2 },
                exit = if (reducedMotion) vanish else vanish + slideOutVertically { -it / 2 }) {
                Surface(Modifier.fillMaxWidth().padding(12.dp),
                    color = Color.Black.copy(alpha = 0.78f), contentColor = Color.White,
                    shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { statusPanel() }
                }
            }
            AnimatedVisibility(controlsShown, Modifier.align(Alignment.BottomCenter),
                enter = if (reducedMotion) appear else appear + slideInVertically { it / 2 },
                exit = if (reducedMotion) vanish else vanish + slideOutVertically { it / 2 }) {
                Surface(Modifier.fillMaxWidth().padding(12.dp),
                    color = Color.Black.copy(alpha = 0.78f), contentColor = Color.White,
                    shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { controlsPanel() }
                }
            }
        }
    }
    if (stopPrompt) StopRecordingDialog(recordingActive, { stopPrompt = false }) { stopPrompt = false; viewModel.stopRecording() }
    if (confirmEnd) EndLiveDialog(live, { confirmEnd = false }) { confirmEnd = false; viewModel.stopLiveStream() }
    if (settings) ModalBottomSheet(onDismissRequest = { settings = false }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.camera_broadcast), style = MaterialTheme.typography.titleLarge)
            Text("$platformName · ${if (live.status == LiveStreamStatus.LIVE) stringResource(R.string.camera_live_now) else live.status.text()}")
            youtube.viewerCount?.let { count ->
                Text(stringResource(R.string.live_watching_now, formatViewerCount(count)), style = MaterialTheme.typography.titleMedium)
            }
            youtube.healthIssues.forEach { issue ->
                Text(issue, style = MaterialTheme.typography.bodySmall, color = AccentAmber)
            }
            youtube.watchUrl?.let { url ->
                OutlinedButton(onClick = { openUrl(url) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.camera_open_watch))
                }
                OutlinedButton(onClick = { shareUrl(url) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.camera_share_link))
                }
            }
            youtube.studioUrl?.let { url ->
                OutlinedButton(onClick = { openUrl(url) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.live_open_studio))
                }
            }
            if (live.recordingVideo && !live.localOnly) {
                Text(stringResource(R.string.live_saving_video_joined), style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = viewModel::stopVideoRecording, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.live_stop_saving_video))
                }
            }
            live.videoMessage?.let { Text(translated(it), style = MaterialTheme.typography.bodySmall, color = AccentAmber) }
            VideoJoinStatus(live)
            HorizontalDivider()
            Text(stringResource(R.string.camera_section), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.camera_lock_hint),
                style = MaterialTheme.typography.bodySmall)
            val locks = live.cameraLocks
            CameraLockRow(stringResource(R.string.camera_lock_exposure), locks.exposure) { viewModel.setCameraLocks(locks.copy(exposure = it)) }
            CameraLockRow(stringResource(R.string.camera_lock_focus), locks.focus) { viewModel.setCameraLocks(locks.copy(focus = it)) }
            CameraLockRow(stringResource(R.string.camera_lock_white_balance), locks.whiteBalance) {
                viewModel.setCameraLocks(locks.copy(whiteBalance = it))
            }
            HorizontalDivider()
            Text(stringResource(R.string.camera_stream_controls), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.camera_overlay_hint))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.camera_grid)); Switch(grid, { grid = it })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.camera_keep_awake)); Switch(awake, { awake = it })
            }
            Text(stringResource(R.string.camera_mixer_gain, signedGain))
            Slider(value = gain.toFloat(), onValueChange = { viewModel.setRecordingGainDb(it.roundToInt()) },
                valueRange = 0f..12f, steps = 11,
                enabled = recording is RecordingState.Monitoring && !saving)
            Text(stringResource(if (recording is RecordingState.Monitoring) R.string.camera_gain_hint else R.string.camera_gain_locked),
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun CameraLockRow(label: String, locked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        Text(label); Switch(locked, onChange)
    }
}

@Composable
private fun CameraAudioMeter(viewModel: MainViewModel) {
    val levels by viewModel.levels.collectAsState()
    StereoVuMeter(levels, Modifier.fillMaxWidth())
}

internal fun cameraTime(millis: Long): String {
    val seconds = millis.coerceAtLeast(0) / 1000
    return "%02d:%02d:%02d".format(java.util.Locale.US, seconds / 3600, seconds / 60 % 60, seconds % 60)
}

/** Pulsing red dot while live, steady amber while connecting (steady under reduced motion). */
@Composable
private fun LiveDot(status: LiveStreamStatus) {
    val color = when (status) {
        LiveStreamStatus.LIVE, LiveStreamStatus.ERROR -> AccentRed
        LiveStreamStatus.PREPARING, LiveStreamStatus.CONNECTING, LiveStreamStatus.RECONNECTING, LiveStreamStatus.ENDING -> AccentAmber
        LiveStreamStatus.IDLE -> Color.White
    }
    val reducedMotion = rememberReducedMotion()
    val alpha = if (status != LiveStreamStatus.LIVE || reducedMotion) 1f else {
        val transition = rememberInfiniteTransition(label = "liveDot")
        val pulse by transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.35f,
            animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
            label = "liveDotPulse"
        )
        pulse
    }
    Box(Modifier.size(10.dp).background(color.copy(alpha = alpha), CircleShape))
}

internal fun formatViewerCount(count: Int): String = when {
    count >= 1_000_000 -> String.format(java.util.Locale.US, "%.1fM", count / 1_000_000f)
    count >= 1_000 -> String.format(java.util.Locale.US, "%.1fK", count / 1_000f)
    else -> count.toString()
}
