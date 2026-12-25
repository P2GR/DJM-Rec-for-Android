package com.audiopro.djmrec.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.audiopro.djmrec.R
import com.audiopro.djmrec.editor.SetEditor
import com.audiopro.djmrec.playback.SetPlayback
import com.audiopro.djmrec.translated
import com.audiopro.djmrec.storage.*
import com.audiopro.djmrec.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What Android asks before the app may show sets it saved before it was reinstalled; videos too up to Android 12. */
private val OLDER_SETS = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_AUDIO
    else Manifest.permission.READ_EXTERNAL_STORAGE

/** [videoBusy]: a video is being recorded or joined, so its parts are not for use yet. */
@Composable
fun LibraryScreen(videoBusy: Boolean) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var recordings by remember { mutableStateOf<List<LibraryRecording>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    val playing by SetPlayback.state.collectAsState()
    val playFailure by SetPlayback.failure.collectAsState()
    LaunchedEffect(playFailure) {
        playFailure?.let { error = resources.getString(it) }
        SetPlayback.failure.value = null
    }
    var olderShown by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, OLDER_SETS) == PackageManager.PERMISSION_GRANTED) }
    val withOlderSets = rememberAccess(OLDER_SETS, R.string.library_find_older, R.string.library_find_older_detail)
    var afterConsent by remember { mutableStateOf<(() -> Unit)?>(null) }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) afterConsent?.invoke()
        afterConsent = null
    }
    /**
     * Android asks the user before the app changes a set it saved before a reinstall.
     * shortcut: on Android 10 such a set can be played and copied, not renamed or deleted; ask per file
     * (RecoverableSecurityException) if users need that.
     */
    fun change(files: List<LibraryRecording>, action: () -> Unit) {
        val asked = files.filter { it.foreign }
        if (asked.isEmpty() || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return action()
        afterConsent = action
        consent.launch(IntentSenderRequest.Builder(MediaStore.createWriteRequest(context.contentResolver,
            asked.map { it.uri } + asked.first().tracks.map { it.uri }).intentSender).build())
    }
    var rename by remember { mutableStateOf<LibraryRecording?>(null) }
    var renameText by remember { mutableStateOf("") }
    var delete by remember { mutableStateOf<LibraryRecording?>(null) }
    // From the editor itself, so a rotation reopens the set being edited.
    var editing by remember { mutableStateOf(SetEditor.recording) }
    val snackbarHostState = remember { SnackbarHostState() }
    // Saved: when the phone turns, the file picker outlives this screen and would leave an empty file.
    var exporting by rememberSaveable { mutableStateOf<Uri?>(null) }
    /** [copy] returns what to tell the user. */
    fun export(@StringRes failed: Int, copy: (LibraryRecording) -> String) {
        scope.launch {
            busy = true
            val result = withContext(Dispatchers.IO) { runCatching {
                copy(checkNotNull(RecordingLibrary.list(context).find { it.uri == exporting }) { resources.getString(failed) })
            } }
            busy = false
            result.onSuccess { snackbarHostState.showSnackbar(it) }.onFailure { error = it.message ?: resources.getString(failed) }
        }
    }
    val exportCopy = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) export(R.string.library_export_failed) {
            RecordingLibrary.export(context, it, uri)
            resources.getString(R.string.library_exported, it.displayName)
        }
    }
    val exportTracks = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) export(R.string.library_tracks_export_failed) {
            val files = RecordingLibrary.exportTracks(context, it, tree)
            resources.getQuantityString(R.plurals.library_tracks_exported, files, files, "${it.setName} tracks")
        }
    }
    fun play(recording: LibraryRecording) {
        if (!recording.isVideo) return SetPlayback.open(context, recording)
        SetPlayback.close()
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(recording.uri, recording.mimeType)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }.onFailure { error = resources.getString(R.string.library_open_failed) }
    }
    fun stopIfPlaying(files: List<LibraryRecording>) {
        if (files.any { it.uri == playing?.recording?.uri }) SetPlayback.close()
    }
    fun share(recording: LibraryRecording) {
        // A set with tracks shares the set and every track, ready to mix again in a DAW.
        val uris = listOf(recording.uri) + recording.tracks.map { it.uri }
        runCatching { context.startActivity(Intent.createChooser(
            (if (uris.size == 1) Intent(Intent.ACTION_SEND).apply {
                type = recording.mimeType
                putExtra(Intent.EXTRA_STREAM, recording.uri)
            } else Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "audio/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            }).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = android.content.ClipData.newRawUri(recording.displayName, uris.first()).also { clip ->
                    uris.drop(1).forEach { clip.addItem(android.content.ClipData.Item(it)) }
                }
            }, resources.getString(R.string.library_share_set))) }.onFailure { error = resources.getString(R.string.library_no_share_app) }
    }
    val reducedMotion = rememberReducedMotion()
    // Puts away the keyboard of the search field, which would cover the player and come back after every action.
    val focus = LocalFocusManager.current
    val gridState = rememberLazyGridState()
    // A new recording or edit goes on top, where the list would otherwise keep it just out of view.
    LaunchedEffect(recordings.firstOrNull()?.uri) { gridState.scrollToItem(0) }
    LaunchedEffect(refresh) {
        withContext(Dispatchers.IO) { runCatching { RecordingLibrary.list(context) } }
            .onSuccess { recordings = it }.onFailure { error = it.message ?: resources.getString(R.string.library_load_failed) }
        loading = false
    }
    DisposableEffect(Unit) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { refresh++ }
        }
        listOf(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .forEach { context.contentResolver.registerContentObserver(it, true, observer) }
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    val found = remember(recordings, loading, query, videoBusy) {
        if (loading) null else recordings.filter {
            !(videoBusy && it.isVideo && VideoOutputManager.isSegment(it.displayName)) &&
                (it.displayName.contains(query, ignoreCase = true) || it.label(context).contains(query, ignoreCase = true))
        } to query.isBlank()
    }
    val findOlder: @Composable () -> Unit = {
        if (!olderShown) TextButton(onClick = { withOlderSets { olderShown = true; refresh++ } }) { Text(stringResource(R.string.library_find_older)) }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { Text(stringResource(R.string.library_search)) }, leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = if (query.isEmpty()) null else ({
                IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, stringResource(R.string.library_search_clear)) }
            }))
        Box(Modifier.weight(1f).fillMaxWidth()) {
        // Each side keeps its own sets and text while it fades out; within the list its items move by themselves.
        AnimatedContent(found, Modifier.fillMaxSize(), contentKey = { it?.first?.isEmpty() },
            transitionSpec = { DjmRecMotion.fadeTransform(reduced = reducedMotion) }, label = "sets") { shown ->
        val visible = shown?.first.orEmpty()
        if (visible.isEmpty()) {
            Column(Modifier.fillMaxSize(), Arrangement.spacedBy(8.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                if (shown != null) {
                    Text(stringResource(if (shown.second) R.string.library_empty else R.string.library_no_match), color = TextSecondary,
                        textAlign = TextAlign.Center)
                    findOlder()
                }
            }
        } else LazyVerticalGrid(GridCells.Adaptive(320.dp), Modifier.fillMaxSize(), gridState, contentPadding = PaddingValues(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(pluralStringResource(R.plurals.library_count, visible.size, visible.size) + " / " +
                    Formatter.formatShortFileSize(context, visible.sumOf { it.size }), color = TextSecondary, style = MaterialTheme.typography.bodySmall)
            }
            items(visible, key = { it.uri.toString() }) { recording ->
                var menu by remember { mutableStateOf(false) }
                val label = recording.label(context)
                val (mic, tracks) = recording.tracks.partition { PhoneMicTrack.isMicTrack(it.title) }
                Surface(Modifier.animateItem(), shape = RoundedCornerShape(16.dp), color = SurfaceDark) {
                    Row(Modifier.fillMaxWidth().clickable { focus.clearFocus(); play(recording) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (recording.isVideo) Icons.Default.Videocam else Icons.Default.GraphicEq, null, Modifier.size(28.dp), tint = AccentGreen)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            // Two lines: the end of a long name tells an edit or a later part from the original.
                            Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(listOfNotNull(recording.date(context), elapsedText(recording.duration), recording.extension.uppercase(),
                                Formatter.formatShortFileSize(context, recording.size),
                                if (tracks.isNotEmpty()) pluralStringResource(R.plurals.library_tracks, tracks.size, tracks.size) else null,
                                if (mic.isNotEmpty()) stringResource(R.string.mic_editor_tab_mic) else null).joinToString(" / "),
                                style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                        Box {
                            IconButton(onClick = { focus.clearFocus(); menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.library_actions_for, label)) }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.library_play)) }, onClick = { menu = false; play(recording) })
                                if (!recording.isVideo) DropdownMenuItem(text = { Text(stringResource(R.string.editor_title)) }, enabled = !busy, onClick = {
                                    menu = false
                                    SetPlayback.close()
                                    editing = recording
                                })
                                DropdownMenuItem(text = { Text(stringResource(R.string.library_share)) }, onClick = { menu = false; share(recording) })
                                DropdownMenuItem(text = { Text(stringResource(R.string.library_export_copy)) }, enabled = !busy, onClick = { menu = false; exporting = recording.uri; exportCopy.launch(recording.displayName) })
                                if (recording.tracks.isNotEmpty()) DropdownMenuItem(text = { Text(stringResource(R.string.library_export_tracks)) }, enabled = !busy,
                                    onClick = { menu = false; exporting = recording.uri; exportTracks.launch(null) })
                                DropdownMenuItem(text = { Text(stringResource(R.string.library_rename)) }, enabled = !busy, onClick = {
                                    menu = false
                                    rename = recording
                                    // The list shows the date for a name the app made, so there is nothing to change yet.
                                    renameText = if (RecordingLibrary.autoName(recording.title) == null) recording.title else ""
                                })
                                DropdownMenuItem(text = { Text(stringResource(R.string.library_delete), color = AccentRed) }, enabled = !busy, onClick = { menu = false; delete = recording })
                            }
                        }
                    }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) { Box(contentAlignment = Alignment.Center) { findOlder() } }
        }
        }
        // In the gap above the list, so the list stays where it is.
        this@Column.AnimatedVisibility(busy || loading, Modifier.offset(y = (-7).dp), enter = fadeIn(), exit = fadeOut()) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
        }
        // Another set takes over in the same player; only opening and closing it moves.
        AnimatedContent(playing, contentKey = { it != null }, transitionSpec = { DjmRecMotion.pageTransform(targetState != null, vertical = true, reduced = reducedMotion) }, label = "player") { set ->
            // As wide when empty, so it only folds down.
            Box(Modifier.fillMaxWidth()) { if (set != null) SetPlayer(set) }
        }
    }
    rename?.let { recording ->
        val set = recordings.filter { it.setName == recording.setName && it.isVideo == recording.isVideo }
        AlertDialog(onDismissRequest = { if (!busy) rename = null }, title = { Text(stringResource(R.string.library_rename)) },
        text = { OutlinedTextField(renameText, { renameText = it }, label = { Text(stringResource(R.string.library_name_label)) }, singleLine = true) },
        confirmButton = { TextButton(enabled = !busy && renameText.isNotBlank(), onClick = { change(set) {
            scope.launch {
                busy = true
                val requestedName = renameText
                stopIfPlaying(set)
                val result = withContext(Dispatchers.IO) { runCatching { RecordingLibrary.rename(context, recording, requestedName) } }
                busy = false
                result.onSuccess {
                    rename = null
                    refresh++
                    snackbarHostState.showSnackbar(resources.getString(R.string.library_renamed, requestedName))
                }.onFailure { error = it.message ?: resources.getString(R.string.library_rename_failed) }
            }
        } }) { Text(stringResource(R.string.library_save)) } }, dismissButton = { TextButton(onClick = { rename = null }, enabled = !busy) { Text(stringResource(R.string.action_cancel)) } })
    }
    delete?.let { recording ->
        var tracksGoing by remember(recording.uri) { mutableStateOf(0) }
        LaunchedEffect(recording.uri) {
            tracksGoing = withContext(Dispatchers.IO) { runCatching { RecordingLibrary.tracksDeletedWith(context, recording).size }.getOrDefault(0) }
        }
        AlertDialog(onDismissRequest = { if (!busy) delete = null }, title = { Text(stringResource(R.string.library_delete_title)) },
        text = { Text(listOfNotNull(recording.label(context),
            if (tracksGoing > 0) pluralStringResource(R.plurals.library_delete_tracks, tracksGoing, tracksGoing) else null,
            // Files of old versions and Android 10 have no Trash.
            stringResource(if (recording.legacyFile == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) R.string.library_delete_undo
                else R.string.library_delete_permanent)).joinToString("\n")) },
        confirmButton = { TextButton(enabled = !busy, onClick = { change(listOf(recording)) {
            val target = recording
            stopIfPlaying(listOf(target))
            scope.launch {
                busy = true
                val result = withContext(Dispatchers.IO) { runCatching { RecordingLibrary.trash(context, target) } }
                busy = false
                delete = null
                result.onSuccess { undoable ->
                    refresh++
                    if (undoable) {
                        val outcome = snackbarHostState.showSnackbar(
                            message = resources.getString(R.string.library_moved_to_trash), actionLabel = resources.getString(R.string.library_undo),
                            duration = SnackbarDuration.Long
                        )
                        if (outcome == SnackbarResult.ActionPerformed) {
                            withContext(Dispatchers.IO) { runCatching { RecordingLibrary.untrash(context, target) } }
                        }
                        refresh++
                    } else {
                        snackbarHostState.showSnackbar(resources.getString(R.string.library_deleted))
                    }
                }.onFailure {
                    error = resources.getString(R.string.library_delete_failed, target.displayName, it.message ?: resources.getString(R.string.library_file_busy))
                    refresh++
                }
            }
        } }) { Text(stringResource(R.string.library_delete), color = AccentRed) } }, dismissButton = { TextButton(onClick = { delete = null }, enabled = !busy) { Text(stringResource(R.string.library_keep)) } }) }
    editing?.let { recording ->
        SetEditorDialog(recording, onClose = { editing = null; refresh++ })
    }
    error?.let { message -> AlertDialog(onDismissRequest = { error = null }, title = { Text(stringResource(R.string.library_error_title)) },
        text = { Text(translated(message)) }, confirmButton = { TextButton(onClick = { error = null }) { Text(stringResource(R.string.action_ok)) } }) }
}

