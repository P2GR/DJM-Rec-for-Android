package com.audiopro.djmrec.storage

import com.audiopro.djmrec.audio.RecordingFormat
import com.audiopro.djmrec.editor.SetEditor
import kotlin.test.Test
import kotlin.test.assertEquals

class RecordingLibraryTest {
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
