package com.audiopro.djmrec.storage

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.os.Environment
import android.media.MediaMetadataRetriever
import androidx.core.content.FileProvider
import com.audiopro.djmrec.R
import java.io.File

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
    val tracks: List<LibraryTrack> = emptyList()
) {
    val extension get() = displayName.substringAfterLast('.').lowercase()
    val title get() = displayName.substringBeforeLast('.')
    /** The set's name without a WAV rollover `_partNN` suffix: what its tracks folder is named after. */
    val setName get() = RecordingLibrary.setNameOf(title)
    /** Tracks recorded with this file: same WAV part as the set itself. */
    val partTracks get() = tracks.filter { RecordingLibrary.partSuffixOf(it.title) == RecordingLibrary.partSuffixOf(title) }
    val mimeType get() = when (extension) {
        "flac" -> "audio/flac"
        "mp3" -> "audio/mpeg"
        else -> "audio/wav"
    }
}

/** Uses published MediaStore rows; never lists, renames or deletes an active capture. */
object RecordingLibrary {
    private const val ROOT = "Music/DJMRec/"
    // Crash recovery appends "_recovered"; the set keeps its tracks folder and part numbering.
    private val PART_SUFFIX = Regex("_part\\d{2}(?=(_recovered)?$)")
    private val SET_SUFFIX = Regex("(_part\\d{2})?(_recovered)?$")

    internal fun partSuffixOf(title: String): String = PART_SUFFIX.find(title)?.value.orEmpty()
    internal fun setNameOf(title: String): String = title.replace(SET_SUFFIX, "")
    /** MediaStore RELATIVE_PATH of the tracks recorded with set [setName]. */
    internal fun tracksPath(setName: String): String = "$ROOT$setName tracks/"

    fun list(context: Context): List<LibraryRecording> {
        val tracks = listTracks(context)
        return listSets(context).map { set -> set.copy(tracks = tracks[set.setName].orEmpty()) }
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

    private fun listSets(context: Context): List<LibraryRecording> {
        val columns = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.SIZE, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DATE_MODIFIED, MediaStore.Audio.Media.IS_PENDING)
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
                        cursor.getLong(0)), name, cursor.getLong(2), cursor.getLong(3), cursor.getLong(4) * 1000))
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
        }.sortedByDescending { it.modified }
    }

    /** Other files of the same set (its MP3 copy, other WAV parts) that share its tracks. */
    private fun siblings(context: Context, recording: LibraryRecording): List<LibraryRecording> =
        listSets(context).filter { it.uri != recording.uri && it.setName == recording.setName }

    fun rename(context: Context, recording: LibraryRecording, input: String) {
        val name = RecordingNamePolicy.displayName(input, recording.extension)
        val sets = listSets(context)
        require(sets.none { it.uri != recording.uri && it.displayName.equals(name, true) }) { context.getString(R.string.library_error_name_taken) }
        val newSetName = setNameOf(name.substringBeforeLast('.'))
        val movesTracks = recording.tracks.isNotEmpty() && newSetName != recording.setName &&
            sets.none { it.uri != recording.uri && it.setName == recording.setName }
        // Joining another set's tracks folder would mix two sets' tracks.
        require(!movesTracks || sets.none { it.uri != recording.uri && it.setName.equals(newSetName, true) }) { context.getString(R.string.library_error_set_name_taken) }
        recording.legacyFile?.let { source ->
            val target = File(source.parentFile, name)
            if (source.name == name) return
            check(!target.exists() && source.renameTo(target)) { context.getString(R.string.library_error_rename) }
            return
        }
        check(context.contentResolver.update(recording.uri, ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
        }, "${MediaStore.Audio.Media.IS_PENDING}=0", null) == 1) { context.getString(R.string.library_error_rename) }
        // The tracks folder follows the set's name; while another file of the set keeps the old
        // name (its MP3 copy, another WAV part) the folder stays with that one.
        if (movesTracks) {
            val moved = ContentValues().apply { put(MediaStore.Audio.Media.RELATIVE_PATH, tracksPath(newSetName)) }
            recording.tracks.forEach { track ->
                check(context.contentResolver.update(track.uri, moved, null, null) == 1) {
                    context.getString(R.string.library_error_tracks_not_moved, "${recording.setName} tracks")
                }
            }
        }
    }

    fun delete(context: Context, recording: LibraryRecording) {
        recording.legacyFile?.let { file ->
            check(file.delete()) { context.getString(R.string.library_error_delete) }
            return
        }
        check(context.contentResolver.delete(recording.uri, "${MediaStore.Audio.Media.IS_PENDING}=0", null) == 1) {
            context.getString(R.string.library_error_delete)
        }
    }

    /**
     * Moves a recording to the system Trash so the delete can be undone (own MediaStore rows).
     * Returns true when an undo is possible; legacy file-based recordings fall back to a
     * permanent delete. Throws when neither works.
     */
    /** Tracks that go with [recording] when it is deleted: none while another file of the set remains. */
    fun tracksDeletedWith(context: Context, recording: LibraryRecording): List<LibraryTrack> =
        if (recording.tracks.isEmpty() || siblings(context, recording).isNotEmpty()) emptyList() else recording.tracks

    fun trash(context: Context, recording: LibraryRecording): Boolean {
        recording.legacyFile?.let { file ->
            check(file.delete()) { context.getString(R.string.library_error_delete) }
            return false
        }
        val tracks = tracksDeletedWith(context, recording)
        val trashed = setTrashed(context, recording.uri, true)
        if (!trashed) {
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
        context.contentResolver.update(uri, ContentValues().apply {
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
