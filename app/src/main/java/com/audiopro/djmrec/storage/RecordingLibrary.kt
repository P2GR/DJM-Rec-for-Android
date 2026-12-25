package com.audiopro.djmrec.storage

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.os.Build
import android.os.Environment
import android.media.MediaMetadataRetriever
import android.text.format.DateUtils
import androidx.core.content.FileProvider
import com.audiopro.djmrec.R
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One file in a set's `<set name> tracks` folder (multitrack recording). */
data class LibraryTrack(val uri: Uri, val displayName: String, val size: Long) {
    val extension get() = displayName.substringAfterLast('.').lowercase()
    val title get() = displayName.substringBeforeLast('.')
}

data class LibraryRecording(
    val uri: Uri,
    val displayName: String,
    val size: Long,
    val duration: Long,
    val modified: Long,
    val legacyFile: File? = null,
    /** Every file in this set's tracks folder, all WAV parts included. */
    val tracks: List<LibraryTrack> = emptyList(),
    /** Saved before the app was reinstalled: Android lets the app read it, and asks the user before every change. */
    val foreign: Boolean = false
) {
    val extension get() = displayName.substringAfterLast('.').lowercase()
    val title get() = displayName.substringBeforeLast('.')
    /** The set's name without a WAV rollover `_partNN` suffix: what its tracks folder is named after. */
    val setName get() = RecordingLibrary.setNameOf(title)
    /** Tracks recorded with this file: same WAV part as the set itself. */
    val partTracks get() = tracks.filter { RecordingLibrary.partSuffixOf(it.title) == RecordingLibrary.partSuffixOf(title) }
    val isVideo get() = extension == "mp4"
    val mimeType get() = when (extension) {
        "mp4" -> "video/mp4"
        "flac" -> "audio/flac"
        "mp3" -> "audio/mpeg"
        else -> "audio/wav"
    }

    /** The name the user gave it, or else when it was recorded, and which part of the set it is. */
    fun label(context: Context): String {
        val auto = RecordingLibrary.autoName(title)
        return (if (auto == null) title else dateText(context, auto.first) + auto.second)
            .replace(Regex("_part0*(\\d+)(?=(_recovered)?$)")) { " " + context.getString(R.string.library_part, it.groupValues[1]) }
            .let { if (auto == null) it else it.replace("_recovered", " " + context.getString(R.string.library_recovered)).replace('_', ' ') }
    }

    /** When it was saved, for a set whose [label] does not say so. */
    fun date(context: Context): String? = if (RecordingLibrary.autoName(title) == null) dateText(context, modified) else null
}

private fun dateText(context: Context, millis: Long): String = DateUtils.formatDateTime(context, millis,
    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL)

/** Uses published MediaStore rows; never lists, renames or deletes an active capture. */
object RecordingLibrary {
    private const val ROOT = "Music/DJMRec/"
    // Crash recovery appends "_recovered"; the set keeps its tracks folder and part numbering.
    private val PART_SUFFIX = Regex("_part\\d{2}(?=(_recovered)?$)")
    private val SET_SUFFIX = Regex("(_part\\d{2})?(_recovered)?$")

    private val AUTO_NAME = Regex("(?:mix|video)_(\\d{8}_\\d{6})(?:_\\d{3}(?!\\d))?(.*)")
    private val AUTO_TIME = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")

    /** Start time and what follows it in a name the app made, such as `mix_20261219_010500_123_part02`; null for the user's own. */
    internal fun autoName(title: String): Pair<Long, String>? {
        val (time, rest) = AUTO_NAME.matchEntire(title)?.destructured ?: return null
        val start = runCatching { LocalDateTime.parse(time, AUTO_TIME) }.getOrNull() ?: return null
        return start.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() to rest
    }

    internal fun partSuffixOf(title: String): String = PART_SUFFIX.find(title)?.value.orEmpty()
    internal fun setNameOf(title: String): String = title.replace(SET_SUFFIX, "")
    /** The title of the file called [title] once its set is called [name]: a part keeps its number, as its tracks have it too. */
    internal fun renamed(title: String, name: String): String = setNameOf(name) + partSuffixOf(title)
    /** MediaStore RELATIVE_PATH of the tracks recorded with set [setName]. */
    internal fun tracksPath(setName: String): String = "$ROOT$setName tracks/"

    fun list(context: Context): List<LibraryRecording> {
        val tracks = listTracks(context)
        return (listSets(context).map { set -> set.copy(tracks = tracks[set.setName].orEmpty()) } + listVideos(context))
            .sortedByDescending { it.modified }
    }

