package com.audiopro.djmrec.storage

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** A track boundary in a recording, at its position in that file. */
data class TrackMarker(val positionMillis: Long, val label: String)

/**
 * Non-destructive track boundaries, kept in app storage per recording URI (MediaStore IDs
 * survive renames). The audio stays one continuous file; cue sheets and chapters are made
 * from these on export.
 */
object TrackMarkerStore {
    private fun file(context: Context, uri: Uri): AtomicFile {
        val key = MessageDigest.getInstance("SHA-256").digest(uri.toString().toByteArray())
            .joinToString("") { "%02x".format(it) }
        return AtomicFile(File(File(context.filesDir, "track-markers").apply { mkdirs() }, "$key.json"))
    }

    @Synchronized
    fun read(context: Context, uri: Uri): List<TrackMarker> = runCatching {
        val array = JSONArray(file(context, uri).readFully().toString(Charsets.UTF_8))
        List(array.length()) { index ->
            val item = array.getJSONObject(index)
            TrackMarker(item.getLong("positionMillis"), item.getString("label"))
        }
    }.getOrDefault(emptyList())

    /** Adds a manual marker; a second tap within a second is ignored. True when one was added. */
    @Synchronized
    fun add(context: Context, uri: Uri, positionMillis: Long): Boolean {
        val markers = read(context, uri)
        if (markers.any { kotlin.math.abs(positionMillis - it.positionMillis) < 1_000 }) return false
        write(context, uri, (markers + TrackMarker(positionMillis.coerceAtLeast(0), "Track ${markers.size + 1}"))
            .sortedBy { it.positionMillis })
        return true
    }

    /** Saves [markers] for [uri] as they are, e.g. shifted for an edited copy. */
    @Synchronized
    fun replace(context: Context, uri: Uri, markers: List<TrackMarker>) {
        if (markers.isNotEmpty()) write(context, uri, markers.sortedBy { it.positionMillis })
    }

    private fun write(context: Context, uri: Uri, markers: List<TrackMarker>) {
        val array = JSONArray()
        markers.forEach { marker ->
            array.put(JSONObject().put("positionMillis", marker.positionMillis).put("label", marker.label))
        }
        val atomic = file(context, uri)
        val output = atomic.startWrite()
        try {
            output.write(array.toString().toByteArray())
            atomic.finishWrite(output)
        } catch (error: Exception) {
            atomic.failWrite(output)
            throw error
        }
    }
}

/** Text exports of a set's markers. */
object Tracklist {
    /** A marker this close to the start is the opening track; YouTube also needs chapters >= 10 s apart. */
    private const val MIN_GAP_MILLIS = 10_000L

    /** Markers as tracks starting at 0:00: a late first marker gets an "Intro" before it. */
    internal fun tracks(markers: List<TrackMarker>): List<TrackMarker> {
        val sorted = markers.sortedBy { it.positionMillis }
        val starts = when {
            sorted.isEmpty() -> return emptyList()
            sorted.first().positionMillis < MIN_GAP_MILLIS -> listOf(sorted.first().copy(positionMillis = 0)) + sorted.drop(1)
            else -> listOf(TrackMarker(0, "Intro")) + sorted
        }
        return starts.fold(emptyList()) { kept, marker ->
            if (kept.isNotEmpty() && marker.positionMillis - kept.last().positionMillis < MIN_GAP_MILLIS) kept else kept + marker
        }
    }

    /** YouTube chapters for a video description: "0:00 Intro" lines, h:mm:ss past an hour. */
    fun youtubeChapters(markers: List<TrackMarker>): String {
        val tracks = tracks(markers)
        val hours = (tracks.lastOrNull()?.positionMillis ?: 0) >= 3_600_000
        return tracks.joinToString("\n") { marker ->
            val seconds = marker.positionMillis / 1000
            val time = if (hours) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
                else "%d:%02d".format(seconds / 60, seconds % 60)
            "$time ${oneLine(marker.label)}"
        }
    }

    /** A cue sheet for [fileName] (in the same folder), so players and taggers split the set. */
    fun cueSheet(title: String, fileName: String, markers: List<TrackMarker>): String = buildString {
        val type = if (fileName.endsWith(".mp3", ignoreCase = true)) "MP3" else "WAVE"
        append("TITLE \"${quoted(title)}\"\n")
        append("FILE \"${quoted(fileName)}\" $type\n")
        tracks(markers).forEachIndexed { index, marker ->
            val frames = marker.positionMillis * 75 / 1000 // cue sheets count 75 frames per second
            append("  TRACK %02d AUDIO\n".format(index + 1))
            append("    TITLE \"${quoted(marker.label)}\"\n")
            append("    INDEX 01 %02d:%02d:%02d\n".format(frames / 4500, frames / 75 % 60, frames % 75))
        }
    }

    private fun oneLine(value: String) = value.replace(Regex("[\\r\\n\\t]+"), " ").trim()
    private fun quoted(value: String) = oneLine(value).replace('"', '\'')
}
