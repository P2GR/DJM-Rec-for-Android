package com.audiopro.djmrec.storage

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** A stretch of the phone-mic track that is heard in the exported set; the mic is silent elsewhere. */
data class MicSection(
    val startMillis: Long,
    val endMillis: Long,
    val gainDb: Float = MicMixStore.DEFAULT_GAIN_DB,
    val fadeMillis: Long = MicMixStore.DEFAULT_FADE_MILLIS,
    /** Made by "Mark crowd moment" while recording. */
    val markedLive: Boolean = false
)

/** The phone-mic mix of one recording file: where the mic is heard and how it lines up with the set. */
data class MicMix(
    val sections: List<MicSection> = emptyList(),
    /** How late the mic hears the set, in microseconds; null until the editor has lined it up. */
    val offsetMicros: Long? = null
)

/**
 * Non-destructive phone-mic sections per recording file, kept in app storage like
 * [TrackMarkerStore]. Positions are milliseconds in the set file, the same clock as track markers.
 */
object MicMixStore {
    const val DEFAULT_GAIN_DB = -6f
    const val DEFAULT_FADE_MILLIS = 500L
    /** A live mark covers the 10 s before the tap (the cheer started earlier) and 20 s after. */
    const val MARK_BEFORE_MILLIS = 10_000L
    const val MARK_AFTER_MILLIS = 20_000L

    private fun file(context: Context, uri: Uri): AtomicFile {
        val key = MessageDigest.getInstance("SHA-256").digest(uri.toString().toByteArray())
            .joinToString("") { "%02x".format(it) }
        return AtomicFile(File(File(context.filesDir, "mic-mix").apply { mkdirs() }, "$key.json"))
    }

    @Synchronized
    fun read(context: Context, uri: Uri): MicMix = runCatching {
        decode(JSONObject(file(context, uri).readFully().toString(Charsets.UTF_8)))
    }.getOrDefault(MicMix())

    @Synchronized
    fun write(context: Context, uri: Uri, mix: MicMix) {
        val atomic = file(context, uri)
        val output = atomic.startWrite()
        try {
            output.write(encode(mix).toString().toByteArray())
            atomic.finishWrite(output)
        } catch (error: Exception) {
            atomic.failWrite(output)
            throw error
        }
    }

    /** Adds a live mark at [positionMillis] in the set file. */
    @Synchronized
    fun addLiveMark(context: Context, uri: Uri, positionMillis: Long) {
        write(context, uri, withLiveMark(read(context, uri), positionMillis))
    }

    /** [mix] plus a live mark; a mark overlapping existing sections joins them into one. */
    internal fun withLiveMark(mix: MicMix, positionMillis: Long): MicMix {
        val start = (positionMillis - MARK_BEFORE_MILLIS).coerceAtLeast(0)
        val end = positionMillis.coerceAtLeast(0) + MARK_AFTER_MILLIS
        val (overlapping, others) = mix.sections.partition { it.startMillis < end && it.endMillis > start }
        val joined = MicSection(
            startMillis = minOf(start, overlapping.minOfOrNull { it.startMillis } ?: start),
            endMillis = maxOf(end, overlapping.maxOfOrNull { it.endMillis } ?: end),
            gainDb = overlapping.firstOrNull()?.gainDb ?: DEFAULT_GAIN_DB,
            fadeMillis = overlapping.firstOrNull()?.fadeMillis ?: DEFAULT_FADE_MILLIS,
            markedLive = true
        )
        return mix.copy(sections = (others + joined).sortedBy { it.startMillis })
    }

    internal fun encode(mix: MicMix): JSONObject = JSONObject().apply {
        mix.offsetMicros?.let { put("offsetMicros", it) }
        put("sections", JSONArray().apply {
            mix.sections.forEach { section ->
                put(JSONObject().put("startMillis", section.startMillis).put("endMillis", section.endMillis)
                    .put("gainDb", section.gainDb.toDouble()).put("fadeMillis", section.fadeMillis)
                    .put("markedLive", section.markedLive))
            }
        })
    }

    internal fun decode(json: JSONObject): MicMix {
        val array = json.optJSONArray("sections") ?: JSONArray()
        return MicMix(
            sections = List(array.length()) { index ->
                val item = array.getJSONObject(index)
                MicSection(item.getLong("startMillis"), item.getLong("endMillis"),
                    item.optDouble("gainDb", DEFAULT_GAIN_DB.toDouble()).toFloat(),
                    item.optLong("fadeMillis", DEFAULT_FADE_MILLIS), item.optBoolean("markedLive"))
            }.filter { it.endMillis > it.startMillis }.sortedBy { it.startMillis },
            offsetMicros = if (json.has("offsetMicros")) json.getLong("offsetMicros") else null
        )
    }
}

/** The phone-mic recording of a set: a mono track file named "99 Phone mic" in its tracks folder. */
object PhoneMicTrack {
    /** Track number used for the file name: sorts after every mixer track (those stop at 16). */
    const val TRACK_NUMBER = 99
    const val LABEL = "Phone mic"
    // Crash recovery renames files to "<name>_recovered".
    private val TITLE = Regex("^99 Phone mic(_part\\d{2})?(_recovered)?$")

    fun isMicTrack(title: String): Boolean = TITLE.matches(title)

    /** The mic file recorded with this set file (the same WAV part), if any. */
    fun find(recording: LibraryRecording): LibraryTrack? = recording.partTracks.firstOrNull { isMicTrack(it.title) }
}
