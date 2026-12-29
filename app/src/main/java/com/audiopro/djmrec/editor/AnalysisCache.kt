package com.audiopro.djmrec.editor

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.audiopro.djmrec.storage.LibraryRecording
import com.audiopro.djmrec.storage.PhoneMicTrack
import java.io.DataInput
import java.io.DataInputStream
import java.io.DataOutput
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest

/**
 * The editor's analysis of the last sets opened, kept in the app's cache folder so a set opens at
 * once the second time. A replaced set or track file misses and is read again; Android may clear
 * the folder when space runs low, which only costs a read.
 */
internal object AnalysisCache {
    private const val TAG = "AnalysisCache"
    /** Bump when what an analysis holds changes, such as [HopBands.HOP_MILLIS] or how the mic is lined up. */
    private const val VERSION = 2
    /** Sets kept, least recently opened dropped first; a 2-hour set with three tracks and a mic takes about 4 MB. */
    private const val KEEP = 10

    fun read(context: Context, recording: LibraryRecording): EditorAnalysis? {
        val file = file(context, recording)
        if (!file.baseFile.exists()) return null
        return runCatching { DataInputStream(file.openRead().buffered()).use { decode(it, recording) } }
            .onFailure { Log.w(TAG, "Unreadable analysis cache; reading the set again", it) }
            .getOrNull()
            ?.also { file.baseFile.setLastModified(System.currentTimeMillis()) }
    }

    /** Keeps [analysis] unless part of the set could not be read: that may be passing, such as a missing permission. */
    fun write(context: Context, recording: LibraryRecording, analysis: EditorAnalysis) {
        if (analysis.micUnreadable || analysis.tracks.any { it.hopBands == null }) return
        runCatching {
            val file = file(context, recording)
            val output = file.startWrite()
            try {
                DataOutputStream(output.buffered()).apply { encode(this, recording, analysis) }.flush()
                file.finishWrite(output)
            } catch (error: Exception) {
                file.failWrite(output)
                throw error
            }
            file.baseFile.parentFile?.listFiles { cached -> cached.name.endsWith(".bin") }
                ?.sortedByDescending { it.lastModified() }?.drop(KEEP)?.forEach { it.delete() }
        }.onFailure { Log.w(TAG, "Could not cache the analysis", it) }
    }

    private fun file(context: Context, recording: LibraryRecording): AtomicFile {
        val name = MessageDigest.getInstance("SHA-256").digest(recording.uri.toString().toByteArray())
            .joinToString("") { "%02x".format(it) }
        return AtomicFile(File(File(context.cacheDir, "editor").apply { mkdirs() }, "$name.bin"))
    }

    /** Changes when the set or any of its tracks is replaced, so a stale analysis is never shown. */
    private fun key(recording: LibraryRecording): String =
        (listOf("${recording.uri} ${recording.size} ${recording.modified}") +
            recording.partTracks.map { "${it.uri} ${it.size}" }).joinToString("\n")

    private fun encode(out: DataOutput, recording: LibraryRecording, analysis: EditorAnalysis) = with(out) {
        writeInt(VERSION)
        writeUTF(key(recording))
        writeInt(analysis.sampleRate)
        writeInt(analysis.sourceChannels)
        writeInt(analysis.bitsPerSample)
        writeLong(analysis.totalFrames)
        writeArray(analysis.hopBands)
        writeInt(analysis.meter.hopCount)
        analysis.meter.hops().forEach { writeDouble(it) }
        writeDouble(analysis.samplePeak)
        writeBoolean(analysis.mic != null)
        analysis.mic?.let { mic ->
            writeInt(mic.hopPeaks.size)
            mic.hopPeaks.forEach { writeFloat(it) }
            writeBoolean(mic.autoOffsetMicros != null)
            writeLong(mic.autoOffsetMicros ?: 0L)
        }
        writeInt(analysis.tracks.size)
        analysis.tracks.forEach { writeArray(it.hopBands!!) }
    }

    /** The cached analysis, or null when it was made of other files or by another version of the app. */
    private fun decode(input: DataInput, recording: LibraryRecording): EditorAnalysis? = with(input) {
        if (readInt() != VERSION || readUTF() != key(recording)) return null
        val rate = readInt()
        val channels = readInt()
        val bits = readInt()
        val frames = readLong()
        val bands = readArray()
        val meter = LoudnessMeter.restored(rate, DoubleArray(readInt()) { readDouble() }, readDouble())
        val micTrack = PhoneMicTrack.find(recording)
        val mic = if (!readBoolean()) null else {
            val peaks = FloatArray(readInt()) { readFloat() }
            val lined = readBoolean()
            val offset = readLong()
            MicAnalysis(micTrack ?: return null, peaks, offset.takeIf { lined })
        }
        val others = recording.partTracks.filter { it != micTrack }
        if (readInt() != others.size) return null
        EditorAnalysis(recording, rate, channels, bits, frames, bands, meter, mic, tracks = others.map { TrackAnalysis(it, readArray()) })
    }

    private fun DataOutput.writeArray(values: ByteArray) {
        writeInt(values.size)
        write(values)
    }

    private fun DataInput.readArray(): ByteArray = ByteArray(readInt()).also { readFully(it) }
}
