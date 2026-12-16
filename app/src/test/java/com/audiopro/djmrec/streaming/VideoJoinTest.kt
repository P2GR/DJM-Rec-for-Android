package com.audiopro.djmrec.streaming

import com.audiopro.djmrec.MessageTemplates
import com.audiopro.djmrec.MessageTranslator
import com.audiopro.djmrec.R
import com.audiopro.djmrec.storage.VideoOutputManager
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.w3c.dom.Element

class VideoJoinTest {
    @Test
    fun partsJoinIntoOneFileUnlessAndroid10SizeLimitApplies() {
        val tenMinutes1080p = List(12) { 900_000_000L }
        assertEquals(listOf(tenMinutes1080p), VideoRecordingPolicy.joinGroups(tenMinutes1080p, Long.MAX_VALUE) { it })

        val parts = List(5) { it to 1_500_000_000L }
        val groups = VideoRecordingPolicy.joinGroups(parts, VideoRecordingPolicy.MAX_JOINED_BYTES_ANDROID_10) { it.second }
        assertEquals(listOf(listOf(0, 1), listOf(2, 3), listOf(4)), groups.map { group -> group.map { it.first } })
        assertTrue(groups.all { group -> group.sumOf { it.second } <= VideoRecordingPolicy.MAX_JOINED_BYTES_ANDROID_10 })

        assertEquals(listOf(listOf(5_000_000_000L)), VideoRecordingPolicy.joinGroups(listOf(5_000_000_000L), 1L) { it })
        assertEquals(emptyList(), VideoRecordingPolicy.joinGroups(emptyList<Long>(), Long.MAX_VALUE) { it })
    }

    @Test
    fun joinNeedsRoomForTheCopyPlusTheAudioReserve() {
        val bytes = 4_000_000_000L
        assertTrue(VideoRecordingPolicy.canJoin(bytes + VideoRecordingPolicy.MIN_FREE_BYTES, bytes))
        assertFalse(VideoRecordingPolicy.canJoin(bytes + VideoRecordingPolicy.MIN_FREE_BYTES - 1, bytes))
        assertTrue(VideoRecordingPolicy.canJoin(Long.MAX_VALUE, bytes), "unknown free space must not block the join")
    }

    @Test
    fun partsContinueOnTheRecordingClockWithAudioInSync() {
        // Part 1 starts at its keyframe K1; its audio starts 20 ms later. Part 2 starts at the keyframe 10 min on.
        val k1 = 1_000_000L
        val k2 = k1 + VideoRecordingPolicy.SEGMENT_DURATION_US
        fun time(sampleUs: Long, firstUs: Long, trackStartUs: Long) = VideoRecordingPolicy.joinedTimeUs(sampleUs, firstUs, trackStartUs, k1)

        assertEquals(0, time(0, 0, k1))
        // Android 11+ reports the audio start delay from the edit list, Android 10 ignores it: same result.
        assertEquals(20_000, time(20_000, 20_000, k1 + 20_000))
        assertEquals(20_000, time(0, 0, k1 + 20_000))
        assertEquals(41_333, time(21_333, 0, k1 + 20_000))

        val lastVideoOfPart1 = time(VideoRecordingPolicy.SEGMENT_DURATION_US - 33_333, 0, k1)
        val firstVideoOfPart2 = time(0, 0, k2)
        assertEquals(VideoRecordingPolicy.SEGMENT_DURATION_US, firstVideoOfPart2)
        assertEquals(33_333, firstVideoOfPart2 - lastVideoOfPart1, "one frame between the parts")

        // Audio encoded just after K2 went to part 1 (it arrived before the keyframe); part 2's audio follows it.
        val lastAudioOfPart1 = time(VideoRecordingPolicy.SEGMENT_DURATION_US + 10_000 - 20_000, 0, k1 + 20_000)
        val firstAudioOfPart2 = time(0, 0, k2 + 31_333)
        assertEquals(21_333, firstAudioOfPart2 - lastAudioOfPart1, "one AAC frame between the parts")
    }

    @Test
    fun joinedFileKeepsTheSessionNameWithoutPartSuffix() {
        assertEquals("video_20261210_210000.mp4", VideoOutputManager.joinedName("20261210_210000", 1, 1))
        assertEquals("video_20261210_210000_2.mp4", VideoOutputManager.joinedName("20261210_210000", 2, 3))
        assertTrue(VideoOutputManager.isSegment(VideoOutputManager.displayName("20261210_210000", 3)))
        assertFalse(VideoOutputManager.isSegment(VideoOutputManager.joinedName("20261210_210000", 1, 1)))
    }

    @Test
    fun joinMessagesTranslate() {
        val res = listOf("src/main/res", "app/src/main/res").map(::File).first { it.isDirectory }
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(res, "values/strings.xml")).getElementsByTagName("string")
        val english = List(nodes.length) { nodes.item(it) as Element }.associate { it.getAttribute("name") to it.textContent }
        val names = R.string::class.java.fields.associate { it.getInt(null) to it.name }
        val templates = MessageTemplates(MessageTranslator.ids.map { english.getValue(names.getValue(it)).replace("\\'", "'") })
        listOf(VideoPartJoiner.progress(42), VideoPartJoiner.JOINED, VideoPartJoiner.joinedFiles(3),
            VideoPartJoiner.NO_STORAGE, VideoPartJoiner.FAILED).forEach { message ->
            var matched = false
            templates.translate(message) { _, _ -> matched = true; "" }
            assertTrue(matched, "no template in MessageTranslator.ids for: $message")
        }
    }
}
