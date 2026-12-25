package com.audiopro.djmrec.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Build
import androidx.activity.result.IntentSenderRequest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.audiopro.djmrec.AppLanguage
import com.audiopro.djmrec.BuildConfig
import com.audiopro.djmrec.R
import com.audiopro.djmrec.translated
import com.audiopro.djmrec.audio.RecordingState
import com.audiopro.djmrec.storage.RecordingStoragePolicy
import com.audiopro.djmrec.streaming.LivePlatform
import com.audiopro.djmrec.streaming.LiveStreamConfig
import com.audiopro.djmrec.streaming.LiveStreamQuality
import com.audiopro.djmrec.streaming.LiveStreamState
import com.audiopro.djmrec.streaming.LiveStreamStatus
import com.audiopro.djmrec.streaming.LiveVideoMode
import com.audiopro.djmrec.streaming.canFilmBothSides
import com.audiopro.djmrec.streaming.PhonePose
import com.audiopro.djmrec.streaming.PhonePoseSensor
import com.audiopro.djmrec.streaming.StreamSetupStatus
import com.audiopro.djmrec.streaming.StreamingSetupRepository
import com.audiopro.djmrec.streaming.VideoRecordingPolicy
import com.audiopro.djmrec.streaming.YouTubePrivacy
import com.audiopro.djmrec.streaming.YouTubeBroadcastStatus
import com.audiopro.djmrec.ui.theme.AccentAmber
import com.audiopro.djmrec.ui.theme.AccentGreen
import com.audiopro.djmrec.ui.theme.AccentRed
import com.audiopro.djmrec.ui.theme.BackgroundDark
import com.audiopro.djmrec.ui.theme.DjmRecMotion
import com.audiopro.djmrec.ui.theme.rememberReducedMotion
import com.google.android.gms.auth.api.identity.AuthorizationClient
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

