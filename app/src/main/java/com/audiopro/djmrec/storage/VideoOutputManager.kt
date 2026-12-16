package com.audiopro.djmrec.storage

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore

data class PendingVideoOutput(
    val uri: Uri,
    val descriptor: ParcelFileDescriptor,
    val displayName: String
)

/**
 * MP4 video segments, and the file they are joined into, in Movies/DJMRec. Each file stays pending
 * (hidden from other apps) until its MP4 index is written, then it is published.
 */
object VideoOutputManager {
    private const val RELATIVE_PATH = "Movies/DJMRec"

    fun create(context: Context, displayName: String): PendingVideoOutput? = runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, RELATIVE_PATH)
            put(MediaStore.Video.Media.IS_PENDING, 1)
            put(MediaStore.Video.Media.DATE_ADDED, System.currentTimeMillis() / 1000)
        }
        val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@runCatching null
        val descriptor = context.contentResolver.openFileDescriptor(uri, "rw")
        if (descriptor == null) {
            runCatching { context.contentResolver.delete(uri, null, null) }
            return@runCatching null
        }
        PendingVideoOutput(uri, descriptor, displayName)
    }.getOrNull()

    fun finalize(context: Context, output: PendingVideoOutput, durationMillis: Long): Boolean {
        runCatching { output.descriptor.close() }
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.IS_PENDING, 0)
            put(MediaStore.Video.Media.DURATION, durationMillis.coerceAtLeast(0))
            put(MediaStore.Video.Media.DATE_MODIFIED, System.currentTimeMillis() / 1000)
        }
        return runCatching {
            context.contentResolver.update(output.uri, values, null, null) == 1
        }.getOrDefault(false)
    }

    fun abandon(context: Context, output: PendingVideoOutput) {
        runCatching { output.descriptor.close() }
        runCatching { context.contentResolver.delete(output.uri, null, null) }
    }

    /** Renames a published video; on failure it keeps its name. */
    fun rename(context: Context, uri: Uri, displayName: String) {
        val values = ContentValues().apply { put(MediaStore.Video.Media.DISPLAY_NAME, displayName) }
        runCatching { context.contentResolver.update(uri, values, null, null) }
    }

    fun delete(context: Context, uri: Uri) {
        runCatching { context.contentResolver.delete(uri, null, null) }
    }

    /**
     * Removes files a crash left pending and returns their names. MediaMuxer writes the MP4 index
     * only when a file is closed, so such a segment cannot be played; the published segments before
     * it are safe. A half-written joined file is removed too: its parts are only deleted once it is published.
     */
    fun removeInterrupted(context: Context): List<String> = runCatching {
        val pending = mutableListOf<Pair<Uri, String>>()
        // A plain query hides pending rows, even the app's own (AOSP MediaProvider, Android 10 to 14).
        // shortcut: legacy flag, deprecated since Android 11 but still honoured in 14; switch to QUERY_ARG_MATCH_PENDING if a MediaProvider drops it.
        @Suppress("DEPRECATION")
        val videos = MediaStore.setIncludePending(MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
        context.contentResolver.query(
            videos,
            arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME),
            "${MediaStore.Video.Media.IS_PENDING}=1 AND ${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?",
            arrayOf("$RELATIVE_PATH%"),
            null
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
            while (cursor.moveToNext()) {
                pending += ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cursor.getLong(idColumn)) to
                    cursor.getString(nameColumn).orEmpty()
            }
        }
        pending.filter { (uri, _) -> runCatching { context.contentResolver.delete(uri, null, null) == 1 }.getOrDefault(false) }
            .map { it.second }
    }.getOrDefault(emptyList())

    internal fun displayName(sessionId: String, segmentIndex: Int): String =
        "video_${sessionId}_part${segmentIndex.toString().padStart(2, '0')}.mp4"

    /** Today's segment name without the part suffix; numbered only when Android 10 needs several files. */
    internal fun joinedName(sessionId: String, file: Int, files: Int): String =
        if (files == 1) "video_$sessionId.mp4" else "video_${sessionId}_$file.mp4"

    internal fun isSegment(displayName: String): Boolean = "_part" in displayName
}