@Composable
private fun SetPlayer(set: SetPlayback.Playing) {
    val seeks by SetPlayback.seeks.collectAsState()
    var position by remember(set.recording.uri) { mutableLongStateOf(SetPlayback.positionMillis) }
    var dragged by remember(set.recording.uri) { mutableStateOf<Float?>(null) }
    LaunchedEffect(set, seeks) {
        do {
            position = SetPlayback.positionMillis
            delay(200)
        } while (set.playing)
    }
    val length = set.durationMillis.coerceAtLeast(1).toFloat()
    val shown = (dragged ?: position.toFloat()).coerceIn(0f, length)
    // On its side the phone has no room for more, or the list is gone.
    val oneLine = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val timeline: @Composable (Modifier) -> Unit = { modifier ->
        Slider(shown, { dragged = it }, modifier, enabled = set.ready, valueRange = 0f..length, onValueChangeFinished = {
            dragged?.let { SetPlayback.seekTo(it.toLong()) }
            dragged = null
        })
        Text("${elapsedText(shown.toLong())} / ${elapsedText(set.durationMillis)}", style = MaterialTheme.typography.labelSmall)
    }
    Surface(shape = RoundedCornerShape(16.dp), color = SurfaceVariantDark) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = if (oneLine) 4.dp else 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(enabled = set.ready, onClick = { if (set.playing) SetPlayback.pause() else SetPlayback.play() }) {
                    Icon(if (set.playing) Icons.Default.Pause else Icons.Default.PlayArrow, stringResource(if (set.playing) R.string.library_pause_playback else R.string.library_play_recording))
                }
                Text(set.recording.label(LocalContext.current), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (oneLine) timeline(Modifier.weight(1f).padding(horizontal = 12.dp))
                IconButton(onClick = SetPlayback::close) { Icon(Icons.Default.Close, stringResource(R.string.library_close_player)) }
            }
            if (!oneLine) timeline(Modifier)
        }
    }
}
