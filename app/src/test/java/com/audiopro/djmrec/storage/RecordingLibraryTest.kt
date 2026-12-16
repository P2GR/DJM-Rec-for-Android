package com.audiopro.djmrec.storage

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
}