@Composable
fun LiveStreamScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val recordingState by viewModel.recordingState.collectAsState()
    val liveState by viewModel.liveStreamState.collectAsState()
    val setupState by viewModel.streamSetupState.collectAsState()
    val youtubeBroadcast by viewModel.youtubeBroadcastState.collectAsState()
    val platform by viewModel.livePlatform
    val localOnly = platform == LivePlatform.LOCAL
    var serverUrl by rememberSaveable { mutableStateOf(viewModel.savedLiveServer()) }
    var streamKey by viewModel.liveStreamKey
    var extraDestinations by viewModel.liveExtraDestinations
    val bothCameras = remember { context.getSystemService(CameraManager::class.java).canFilmBothSides() }
    val videoModes = LiveVideoMode.entries.filter {
        when (it) {
            LiveVideoMode.ARTWORK -> !localOnly
            LiveVideoMode.BOTH_CAMERAS -> bothCameras
            else -> true
        }
    }
    var videoMode by rememberSaveable {
        mutableStateOf(viewModel.savedLiveVideoMode?.takeIf { it in videoModes } ?: LiveVideoMode.BACK_CAMERA)
    }
    var confirmEnd by remember { mutableStateOf(false) }
    var authorizing by remember { mutableStateOf(false) }
    // Stream shape follows how the phone is held when the user goes live, also with rotation lock on.
    // The encoder keeps that shape for the whole broadcast; on-screen controls rotate with the device.
    val streamPortrait = rememberPhonePose().portrait
    val draft = LiveStreamConfig(platform, serverUrl, streamKey, videoMode, streamPortrait)
    val orientationLabel = stringResource(when {
        !draft.landscapeFrame -> R.string.live_orientation_portrait
        draft.portraitPicture -> R.string.live_orientation_portrait_centred
        else -> R.string.live_orientation_landscape
    })
    val artworkPreferences = remember(context) {
        context.getSharedPreferences("livestream", Context.MODE_PRIVATE)
    }
    var artworkUri by rememberSaveable {
        mutableStateOf(artworkPreferences.getString("custom_artwork_uri", null))
    }
    val destinationReady = localOnly || runCatching { draft.endpoint() }.isSuccess
    val pictureReady = videoMode != LiveVideoMode.ARTWORK || !artworkUri.isNullOrBlank()
    // Opens on the first step that still needs something: once set up, that is Go live.
    var step by rememberSaveable { mutableStateOf(when { !destinationReady -> 0; !pictureReady -> 1; else -> 2 }) }
    LaunchedEffect(destinationReady) { if (!destinationReady) step = 0 }
    // English, like the validation errors, so the fields below can route it by its wording.
    var localError by remember { mutableStateOf<String?>(null) }
    /** A change to the setup may have fixed what was wrong, so the message about it goes. */
    fun clearProblem() {
        localError = null
        viewModel.clearLiveError()
    }
    val english = remember(context) { AppLanguage.english(context) }
    var pendingCameraConfig by remember { mutableStateOf<LiveStreamConfig?>(null) }
    var youtubeTitle by rememberSaveable {
        mutableStateOf(resources.getString(R.string.live_youtube_title_default, SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())))
    }
    var youtubePrivacy by rememberSaveable { mutableStateOf(viewModel.savedYouTubePrivacy) }
    var destinationUrl by rememberSaveable { mutableStateOf<String?>(null) }
    // A lossless local copy is the only safe copy of a streamed set, so it is on by default.
    var alsoRecordAudio by rememberSaveable { mutableStateOf(true) }
    var saveVideo by rememberSaveable { mutableStateOf(false) }

    fun openUrl(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { localError = english.getString(R.string.live_error_no_browser) }
    }

    fun shareBroadcast(url: String) {
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, youtubeTitle)
            putExtra(Intent.EXTRA_TEXT, resources.getString(R.string.live_share_text, url))
        }
        runCatching { context.startActivity(Intent.createChooser(share, resources.getString(R.string.live_share_broadcast))) }
            .onFailure { localError = english.getString(R.string.live_error_no_share_app) }
    }

    fun acceptYouTubeToken(token: String?) {
        authorizing = false
        if (token.isNullOrBlank()) {
            viewModel.setStreamSetupError(LivePlatform.YOUTUBE, resources.getString(R.string.live_google_no_token))
        } else {
            viewModel.prepareYouTubeDestination(token, youtubeTitle, youtubePrivacy)
        }
    }

    val googleAuthorizationClient = remember(context) { Identity.getAuthorizationClient(context) }
    // Keeps YouTube API calls (viewer stats, broadcast finalization) working on long sets, where
    // the access token captured at connect time has already expired.
    LaunchedEffect(Unit) {
        StreamingSetupRepository.accessTokenRefresher = { silentYouTubeToken(googleAuthorizationClient) }
    }
    val googleAuthorization = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        try {
            acceptYouTubeToken(
                googleAuthorizationClient.getAuthorizationResultFromIntent(result.data).accessToken
            )
        } catch (error: ApiException) {
            authorizing = false
            // Backing out of Google's screen is no error.
            if (result.data != null && error.statusCode != CommonStatusCodes.CANCELED) {
                viewModel.setStreamSetupError(LivePlatform.YOUTUBE, googleAuthorizationError(context, error))
            }
        }
    }

    fun connectYouTube() {
        val activity = context as? Activity
        if (activity == null) {
            viewModel.setStreamSetupError(LivePlatform.YOUTUBE, resources.getString(R.string.live_youtube_auth_unavailable))
            return
        }
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/youtube.force-ssl")))
            .build()
        authorizing = true
        Identity.getAuthorizationClient(activity).authorize(request)
            .addOnSuccessListener { result ->
                if (result.hasResolution()) {
                    val pendingIntent = result.pendingIntent
                    if (pendingIntent != null) {
                        googleAuthorization.launch(IntentSenderRequest.Builder(pendingIntent.intentSender).build())
                    } else {
                        authorizing = false
                        viewModel.setStreamSetupError(LivePlatform.YOUTUBE, resources.getString(R.string.live_google_signin_failed))
                    }
                } else {
                    acceptYouTubeToken(result.accessToken)
                }
            }
            .addOnFailureListener { error ->
                authorizing = false
                viewModel.setStreamSetupError(LivePlatform.YOUTUBE, googleAuthorizationError(context, error))
            }
    }

    val cameraPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val config = pendingCameraConfig
        pendingCameraConfig = null
        if (granted && config != null) {
            viewModel.startLiveStream(config)
        } else if (!granted) {
            localError = english.getString(R.string.live_camera_denied)
        }
    }

    val artworkPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            artworkUri?.takeIf { it != uri.toString() }?.let { previous ->
                runCatching {
                    context.contentResolver.releasePersistableUriPermission(
                        Uri.parse(previous),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
            }
            artworkUri = uri.toString()
            artworkPreferences.edit().putString("custom_artwork_uri", uri.toString()).apply()
            clearProblem()
        }
    }

    val captureReady = recordingState is RecordingState.Monitoring ||
        recordingState is RecordingState.Recording || recordingState is RecordingState.Paused

    LaunchedEffect(setupState.credentials) {
        val credentials = setupState.credentials ?: return@LaunchedEffect
        if (credentials.platform == platform) {
            serverUrl = credentials.serverUrl
            streamKey = credentials.streamKey
            destinationUrl = credentials.destinationUrl
            clearProblem()
            viewModel.consumeStreamCredentials()
            step = if (viewModel.savedLiveVideoMode == null || !pictureReady) 1 else 2
        }
    }

    if (liveState.isActive && liveState.usesCamera && viewModel.cameraConsoleOpen.value) {
        CameraLiveScreen(viewModel)
        return
    }

    LaunchedEffect(youtubeBroadcast.status) {
        if (platform == LivePlatform.YOUTUBE && youtubeBroadcast.status == YouTubeBroadcastStatus.COMPLETE) {
            streamKey = ""
            destinationUrl = null
            step = 0
        }
    }

    val videoWillSave = localOnly || (saveVideo && videoMode != LiveVideoMode.ARTWORK)
    val streamQuality by viewModel.streamQuality.collectAsState()
    val health by viewModel.recordingHealth.collectAsState()
    val device by viewModel.deviceState.collectAsState()
    val sentBitrate = draft.copy(quality = streamQuality).videoBitrate
    val sentQuality = when {
        localOnly -> "${streamQuality.height}p" // the file's bitrate follows from its size
        sentBitrate < streamQuality.videoBitrate ->
            stringResource(R.string.live_quality_capped, streamQuality.title(), sentBitrate / 1_000_000, platform.label)
        else -> streamQuality.title()
    }

    val withMicrophone = rememberMicrophoneAccess()
    fun goLive() {
        val config = LiveStreamConfig(platform, serverUrl, streamKey, videoMode, streamPortrait, artworkUri,
            quality = streamQuality, recordVideo = videoWillSave, alsoRecordAudio = alsoRecordAudio,
            extraDestinations = extraDestinations)
        localError = if (config.streams) runCatching { config.endpoint(); config.extraEndpoints() }.exceptionOrNull()?.message else null
        if (localError != null) { step = 0; return }
        if (!pictureReady) { step = 1; return }
        withMicrophone {
            if (videoMode != LiveVideoMode.ARTWORK && ContextCompat.checkSelfPermission(context,
                    Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                pendingCameraConfig = config
                cameraPermission.launch(Manifest.permission.CAMERA)
            } else viewModel.startLiveStream(config)
        }
    }

    BackHandler(enabled = !liveState.isActive && step > 0) { step-- }
    val scroll = rememberScrollState()
    LaunchedEffect(step) { scroll.scrollTo(0) }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (liveState.isActive) {
                LiveStatusCard(liveState, captureReady)
                if (liveState.recordingVideo) {
                    Text(stringResource(R.string.live_saving_video_joined),
                        style = MaterialTheme.typography.bodyMedium, color = AccentGreen)
                }
                liveState.videoMessage?.let { Text(translated(it), style = MaterialTheme.typography.bodySmall, color = AccentAmber) }
                VideoJoinStatus(liveState)
                liveState.extraMessages.forEach { Text(translated(it), style = MaterialTheme.typography.bodySmall, color = AccentAmber) }
                if (liveState.cameraLost) {
                    Text(stringResource(R.string.camera_taken), style = MaterialTheme.typography.bodySmall, color = AccentAmber)
                }
                if (liveState.overheated) {
                    Text(stringResource(R.string.live_overheating),
                        style = MaterialTheme.typography.bodySmall, color = AccentAmber)
                }
                if (liveState.recordingVideo && !liveState.localOnly) {
                    OutlinedButton(onClick = viewModel::stopVideoRecording, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.live_stop_saving_video))
                    }
                }
                if (liveState.usesCamera) {
                    Button(onClick = { viewModel.cameraConsoleOpen.value = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.live_return_to_camera))
                    }
                }
                youtubeBroadcast.viewerCount?.let { count ->
                    Text(stringResource(R.string.live_watching_now, formatViewerCount(count)),
                        style = MaterialTheme.typography.titleMedium, color = AccentGreen)
                }
                youtubeBroadcast.healthIssues.forEach { issue ->
                    Text(issue, style = MaterialTheme.typography.bodySmall, color = AccentAmber)
                }
                youtubeBroadcast.watchUrl?.let { url ->
                    OutlinedButton(onClick = { shareBroadcast(url) }) { Text(stringResource(R.string.live_share_broadcast)) }
                }
                youtubeBroadcast.studioUrl?.let { url ->
                    OutlinedButton(onClick = { openUrl(url) }) { Text(stringResource(R.string.live_open_studio)) }
                }
            } else {
                VideoJoinStatus(liveState)
                if (youtubeBroadcast.status == YouTubeBroadcastStatus.INTERRUPTED) {
                    Surface(color = AccentAmber.copy(alpha = 0.14f), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.live_broadcast_still_open), style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold)
                            Text(translated(youtubeBroadcast.message), style = MaterialTheme.typography.bodyMedium)
                            Button(onClick = viewModel::resumeYouTubeBroadcast,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                Text(stringResource(R.string.live_resume_broadcast))
                            }
                            OutlinedButton(onClick = viewModel::endYouTubeBroadcast,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                Text(stringResource(R.string.live_end_broadcast))
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(R.string.live_step_connect, R.string.live_step_picture, R.string.live_step_go_live).forEachIndexed { index, label ->
                        FilterChip(selected = step == index,
                            onClick = { step = index }, enabled = index == 0 || destinationReady && (index == 1 || pictureReady),
                            label = { Text(stringResource(R.string.live_step, index + 1, stringResource(label))) })
                    }
                }
                val reducedMotion = rememberReducedMotion()
                AnimatedContent(
                    targetState = step,
                    transitionSpec = {
                        DjmRecMotion.pageTransform(forward = targetState >= initialState, vertical = true, reduced = reducedMotion)
                    },
                    label = "wizardStep"
                ) { currentStep ->
                // AnimatedContent stacks its content roots at one origin; this Column restores
                // the vertical flow between the step's fields.
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                when (currentStep) {
                    0 -> {
                        Text(stringResource(R.string.live_where), style = MaterialTheme.typography.titleMedium)
                        LiveChoices(LivePlatform.entries, platform, { translated(it.label) }, !setupState.isBusy && !authorizing) { option ->
                            if (platform != option) {
                                viewModel.abandonYouTubeSetup()
                                viewModel.setLivePlatform(option)
                                serverUrl = viewModel.savedLiveServer()
                                destinationUrl = null; clearProblem()
                                if (option == LivePlatform.LOCAL && videoMode == LiveVideoMode.ARTWORK) {
                                    videoMode = LiveVideoMode.BACK_CAMERA
                                }
                            }
                        }
                        // Field-level validation feedback: errors point at the field that caused them.
                        val extraError = localError?.takeIf { it.startsWith("Extra destination") }
                        val keyError = localError?.takeIf { extraError == null && it.contains("key", ignoreCase = true) }
                        val serverError = localError?.takeIf { keyError == null && extraError == null }
                        AnimatedContent(platform, transitionSpec = { DjmRecMotion.fadeTransform(reducedMotion) }, label = "platform") { shown ->
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                when (shown) {
                                    LivePlatform.YOUTUBE -> {
                                        if (destinationReady) {
                                            Text(stringResource(R.string.live_youtube_ready), color = AccentGreen)
                                            (youtubeBroadcast.watchUrl ?: destinationUrl)?.let { url ->
                                                TextButton(onClick = { openUrl(url) }) { Text(stringResource(R.string.live_open_broadcast)) }
                                            }
                                        } else {
                                            OutlinedTextField(
                                                value = youtubeTitle,
                                                onValueChange = { youtubeTitle = it },
                                                enabled = !setupState.isBusy && !authorizing,
                                                label = { Text(stringResource(R.string.live_broadcast_title)) },
                                                supportingText = { Text(stringResource(if (youtubeTitle.isBlank()) R.string.live_required else R.string.live_title_hint)) },
                                                singleLine = true,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                YouTubePrivacy.entries.forEach { option ->
                                                    FilterChip(youtubePrivacy == option, { youtubePrivacy = option }, enabled = !setupState.isBusy && !authorizing,
                                                        label = { Text(stringResource(option.label)) })
                                                }
                                            }
                                            Text(stringResource(R.string.live_youtube_hint))
                                            OpenPlatformButton(shown, ::openUrl)
                                        }
                                    }
                                    LivePlatform.TWITCH, LivePlatform.MIXCLOUD -> {
                                        Text(stringResource(if (shown == LivePlatform.TWITCH) R.string.live_twitch_hint else R.string.live_mixcloud_hint))
                                        OpenPlatformButton(shown, ::openUrl)
                                        StreamKeyField(streamKey, { streamKey = it; clearProblem() }, stringResource(R.string.live_stream_key),
                                            keyError != null, keyError?.let { translated(it) } ?: stringResource(R.string.live_key_kept))
                                    }
                                    LivePlatform.LOCAL -> {
                                        Text(stringResource(R.string.live_local_hint_joined))
                                    }
                                    LivePlatform.CUSTOM -> {
                                        Text(stringResource(R.string.live_custom_hint))
                                        OutlinedTextField(serverUrl, { serverUrl = it; clearProblem() }, label = { Text(stringResource(R.string.live_server_label)) },
                                            singleLine = true, isError = serverError != null,
                                            supportingText = serverError?.let { text -> { Text(translated(text)) } },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                            modifier = Modifier.fillMaxWidth())
                                        StreamKeyField(streamKey, { streamKey = it; clearProblem() }, stringResource(R.string.live_stream_key),
                                            keyError != null, keyError?.let { translated(it) } ?: stringResource(R.string.live_key_kept))
                                    }
                                }
                            }
                        }
                        var showExtras by rememberSaveable { mutableStateOf(extraDestinations.any(String::isNotBlank)) }
                        if (!localOnly) AnimatedContent(showExtras, transitionSpec = { DjmRecMotion.fadeTransform(reducedMotion) },
                            label = "extraDestinations") { open ->
                            if (!open) TextButton(onClick = { showExtras = true }) { Text(stringResource(R.string.live_also_stream)) }
                            else Column(Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.live_also_stream), style = MaterialTheme.typography.titleSmall)
                                Text(stringResource(R.string.live_extra_hint), Modifier.padding(top = 16.dp),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                val filled = extraDestinations.indexOfLast { it.isNotBlank() } + 1
                                repeat(LiveStreamConfig.MAX_EXTRA_DESTINATIONS) { index ->
                                    // One empty field after the last filled one.
                                    Unfold(index <= filled) {
                                        StreamKeyField(extraDestinations.getOrElse(index) { "" }, { value ->
                                            extraDestinations = List(maxOf(extraDestinations.size, index + 1)) {
                                                if (it == index) value else extraDestinations.getOrElse(it) { "" }
                                            }
                                            clearProblem()
                                        }, stringResource(R.string.live_extra_destination, index + 1),
                                            extraError?.startsWith("Extra destination ${index + 1}") == true,
                                            extraError?.takeIf { it.startsWith("Extra destination ${index + 1}") }?.let { translated(it) })
                                    }
                                }
                            }
                        }
                    }
                    1 -> {
                        Text(stringResource(if (localOnly) R.string.live_which_camera else R.string.live_what_viewers_see),
                            style = MaterialTheme.typography.titleMedium)
                        Column {
                            LiveChoices(videoModes, videoMode, { stringResource(it.label) }) { videoMode = it; clearProblem() }
                            Unfold(videoMode == LiveVideoMode.ARTWORK) {
                                CustomArtworkPicker(artworkUri, true, { artworkPicker.launch(arrayOf("image/*")) }, {
                                    artworkUri = null
                                    artworkPreferences.edit().remove("custom_artwork_uri").apply()
                                })
                            }
                        }
                        Text(stringResource(R.string.live_orientation, orientationLabel))
                        Text(stringResource(R.string.live_orientation_hint),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (draft.portraitPicture && draft.landscapeFrame) {
                            Text(stringResource(R.string.live_mixcloud_pillarbox),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(stringResource(if (localOnly) R.string.live_video_quality else R.string.live_stream_quality),
                            style = MaterialTheme.typography.titleMedium)
                        Column {
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LiveStreamQuality.PRESETS.forEach { option ->
                                    FilterChip(if (localOnly) streamQuality.height == option.height else streamQuality == option,
                                        { viewModel.setStreamQuality(option) }, label = { Text(option.label) })
                                }
                                if (!localOnly) FilterChip(!streamQuality.preset, {
                                    if (streamQuality.preset) {
                                        viewModel.setStreamQuality(
                                            streamQuality.copy(id = "custom", label = "Custom", preset = false)
                                        )
                                    }
                                }, label = { Text(stringResource(R.string.live_quality_custom)) })
                            }
                            Unfold(!localOnly && !streamQuality.preset) {
                                Text(stringResource(R.string.live_resolution), style = MaterialTheme.typography.titleSmall)
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(720 to 1280, 1080 to 1920, 1440 to 2560).forEach { (height, width) ->
                                        FilterChip(
                                            selected = streamQuality.height == height,
                                            onClick = { viewModel.setStreamQuality(streamQuality.copy(width = width, height = height)) },
                                            label = { Text("${height}p") }
                                        )
                                    }
                                }
                                Text(stringResource(R.string.live_bitrate, streamQuality.videoBitrate / 1_000_000),
                                    style = MaterialTheme.typography.titleSmall)
                                Slider(
                                    value = (streamQuality.videoBitrate / 1_000_000).toFloat(),
                                    onValueChange = {
                                        viewModel.setStreamQuality(streamQuality.copy(videoBitrate = it.toInt() * 1_000_000))
                                    },
                                    valueRange = 5f..30f,
                                    steps = 24
                                )
                            }
                        }
                        if (!localOnly) {
                            Text(sentQuality)
                            Text(stringResource(R.string.live_bandwidth_hint),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(stringResource(R.string.live_private_overlay))
                    }
                    else -> {
                        Text(stringResource(if (localOnly) R.string.live_ready_record else R.string.live_ready_audience),
                            style = MaterialTheme.typography.titleMedium)
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(16.dp)) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                // Extra destinations are filled in from last time too, so they show here: the host, never the key.
                                val extraHosts = extraDestinations.takeUnless { localOnly }.orEmpty()
                                    .mapNotNull { url -> runCatching { Uri.parse(url.trim()).host }.getOrNull() }
                                Text((listOf(translated(platform.label)) + extraHosts).joinToString(" + "), fontWeight = FontWeight.Bold)
                                Text("${stringResource(videoMode.label)} / $orientationLabel")
                                Text(sentQuality)
                                Text(device?.productName ?: stringResource(R.string.live_no_mixer))
                                if (device != null) Text(
                                    if (captureReady) health.text() else stringResource(R.string.live_monitoring_auto),
                                    color = if (captureReady && health.level == com.audiopro.djmrec.audio.RecordingHealthLevel.GOOD) AccentGreen
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                StreamSetupMeters(viewModel)
                            }
                        }
                        Column {
                            GoLiveSwitch(
                                title = stringResource(R.string.live_also_record),
                                detail = stringResource(if (localOnly) R.string.live_also_record_film else R.string.live_also_record_stream),
                                checked = alsoRecordAudio,
                                onChange = { alsoRecordAudio = it }
                            )
                            if (!localOnly && videoMode != LiveVideoMode.ARTWORK) {
                                Spacer(Modifier.height(16.dp))
                                GoLiveSwitch(
                                    title = stringResource(R.string.live_save_video),
                                    detail = stringResource(R.string.live_save_video_detail),
                                    checked = saveVideo,
                                    onChange = { saveVideo = it }
                                )
                            }
                            Unfold(videoWillSave) {
                                val freeBytes = viewModel.freeStorageBytes()
                                val bitrate = VideoRecordingPolicy.recordBitrate(streamQuality.height)
                                val perHour = VideoRecordingPolicy.gigabytesPerHour(bitrate)
                                val audio = if (alsoRecordAudio) RecordingStoragePolicy.worstCaseBytesPerSecond(48_000, 2, 24) else 0
                                val minutes = VideoRecordingPolicy.minutesRemaining(freeBytes, bitrate, audio)
                                Text(if (freeBytes == Long.MAX_VALUE) stringResource(R.string.live_video_per_hour, perHour)
                                    else stringResource(R.string.live_video_room, perHour, minutes / 60, minutes % 60),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Text(stringResource(R.string.live_check_meters))
                        if (!localOnly) Text(stringResource(R.string.live_experimental),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                }
                }
            }
        }
        Surface(shadowElevation = 8.dp) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Right above the button, where it is read without scrolling.
            val problem = localError ?: setupState.message.takeIf { step == 0 && setupState.status == StreamSetupStatus.ERROR }
                ?: liveState.message.takeIf { liveState.status == LiveStreamStatus.ERROR }
            when {
                setupState.isBusy || authorizing -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(if (authorizing) stringResource(R.string.live_connecting_google) else translated(setupState.message))
                }
                problem != null -> {
                    Text(translated(problem), color = MaterialTheme.colorScheme.error)
                    if (problem == english.getString(R.string.live_camera_denied)) AppSettingsButton()
                }
                !liveState.isActive && step == 2 && device == null -> Text(stringResource(R.string.live_connect_mixer),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!liveState.isActive && step > 0) TextButton(onClick = { step-- }) { Text(stringResource(R.string.action_back)) }
                Button(onClick = {
                    if (liveState.isActive) confirmEnd = true
                    else when (step) {
                        0 -> if (platform == LivePlatform.YOUTUBE && !destinationReady) connectYouTube() else step = 1
                        1 -> step = 2
                        else -> goLive()
                    }
                }, enabled = if (liveState.isActive) liveState.status != LiveStreamStatus.ENDING else when (step) {
                    0 -> !setupState.isBusy && !authorizing && (destinationReady || platform == LivePlatform.YOUTUBE && youtubeTitle.isNotBlank())
                    1 -> destinationReady && pictureReady
                    else -> destinationReady && pictureReady && device != null
                }, modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                    colors = if (liveState.isActive) ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = BackgroundDark)
                        else ButtonDefaults.buttonColors()) {
                    Text(when {
                        liveState.isActive -> stringResource(if (liveState.localOnly) R.string.live_stop_video else R.string.live_end_stream)
                        step == 0 -> stringResource(if (platform == LivePlatform.YOUTUBE && !destinationReady) R.string.live_connect_youtube
                            else R.string.action_continue)
                        step == 1 -> stringResource(if (localOnly) R.string.live_review_recording else R.string.live_review_stream)
                        localOnly -> stringResource(R.string.live_start_video)
                        platform == LivePlatform.CUSTOM -> stringResource(R.string.live_step_go_live)
                        else -> stringResource(R.string.live_go_live_on, platform.label)
                    })
                }
            }
            }
        }
    }
    if (confirmEnd) EndLiveDialog(liveState, { confirmEnd = false }) { confirmEnd = false; viewModel.stopLiveStream() }
}