    /** Published track files, by the set name their folder is named after. */
    private fun listTracks(context: Context): Map<String, List<LibraryTrack>> {
        val columns = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.SIZE, MediaStore.Audio.Media.RELATIVE_PATH)
        val found = mutableMapOf<String, MutableList<LibraryTrack>>()
        context.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, columns,
            "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ? AND ${MediaStore.Audio.Media.IS_PENDING}=0",
            arrayOf("$ROOT% tracks/"), "${MediaStore.Audio.Media.DISPLAY_NAME} ASC")?.use { cursor ->
            while (cursor.moveToNext()) {
                val folder = cursor.getString(3).removePrefix(ROOT).removeSuffix("/")
                if ('/' in folder) continue // only direct subfolders of Music/DJMRec
                found.getOrPut(folder.removeSuffix(" tracks")) { mutableListOf() } += LibraryTrack(
                    ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cursor.getLong(0)),
                    cursor.getString(1), cursor.getLong(2))
            }
        }
        return found
    }

    private fun listVideos(context: Context): List<LibraryRecording> = buildList {
        val columns = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DURATION, MediaStore.Video.Media.DATE_MODIFIED, MediaStore.Video.Media.OWNER_PACKAGE_NAME)
        context.contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, columns,
            "${MediaStore.Video.Media.RELATIVE_PATH}=? AND ${MediaStore.Video.Media.IS_PENDING}=0 AND ${MediaStore.Video.Media.MIME_TYPE}=?",
            arrayOf("${VideoOutputManager.RELATIVE_PATH}/", "video/mp4"), null)?.use { cursor ->
            while (cursor.moveToNext()) add(LibraryRecording(
                ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cursor.getLong(0)), cursor.getString(1),
                cursor.getLong(2), cursor.getLong(3), cursor.getLong(4) * 1000, foreign = cursor.getString(5) != context.packageName))
        }
    }

    private fun listSets(context: Context): List<LibraryRecording> {
        val columns = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.SIZE, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DATE_MODIFIED, MediaStore.Audio.Media.IS_PENDING,
            MediaStore.Audio.Media.OWNER_PACKAGE_NAME)
        val indexedNames = mutableSetOf<String>()
        return buildList {
            context.contentResolver.query(includingPending(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI), columns,
                "${MediaStore.Audio.Media.RELATIVE_PATH}=?",
                arrayOf("Music/DJMRec/"), "${MediaStore.Audio.Media.DATE_MODIFIED} DESC")?.use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(1)
                    indexedNames += name
                    if (cursor.getInt(5) != 0) continue
                    if (name.substringAfterLast('.').lowercase() !in listOf("wav", "flac", "mp3")) continue
                    add(LibraryRecording(ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        cursor.getLong(0)), name, cursor.getLong(2), cursor.getLong(3), cursor.getLong(4) * 1000,
                        foreign = cursor.getString(6) != context.packageName))
                }
            }
            // Older versions wrote direct files. Keep them accessible without moving or
            // deleting originals; exclude indexed rows, including every pending capture. From
            // Android 11 on, pending and trashed files sit there under a hidden name (".pending-…").
            val publicDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "DJMRec")
            val privateDir = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)?.let { File(it, "DJMRec") }
            listOfNotNull(publicDir, privateDir).forEach { dir ->
                dir.listFiles().orEmpty().filter { file ->
                    file.isFile && !file.isHidden && file.extension.lowercase() in listOf("wav", "flac", "mp3") &&
                        (dir != publicDir || file.name !in indexedNames)
                }.forEach { file ->
                    val duration = runCatching {
                        val metadata = MediaMetadataRetriever()
                        try {
                            metadata.setDataSource(file.absolutePath)
                            metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                        } finally { metadata.release() }
                    }.getOrDefault(0L)
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    add(LibraryRecording(uri, file.name, file.length(), duration, file.lastModified(), file))
                }
            }
        }
    }

    /** Other files of the same set (its MP3 copy, other WAV parts) that share its tracks. */
    private fun siblings(context: Context, recording: LibraryRecording): List<LibraryRecording> =
        listSets(context).filter { it.uri != recording.uri && it.setName == recording.setName }

    /** Renames the whole set: its MP3 copy, its other WAV parts and its tracks only belong to it by name. */
    fun rename(context: Context, recording: LibraryRecording, input: String) {
        val name = setNameOf(RecordingNamePolicy.displayName(input, recording.extension).substringBeforeLast('.'))
        require(name.isNotEmpty()) { context.getString(R.string.library_name_empty) }
        val (set, others) = (if (recording.isVideo) listVideos(context) else listSets(context)).partition { it.setName == recording.setName }
        require(others.none { it.setName.equals(name, true) }) { context.getString(R.string.library_error_name_taken) }
        // The rest follows the name this one gets, see [savedName].
        val setName = setNameOf(renameFile(context, recording, renamed(recording.title, name)))
        set.filter { it.uri != recording.uri }.forEach { renameFile(context, it, renamed(it.title, setName)) }
        if (setName == recording.setName) return
        val moved = ContentValues().apply { put(MediaStore.Audio.Media.RELATIVE_PATH, tracksPath(setName)) }
        recording.tracks.forEach { track ->
            check(context.contentResolver.update(track.uri, moved, null, null) == 1) {
                context.getString(R.string.library_error_tracks_not_moved, "${recording.setName} tracks")
            }
        }
    }

    /** Returns the title the file got. */
    private fun renameFile(context: Context, recording: LibraryRecording, title: String): String {
        val name = "$title.${recording.extension}"
        recording.legacyFile?.let { source ->
            val target = File(source.parentFile, name)
            check(source.name == name || (!target.exists() && source.renameTo(target))) { context.getString(R.string.library_error_rename) }
            return title
        }
        check(context.contentResolver.update(recording.uri, ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
        }, "${MediaStore.Audio.Media.IS_PENDING}=0", null) == 1) { context.getString(R.string.library_error_rename) }
        return savedName(context, recording.uri)?.substringBeforeLast('.') ?: title
    }

    /** Android adds " (1)" to a name that is in use, also by a file from before a reinstall that the app cannot see. */
    fun savedName(context: Context, uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(MediaStore.Audio.Media.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }

    fun delete(context: Context, recording: LibraryRecording) {
        recording.legacyFile?.let { file ->
            check(file.delete()) { context.getString(R.string.library_error_delete) }
            return
        }
        check(context.contentResolver.delete(recording.uri, "${MediaStore.Audio.Media.IS_PENDING}=0", null) == 1) {
            context.getString(R.string.library_error_delete)
        }
    }

    /** Tracks that go with [recording] when it is deleted: none while another file of the set remains. */
    fun tracksDeletedWith(context: Context, recording: LibraryRecording): List<LibraryTrack> =
        if (recording.tracks.isEmpty() || siblings(context, recording).isNotEmpty()) emptyList() else recording.tracks

    /**
     * Moves a recording to the system Trash so the delete can be undone (own MediaStore rows).
     * Returns true when an undo is possible; legacy file-based recordings and Android 10 fall back
     * to a permanent delete. Throws when neither works.
     */
    fun trash(context: Context, recording: LibraryRecording): Boolean {
        recording.legacyFile?.let { file ->
            check(file.delete()) { context.getString(R.string.library_error_delete) }
            return false
        }
        val tracks = tracksDeletedWith(context, recording)
        val trashed = setTrashed(context, recording.uri, true)
        if (!trashed) {
            // Where Android has a Trash the user was promised an undo.
            check(Build.VERSION.SDK_INT < Build.VERSION_CODES.R) { context.getString(R.string.library_file_busy) }
            delete(context, recording)
            tracks.forEach { runCatching { context.contentResolver.delete(it.uri, null, null) } }
            return false
        }
        tracks.forEach { setTrashed(context, it.uri, true) }
        return true
    }

    /** Moves single track files to the Trash, or deletes them where Android has none. */
    fun trashTracks(context: Context, tracks: List<Uri>) = tracks.forEach {
        if (!setTrashed(context, it, true)) runCatching { context.contentResolver.delete(it, null, null) }
    }

    /** Reverses [trash] while the undo snackbar is still on screen, tracks included. */
    fun untrash(context: Context, recording: LibraryRecording) {
        (listOf(recording.uri) + recording.tracks.map { it.uri }).forEach { setTrashed(context, it, false) }
    }

    private fun setTrashed(context: Context, uri: Uri, trashed: Boolean): Boolean = runCatching {
        // Android 10 takes this too, but then keeps the file forever, out of sight.
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && context.contentResolver.update(uri, ContentValues().apply {
            put(MediaStore.MediaColumns.IS_TRASHED, if (trashed) 1 else 0)
        }, if (trashed) "${MediaStore.Audio.Media.IS_PENDING}=0" else null, null) == 1
    }.getOrDefault(false)

    /**
     * Copies the set's tracks into a new "<set name> tracks" folder inside [tree], a folder the
     * user picked. Returns the number of files copied.
     */
    fun exportTracks(context: Context, recording: LibraryRecording, tree: Uri): Int {
        val resolver = context.contentResolver
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val folder = checkNotNull(DocumentsContract.createDocument(resolver, parent,
            DocumentsContract.Document.MIME_TYPE_DIR, "${recording.setName} tracks")) { context.getString(R.string.library_error_create_folder) }
        recording.tracks.forEach { track ->
            val mime = when (track.extension) { "flac" -> "audio/flac"; "mp3" -> "audio/mpeg"; else -> "audio/wav" }
            val target = checkNotNull(DocumentsContract.createDocument(resolver, folder, mime, track.displayName)) {
                context.getString(R.string.library_error_create_file, track.displayName)
            }
            resolver.openInputStream(track.uri).use { source ->
                checkNotNull(source) { context.getString(R.string.library_error_open_file, track.displayName) }
                resolver.openOutputStream(target, "wt").use { out ->
                    checkNotNull(out) { context.getString(R.string.library_error_write_file, track.displayName) }
                    source.copyTo(out)
                }
            }
        }
        return recording.tracks.size
    }

    fun export(context: Context, recording: LibraryRecording, destination: Uri) {
        check(destination != recording.uri) { context.getString(R.string.library_error_same_destination) }
        context.contentResolver.openInputStream(recording.uri).use { source ->
            checkNotNull(source) { context.getString(R.string.library_error_open_recording) }
            context.contentResolver.openOutputStream(destination, "wt").use { target ->
                checkNotNull(target) { context.getString(R.string.library_error_open_destination) }
                source.copyTo(target)
            }
        }
    }
}
