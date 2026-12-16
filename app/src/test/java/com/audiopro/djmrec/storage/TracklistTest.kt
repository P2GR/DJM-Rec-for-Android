package com.audiopro.djmrec.storage

import com.audiopro.djmrec.prolink.TrackMetadata
import kotlin.test.Test
import kotlin.test.assertEquals

class TracklistTest {
    @Test
    fun `chapters start at zero and drop marks closer than ten seconds`() {
        val markers = listOf(TrackMarker(95_000, "Track 1"), TrackMarker(99_000, "Track 2"), TrackMarker(400_000, "Track 3"))
        assertEquals("0:00 Intro\n1:35 Track 1\n6:40 Track 3", Tracklist.youtubeChapters(markers))
    }

    @Test
    fun `an early first mark becomes the opening chapter and long sets show hours`() {
        val markers = listOf(TrackMarker(4_000, "Opener"), TrackMarker(3_725_000, "Peak\ntime"))
        assertEquals("0:00:00 Opener\n1:02:05 Peak time", Tracklist.youtubeChapters(markers))
    }

    @Test
    fun `cue sheet counts 75 frames a second and splits artist from title`() {
        val markers = listOf(
            TrackMarker(0, "Track 1"),
            TrackMarker(6_001_000, "Björk — Joga", metadata = TrackMetadata("Joga \"live\"", "Björk"))
        )
        assertEquals(
            """
            TITLE "My set"
            FILE "My set.flac" WAVE
              TRACK 01 AUDIO
                TITLE "Track 1"
                INDEX 01 00:00:00
              TRACK 02 AUDIO
                TITLE "Joga 'live'"
                PERFORMER "Björk"
                INDEX 01 100:01:00

            """.trimIndent(),
            Tracklist.cueSheet("My set", "My set.flac", markers)
        )
        assertEquals("FILE \"a.mp3\" MP3", Tracklist.cueSheet("a", "a.mp3", markers).lines()[1])
    }

    @Test
    fun `no markers make no tracks`() {
        assertEquals("", Tracklist.youtubeChapters(emptyList()))
    }
}
