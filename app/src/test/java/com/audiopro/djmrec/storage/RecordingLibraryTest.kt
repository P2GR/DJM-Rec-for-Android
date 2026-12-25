package com.audiopro.djmrec.storage

import com.audiopro.djmrec.audio.RecordingFormat
import com.audiopro.djmrec.editor.SetEditor
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RecordingLibraryTest {
    @Test
    fun `a name the app made tells when the set started, a name of the user does not`() {
        val start = LocalDateTime.of(2026, 12, 19, 1, 5, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(start to "", RecordingLibrary.autoName("mix_20261219_010500_123"))
        assertEquals(start to "_part02 (edit)", RecordingLibrary.autoName("mix_20261219_010500_123_part02 (edit)"))
        assertEquals(start to "_recovered", RecordingLibrary.autoName("mix_20261219_010500_123_recovered"))
        assertEquals(start to "_part01", RecordingLibrary.autoName("video_20261219_010500_part01"))
        assertNull(RecordingLibrary.autoName("Friday mix_20261219_010500_123"))
        assertNull(RecordingLibrary.autoName("mix_20269919_010500_123"))
    }

    @Test
    fun `wav parts and their tracks share one tracks folder`() {
        assertEquals("mix_20261210-2100", RecordingLibrary.setNameOf("mix_20261210-2100_part02"))
        assertEquals("mix_20261210-2100", RecordingLibrary.setNameOf("mix_20261210-2100"))
        assertEquals("_part02", RecordingLibrary.partSuffixOf("03 CH2_part02"))
        assertEquals("", RecordingLibrary.partSuffixOf("03 CH2"))
        // A set recovered after a crash still finds its tracks folder and its part's tracks.
        assertEquals("mix_20261210-2100", RecordingLibrary.setNameOf("mix_20261210-2100_recovered"))
        assertEquals("mix_20261210-2100", RecordingLibrary.setNameOf("mix_20261210-2100_part02_recovered"))
        assertEquals("_part02", RecordingLibrary.partSuffixOf("99 Phone mic_part02_recovered"))
        assertEquals("Music/DJMRec/My set tracks/", RecordingLibrary.tracksPath("My set"))
    }

    @Test
    fun `a renamed set keeps its files and its parts together`() {
        assertEquals("Friday", RecordingLibrary.renamed("mix_20261210-2100", "Friday"))
        assertEquals("Friday_part02", RecordingLibrary.renamed("mix_20261210-2100_part02", "Friday"))
        // The name field starts with the part's own name when the user named the set before.
        assertEquals("Saturday_part02", RecordingLibrary.renamed("Friday_part02", "Saturday_part02"))
        assertEquals("Saturday", RecordingLibrary.renamed("Friday", "Saturday_part02"))
        assertEquals("Friday", RecordingLibrary.renamed("mix_20261210-2100_recovered", "Friday"))
    }

    @Test
    fun `recovery tells an unfinished export from an interrupted recording`() {
        val copy = SetEditor.editedName("mix_20261210-2100", RecordingFormat.FLAC)
        assertEquals(true, RecordingOutputManager.isEditedCopy("Music/DJMRec/$copy"))
        assertEquals(true, RecordingOutputManager.isEditedCopy(
            RecordingLibrary.tracksPath(RecordingLibrary.setNameOf(copy.substringBeforeLast('.'))) + "99 Phone mic.wav"))
        // Android numbers a second edit of the same set; editing that one starts from the set's own name again.
        assertEquals(true, RecordingOutputManager.isEditedCopy("Music/DJMRec/mix_20261210-2100 (edit) (1).flac"))
        assertEquals(true, RecordingOutputManager.isEditedCopy("Music/DJMRec/mix_20261210-2100 (edit) (1) tracks/01 CH1.wav"))
        assertEquals(copy, SetEditor.editedName("mix_20261210-2100 (edit) (1)", RecordingFormat.FLAC))
        assertEquals(false, RecordingOutputManager.isEditedCopy("Music/DJMRec/mix_20261210-2100_part02.wav"))
        assertEquals(false, RecordingOutputManager.isEditedCopy("Music/DJMRec/mix_20261210-2100 tracks/99 Phone mic.wav"))
    }
}
