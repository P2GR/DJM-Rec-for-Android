package com.audiopro.djmrec.ui

import android.content.Intent
import android.database.ContentObserver
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.audiopro.djmrec.R
import com.audiopro.djmrec.editor.SetEditor
import com.audiopro.djmrec.translated
import com.audiopro.djmrec.storage.*
import com.audiopro.djmrec.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun LibraryScreen(onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var recordings by remember { mutableStateOf<List<LibraryRecording>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var selected by remember { mutableStateOf<LibraryRecording?>(null) }
    var rename by remember { mutableStateOf<LibraryRecording?>(null) }
    var renameText by remember { mutableStateOf("") }
    var delete by remember { mutableStateOf<LibraryRecording?>(null) }
    // From the editor itself, so a rotation reopens the set being edited.
    var editing by remember { mutableStateOf(SetEditor.recording) }
    var exportTarget by remember { mutableStateOf<LibraryRecording?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val target = exportTarget
        if (uri != null && target != null) scope.launch {
            busy = true
            withContext(Dispatchers.IO) { runCatching { RecordingLibrary.export(context, target, uri) } }
                .onSuccess { snackbarHostState.showSnackbar(resources.getString(R.string.library_exported, target.displayName)) }
                .onFailure { error = it.message ?: resources.getString(R.string.library_export_failed) }
            busy = false
        }
        exportTarget = null
    }
    var tracklist by remember { mutableStateOf<LibraryRecording?>(null) }
    var markers by remember { mutableStateOf<List<TrackMarker>>(emptyList()) }
    LaunchedEffect(tracklist) {
        markers = tracklist?.let { withContext(Dispatchers.IO) { TrackMarkerStore.read(context, it.uri) } }.orEmpty()
    }
    val saveCue = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-cue")) { uri ->
        val target = tracklist
        if (uri != null && target != null) scope.launch {
            val sheet = Tracklist.cueSheet(target.title, target.displayName, markers)
            withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(sheet.toByteArray()) } }
            }.onSuccess { snackbarHostState.showSnackbar(resources.getString(R.string.library_cue_saved, target.displayName)) }
                .onFailure { error = resources.getString(R.string.library_cue_failed) }
        }
    }
    var tracksTarget by remember { mutableStateOf<LibraryRecording?>(null) }
    val exportTracks = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val target = tracksTarget
        if (tree != null && target != null) scope.launch {
            busy = true
            withContext(Dispatchers.IO) { runCatching { RecordingLibrary.exportTracks(context, target, tree) } }
                .onSuccess { snackbarHostState.showSnackbar(resources.getQuantityString(R.plurals.library_tracks_exported, it, it, "${target.setName} tracks")) }
                .onFailure { error = it.message ?: resources.getString(R.string.library_tracks_export_failed) }
            busy = false
        }
        tracksTarget = null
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
    val listState = rememberLazyListState()
    // A new recording or edit goes on top, where the list would otherwise keep it just out of view.
    LaunchedEffect(recordings.firstOrNull()?.uri) { listState.scrollToItem(0) }
    LaunchedEffect(refresh) {
        withContext(Dispatchers.IO) { runCatching { RecordingLibrary.list(context) } }
            .onSuccess { recordings = it }.onFailure { error = it.message ?: resources.getString(R.string.library_load_failed) }
        loading = false
    }
    DisposableEffect(Unit) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { refresh++ }
        }
        context.contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.library_title), style = MaterialTheme.typography.headlineSmall)
                Text(pluralStringResource(R.plurals.library_count, recordings.size, recordings.size) + " / ${sizeLabel(recordings.sumOf { it.size })}", color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = { refresh++ }) { Icon(Icons.Default.Refresh, stringResource(R.string.library_refresh)) }
        }
        OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { Text(stringResource(R.string.library_search)) }, leadingIcon = { Icon(Icons.Default.Search, null) })
        val found = if (loading) null else recordings.filter { it.displayName.contains(query, ignoreCase = true) } to query.isBlank()
        Box(Modifier.weight(1f).fillMaxWidth()) {
        // Each side keeps its own sets and text while it fades out; within the list its items move by themselves.
        AnimatedContent(found, Modifier.fillMaxSize(), contentKey = { it?.first?.isEmpty() },
            transitionSpec = { DjmRecMotion.fadeTransform(reduced = reducedMotion) }, label = "sets") { shown ->
        val visible = shown?.first.orEmpty()
        if (visible.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (shown != null) Text(stringResource(if (shown.second) R.string.library_empty else R.string.library_no_match), color = TextSecondary)
            }
        } else LazyColumn(Modifier.fillMaxSize(), listState, verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 8.dp)) {
            items(visible, key = { it.uri.toString() }) { recording ->
                var menu by remember { mutableStateOf(false) }
                val (mic, tracks) = recording.tracks.partition { PhoneMicTrack.isMicTrack(it.title) }
                Surface(Modifier.animateItem(), shape = RoundedCornerShape(16.dp), color = SurfaceDark) {
                    Row(Modifier.fillMaxWidth().clickable { selected = recording }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.GraphicEq, null, Modifier.size(28.dp), tint = AccentGreen)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            // Two lines: the end of a long name tells an edit or a later part from the original.
                            Text(recording.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("${recording.extension.uppercase()} / ${elapsedText(recording.duration)} / ${sizeLabel(recording.size)}" +
                                    (if (tracks.isNotEmpty()) " / " + pluralStringResource(R.plurals.library_tracks, tracks.size, tracks.size) else "") +
                                    if (mic.isNotEmpty()) " / " + stringResource(R.string.mic_editor_tab_mic) else "",
                                style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.library_actions_for, recording.title)) }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.library_play)) }, onClick = { menu = false; selected = recording })
                                DropdownMenuItem(text = { Text(stringResource(R.string.editor_title)) }, enabled = !busy, onClick = {
                                    menu = false
                                    selected = selected?.takeUnless { it.uri == recording.uri }
                                    editing = recording
                                })
                                DropdownMenuItem(text = { Text(stringResource(R.string.library_share)) }, onClick = { menu = false; share(recording) })
                                DropdownMenuItem(text = { Text(stringResource(R.string.library_tracklist)) }, onClick = { menu = false; tracklist = recording })
                                DropdownMenuItem(text = { Text(stringResource(R.string.library_export_copy)) }, enabled = !busy, onClick = { menu = false; exportTarget = recording; export.launch(recording.displayName) })
                                if (recording.tracks.isNotEmpty()) DropdownMenuItem(text = { Text(stringResource(R.string.library_export_tracks)) }, enabled = !busy,
                                    onClick = { menu = false; tracksTarget = recording; exportTracks.launch(null) })
                                DropdownMenuItem(text = { Text(stringResource(R.string.library_rename)) }, enabled = !busy, onClick = { menu = false; rename = recording; renameText = recording.title })
                                DropdownMenuItem(text = { Text(stringResource(R.string.library_delete), color = AccentRed) }, enabled = !busy, onClick = { menu = false; delete = recording })
                            }
                        }
                    }
                }
            }
        }
        }
        // In the gap above the list, so the list stays where it is.
        this@Column.AnimatedVisibility(busy || loading, Modifier.offset(y = (-7).dp), enter = fadeIn(), exit = fadeOut()) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        }
        // Another set takes over in the same player; only opening and closing it moves.
        AnimatedContent(selected, contentKey = { it != null }, transitionSpec = { DjmRecMotion.pageTransform(targetState != null, vertical = true, reduced = reducedMotion) }, label = "player") { recording ->
            // As wide when empty, so it only folds down.
            Box(Modifier.fillMaxWidth()) { if (recording != null) SetPlayer(recording, onClose = { selected = null }, onError = { error = it }) }
        }
        SnackbarHost(snackbarHostState, Modifier.fillMaxWidth())
    }
    rename?.let { recording -> AlertDialog(onDismissRequest = { if (!busy) rename = null }, title = { Text(stringResource(R.string.library_rename_title)) },
        text = { OutlinedTextField(renameText, { renameText = it }, label = { Text(stringResource(R.string.library_name_label)) }, singleLine = true) },
        confirmButton = { TextButton(enabled = !busy, onClick = {
            scope.launch {
                busy = true
                val requestedName = renameText
                selected = selected?.takeUnless { it.uri == recording.uri }
                withContext(Dispatchers.IO) { runCatching { RecordingLibrary.rename(context, recording, requestedName) } }
                    .onSuccess {
                        rename = null
                        refresh++
                        snackbarHostState.showSnackbar(resources.getString(R.string.library_renamed, requestedName))
                    }
                    .onFailure { error = it.message ?: resources.getString(R.string.library_rename_failed) }
                busy = false
            }
        }) { Text(stringResource(R.string.library_save)) } }, dismissButton = { TextButton(onClick = { rename = null }, enabled = !busy) { Text(stringResource(R.string.action_cancel)) } }) }
    delete?.let { recording ->
        var tracksGoing by remember(recording.uri) { mutableStateOf(0) }
        LaunchedEffect(recording.uri) {
            tracksGoing = withContext(Dispatchers.IO) { runCatching { RecordingLibrary.tracksDeletedWith(context, recording).size }.getOrDefault(0) }
        }
        AlertDialog(onDismissRequest = { if (!busy) delete = null }, title = { Text(stringResource(R.string.library_delete_title)) },
        text = { Text(listOfNotNull(recording.displayName,
            if (tracksGoing > 0) pluralStringResource(R.plurals.library_delete_tracks, tracksGoing, tracksGoing) else null,
            stringResource(R.string.library_delete_undo)).joinToString("\n")) },
        confirmButton = { TextButton(enabled = !busy, onClick = {
            val target = recording
            selected = selected?.takeUnless { it.uri == target.uri }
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
                            duration = SnackbarDuration.Short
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
        }) { Text(stringResource(R.string.library_delete), color = AccentRed) } }, dismissButton = { TextButton(onClick = { delete = null }, enabled = !busy) { Text(stringResource(R.string.library_keep)) } }) }
    tracklist?.let { recording -> AlertDialog(onDismissRequest = { tracklist = null }, title = { Text(stringResource(R.string.library_tracklist_title)) },
        text = { LazyColumn {
            if (markers.isEmpty()) item { Text(stringResource(R.string.library_no_markers)) }
            items(markers) { Text("${elapsedText(it.positionMillis)}  ${it.label}", Modifier.padding(vertical = 6.dp)) }
        } },
        confirmButton = { TextButton(enabled = markers.isNotEmpty(), onClick = {
            runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, Tracklist.youtubeChapters(markers))
            }, resources.getString(R.string.library_share_chapters_chooser))) }.onFailure { error = resources.getString(R.string.library_no_share_app) }
        }) { Text(stringResource(R.string.library_share_chapters)) } },
        dismissButton = { Row {
            TextButton(enabled = markers.isNotEmpty(), onClick = { saveCue.launch("${recording.title}.cue") }) { Text(stringResource(R.string.library_save_cue)) }
            TextButton(onClick = { tracklist = null }) { Text(stringResource(R.string.action_close)) }
        } }) }
    editing?.let { recording ->
        SetEditorDialog(recording, onClose = { editing = null; refresh++ })
    }
    error?.let { message -> AlertDialog(onDismissRequest = { error = null }, title = { Text(stringResource(R.string.library_error_title)) },
        text = { Text(translated(message)) }, confirmButton = { TextButton(onClick = { error = null }) { Text(stringResource(R.string.action_ok)) } }) }
}