/** Opens the page where [platform] shows the stream key or turns live streaming on. */
@Composable
private fun OpenPlatformButton(platform: LivePlatform, openUrl: (String) -> Unit) {
    OutlinedButton(onClick = { platform.setupUrl?.let(openUrl) }) {
        Text(stringResource(R.string.live_open_platform, platform.label))
    }
}

/** Confirms ending the stream or the phone-only video; the camera console asks the same. */
@Composable
internal fun EndLiveDialog(live: LiveStreamState, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val localOnly = live.localOnly
    // A stream can end by itself while this asks.
    LaunchedEffect(live.isActive) { if (!live.isActive) onDismiss() }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(if (localOnly) R.string.live_stop_video_title else R.string.live_end_title)) },
        text = { Text(stringResource(if (localOnly) R.string.live_stop_video_text else R.string.live_end_text)) },
        confirmButton = { TextButton(onClick = onConfirm) {
            Text(stringResource(if (localOnly) R.string.live_stop_video else R.string.live_end_stream)) } },
        dismissButton = { TextButton(onClick = onDismiss) {
            Text(stringResource(if (localOnly) R.string.live_keep_recording else R.string.live_keep_streaming)) } })
}

/** [LiveStreamQuality.detail] in the app language. */
@Composable
private fun LiveStreamQuality.title(): String =
    if (preset) detail else stringResource(R.string.live_quality_custom_detail, height, videoBitrate / 1_000_000)