@Composable
private fun SetPlayer(recording: LibraryRecording, onClose: () -> Unit, onError: (String) -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val player = remember(recording.uri) { MediaPlayer() }
    var ready by remember(recording.uri) { mutableStateOf(false) }
    var playing by remember(recording.uri) { mutableStateOf(false) }
    var position by remember(recording.uri) { mutableLongStateOf(0L) }
    var duration by remember(recording.uri) { mutableLongStateOf(recording.duration) }
    DisposableEffect(player) {
        player.setOnPreparedListener { ready = true; duration = it.duration.toLong(); it.start(); playing = true }
        player.setOnCompletionListener { playing = false; position = duration }
        player.setOnErrorListener { _, _, _ -> playing = false; ready = false; onError(resources.getString(R.string.library_play_failed)); true }
        runCatching { player.setDataSource(context, recording.uri); player.prepareAsync() }.onFailure { onError(resources.getString(R.string.library_open_failed)) }
        onDispose { player.release() }
    }
    LaunchedEffect(player, playing) { while (playing) { position = runCatching { player.currentPosition.toLong() }.getOrDefault(position); delay(200) } }
    Surface(shape = RoundedCornerShape(16.dp), color = SurfaceVariantDark) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(enabled = ready, onClick = { if (playing) player.pause() else player.start(); playing = !playing }) {
                    Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, stringResource(if (playing) R.string.library_pause_playback else R.string.library_play_recording))
                }
                Text(recording.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                // Silent at once, also while the player slides away.
                IconButton(onClick = { if (playing) player.pause(); onClose() }) { Icon(Icons.Default.Close, stringResource(R.string.library_close_player)) }
            }
            Slider(position.toFloat().coerceIn(0f, duration.coerceAtLeast(1).toFloat()),
                { position = it.toLong(); player.seekTo(it.toInt()) }, enabled = ready,
                valueRange = 0f..duration.coerceAtLeast(1).toFloat())
            Text("${elapsedText(position)} / ${elapsedText(duration)}", style = MaterialTheme.typography.labelSmall)
        }
    }
}

private fun sizeLabel(bytes: Long): String = String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)