/** The status badge, such as LIVE. */
@Composable
internal fun LiveStreamStatus.text(): String = stringResource(when (this) {
    LiveStreamStatus.IDLE -> R.string.live_status_idle
    LiveStreamStatus.PREPARING -> R.string.live_status_preparing
    LiveStreamStatus.CONNECTING -> R.string.live_status_connecting
    LiveStreamStatus.RECONNECTING -> R.string.live_status_reconnecting
    LiveStreamStatus.LIVE -> R.string.live_status_live
    LiveStreamStatus.ENDING -> R.string.live_status_ending
    LiveStreamStatus.ERROR -> R.string.live_status_error
})

@Composable
private fun GoLiveSwitch(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange)
    }
}

/** One choice out of [options], two to a row; a last one on its own takes the full width. */
@Composable
private fun <T> LiveChoices(options: List<T>, chosen: T, label: @Composable (T) -> String, enabled: Boolean = true, onChoose: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { option ->
                    val isChosen = option == chosen
                    OutlinedButton(
                        onClick = { onChoose(option) },
                        enabled = enabled,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { selected = isChosen },
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (isChosen) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            contentColor = if (isChosen) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface
                        ),
                        border = BorderStroke(
                            1.dp,
                            if (isChosen) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                        )
                    ) {
                        Text(label(option), textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamSetupMeters(viewModel: MainViewModel) {
    val levels by viewModel.levels.collectAsState()
    com.audiopro.djmrec.ui.components.StereoVuMeter(levels)
}

@Composable
private fun CustomArtworkPicker(
    artworkUri: String?,
    enabled: Boolean,
    onChoose: () -> Unit,
    onRemove: () -> Unit
) {
    val context = LocalContext.current
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var previewLoading by remember { mutableStateOf(false) }
    LaunchedEffect(artworkUri) {
        previewLoading = !artworkUri.isNullOrBlank()
        preview = if (artworkUri.isNullOrBlank()) null else withContext(Dispatchers.IO) {
            decodeArtworkPreview(context, artworkUri)
        }
        previewLoading = false
    }
    DisposableEffect(preview) {
        val activeBitmap = preview
        onDispose { activeBitmap?.recycle() }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!artworkUri.isNullOrBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                    shape = RoundedCornerShape(10.dp),
                    color = Color.Black
                ) {
                    val bitmap = preview
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = stringResource(R.string.live_artwork_description),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else if (previewLoading) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        }
                    } else {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(stringResource(R.string.live_artwork_unavailable))
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = onChoose, enabled = enabled, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null)
                        Text(stringResource(R.string.live_artwork_change), modifier = Modifier.padding(start = 8.dp))
                    }
                    OutlinedButton(onClick = onRemove, enabled = enabled) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = null)
                        Text(stringResource(R.string.live_artwork_remove), modifier = Modifier.padding(start = 8.dp))
                    }
                }
            } else {
                Text(stringResource(R.string.live_artwork_hint))
                OutlinedButton(
                    onClick = onChoose,
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null)
                    Text(stringResource(R.string.live_choose_artwork), modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

/** Masked stream-key input with a show/hide toggle (keys are sensitive but must be checkable). */
@Composable
private fun StreamKeyField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    isError: Boolean,
    supportingText: String?
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        isError = isError,
        supportingText = supportingText?.let { text -> { Text(text) } },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    contentDescription = stringResource(if (visible) R.string.live_hide_key else R.string.live_show_key)
                )
            }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        modifier = Modifier.fillMaxWidth()
    )
}

private fun decodeArtworkPreview(context: Context, artworkUri: String): Bitmap? = runCatching {
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, Uri.parse(artworkUri))) {
            decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val longestSide = maxOf(info.size.width, info.size.height)
        decoder.setTargetSampleSize((longestSide / 1_280).coerceAtLeast(1))
    }
}.getOrNull()

/** Silent token renewal for long sets: returns null when re-consent would need user action. */
private suspend fun silentYouTubeToken(client: AuthorizationClient): String? =
    suspendCancellableCoroutine { continuation ->
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/youtube.force-ssl")))
            .build()
        client.authorize(request)
            .addOnSuccessListener { result ->
                continuation.resume(if (result.hasResolution()) null else result.accessToken)
            }
            .addOnFailureListener { continuation.resume(null) }
    }

private fun googleAuthorizationError(context: Context, error: Exception): String {
    val code = (error as? ApiException)?.statusCode ?: CommonStatusCodes.ERROR
    val unregistered = code == CommonStatusCodes.DEVELOPER_ERROR ||
        error.message.orEmpty().contains("UNREGISTERED_ON_API_CONSOLE", ignoreCase = true)
    if (!unregistered) return context.getString(R.string.live_google_auth_failed, code)

    val sha1 = appSigningSha1(context).ifBlank { "unknown" }
    return "Google OAuth client missing. Register Android package ${BuildConfig.APPLICATION_ID} " +
        "with signing SHA-1 $sha1 against client ${BuildConfig.GOOGLE_OAUTH_CLIENT_ID} in " +
        "Google Cloud, then enable YouTube Data API v3."
}

@Suppress("DEPRECATION")
private fun appSigningSha1(context: Context): String = runCatching {
    val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_SIGNING_CERTIFICATES
        )
    } else {
        context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
    }
    val signature = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        packageInfo.signingInfo?.apkContentsSigners?.firstOrNull()
    } else {
        packageInfo.signatures?.firstOrNull()
    } ?: return@runCatching ""
    MessageDigest.getInstance("SHA-1")
        .digest(signature.toByteArray())
        .joinToString(":") { byte -> "%02X".format(byte.toInt() and 0xFF) }
}.getOrDefault("")

/** Progress or outcome of joining the saved video's segments into one MP4. */
@Composable
internal fun VideoJoinStatus(live: LiveStreamState) {
    val message = live.videoJoinMessage ?: return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (live.finishingVideo) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        Text(translated(message), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun LiveStatusCard(liveState: LiveStreamState, captureReady: Boolean) {
    val color = when (liveState.status) {
        LiveStreamStatus.LIVE -> AccentRed
        LiveStreamStatus.PREPARING,
        LiveStreamStatus.CONNECTING,
        LiveStreamStatus.RECONNECTING,
        LiveStreamStatus.ENDING -> AccentAmber
        LiveStreamStatus.ERROR -> AccentRed
        LiveStreamStatus.IDLE -> if (captureReady) AccentGreen else MaterialTheme.colorScheme.onSurfaceVariant
    }
    val message = if (liveState.status == LiveStreamStatus.IDLE && !captureReady) {
        stringResource(R.string.live_wait_usb)
    } else translated(liveState.message)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = color.copy(alpha = 0.10f)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.background(color, CircleShape).padding(5.dp))
                Text(
                    if (liveState.localOnly && liveState.status == LiveStreamStatus.LIVE) stringResource(R.string.live_recording_video)
                    else liveState.status.text(),
                    color = color,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )
                if (liveState.isActive && liveState.status != LiveStreamStatus.LIVE) {
                    CircularProgressIndicator(modifier = Modifier.height(16.dp), strokeWidth = 2.dp, color = color)
                }
            }
            Text(message, style = MaterialTheme.typography.titleMedium)
            if (liveState.isActive) {
                Text(
                    if (liveState.audioPcmBytes == 0L) stringResource(R.string.live_mixer_waiting)
                    else stringResource(R.string.live_mixer_level, liveState.audioPeakDb),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (liveState.audioPcmBytes == 0L) AccentAmber
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (liveState.status == LiveStreamStatus.LIVE && !liveState.localOnly) {
                val mbps = liveState.bitrateBitsPerSecond / 1_000_000f
                Text(
                    stringResource(R.string.live_upload, mbps),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (liveState.droppedAudioFrames > 0 || liveState.droppedVideoFrames > 0) Text(
                    stringResource(R.string.live_dropped, liveState.droppedAudioFrames, liveState.droppedVideoFrames),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun rememberPhonePose(): PhonePose {
    val context = LocalContext.current
    var pose by remember { mutableStateOf(PhonePoseSensor(context) {}.pose) }
    DisposableEffect(context) {
        val sensor = PhonePoseSensor(context) { pose = it }
        sensor.enable()
        onDispose { sensor.disable() }
    }
    return pose
}

/** Fields that belong to the choice above them: they unfold below it instead of popping in. */
@Composable
private fun ColumnScope.Unfold(visible: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val reducedMotion = rememberReducedMotion()
    AnimatedVisibility(visible,
        enter = if (reducedMotion) fadeIn(tween(DjmRecMotion.FAST)) else fadeIn(tween(DjmRecMotion.BASE)) + expandVertically(),
        exit = if (reducedMotion) fadeOut(tween(DjmRecMotion.FAST)) else fadeOut(tween(DjmRecMotion.EXIT)) + shrinkVertically()) {
        Column(Modifier.fillMaxWidth().padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
    }
}
