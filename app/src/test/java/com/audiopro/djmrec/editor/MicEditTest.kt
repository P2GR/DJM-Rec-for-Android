package com.audiopro.djmrec.editor

import com.audiopro.djmrec.storage.MicMix
import com.audiopro.djmrec.storage.MicSection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MicEditTest {
    private val duration = 600_000L
    private fun edit(vararg sections: MicSection, selected: Int? = null) =
        MicEdit(MicMix(sections.toList(), offsetMicros = 38_000), selected)

    @Test
    fun `a new section runs twenty seconds from the playhead and is selected`() {
        val next = edit(MicSection(10_000, 20_000)).add(40_000, duration, 9f)!!
        assertEquals(MicSection(40_000, 60_000, 9f, 500), next.current)
        assertEquals(1, next.selected)
        assertNull(next.undo)
    }

    @Test
    fun `a new section stops at the next one and the end of the set, and needs a free second`() {
        val sections = edit(MicSection(10_000, 20_000), MicSection(30_000, 40_000), MicSection(40_900, 50_000))
        assertEquals(MicSection(25_000, 30_000), sections.add(25_000, duration, -6f)!!.current)
        assertEquals(MicSection(20_000, 30_000), sections.add(20_000, duration, -6f)!!.current)
        assertEquals(MicSection(29_000, 30_000), sections.add(29_800, duration, -6f)!!.current)
        assertNull(sections.add(15_000, duration, -6f))
        assertNull(sections.add(40_500, duration, -6f))
        assertEquals(MicSection(duration - 1_000, duration), sections.add(duration, duration, -6f)!!.current)
    }

    @Test
    fun `the whole set can only be added without sections`() {
        assertEquals(MicSection(0, duration, 3f), edit().addWhole(duration, 3f)!!.current)
        assertNull(edit(MicSection(10_000, 20_000)).addWhole(duration, 3f))
    }

    @Test
    fun `split cuts at the playhead only half a second inside`() {
        val section = MicSection(10_000, 20_000, gainDb = -9f, fadeMillis = 200)
        val selected = edit(section, selected = 0)
        assertFalse(selected.canSplit(10_400))
        assertFalse(selected.canSplit(19_600))
        assertNull(selected.split(10_400))
        val split = selected.split(12_000)!!
        assertEquals(listOf(section.copy(endMillis = 12_000), section.copy(startMillis = 12_000)), split.sections)
        assertEquals(1, split.selected)
        assertEquals(listOf(section), split.undone().sections)
    }

    @Test
    fun `delete selects the next section and undo brings it back`() {
        val sections = arrayOf(MicSection(1_000, 5_000), MicSection(10_000, 15_000), MicSection(20_000, 25_000))
        val deleted = edit(*sections, selected = 1).delete()!!
        assertEquals(listOf(sections[0], sections[2]), deleted.sections)
        assertEquals(1, deleted.selected)
        val undone = deleted.undone()
        assertEquals(sections.toList(), undone.sections)
        assertEquals(1, undone.selected)
        assertNull(edit(*sections, selected = 2).delete()!!.selected)
    }

    @Test
    fun `edges stop at the neighbours, the set and one second of length`() {
        val selected = edit(MicSection(10_000, 20_000), MicSection(30_000, 40_000), MicSection(50_000, 60_000), selected = 1)
        assertEquals(20_000L, selected.moveEdge(true, 5_000, duration).current!!.startMillis)
        assertEquals(39_000L, selected.moveEdge(true, 45_000, duration).current!!.startMillis)
        assertEquals(50_000L, selected.moveEdge(false, 70_000, duration).current!!.endMillis)
        assertEquals(31_000L, selected.moveEdge(false, 0, duration).current!!.endMillis)
        val last = edit(MicSection(50_000, 60_000), selected = 0)
        assertEquals(duration, last.moveEdge(false, duration + 1, duration).current!!.endMillis)
        assertEquals(0L, last.moveEdge(true, -1, duration).current!!.startMillis)
    }

    @Test
    fun `other edits drop the undo step, and undo keeps the current offset and music removal`() {
        val deleted = edit(MicSection(1_000, 5_000), MicSection(10_000, 15_000), selected = 0).delete()!!
        assertNull(deleted.withGain(-3f).undo)
        val undone = deleted.withOffset(39_000).withoutMusic(true).undone()
        assertEquals(39_000L, undone.mix.offsetMicros)
        assertTrue(undone.mix.withoutMusic)
        assertEquals(2, undone.sections.size)
    }

    @Test
    fun `gain is held to -24 to +24 dB`() {
        val selected = edit(MicSection(1_000, 5_000), selected = 0)
        assertEquals(24f, selected.withGain(30f).current!!.gainDb)
        assertEquals(-24f, selected.withGain(-40f).current!!.gainDb)
    }

    @Test
    fun `new sections start where the mic's loud moments peak at -6 dBFS`() {
        fun peaks(room: Float, crowd: Float) = FloatArray(10_000) { if (it in 500..700) crowd else room }
        assertEquals(12f, sectionGainDb(peaks(0.01f, 0.125f)))
        assertEquals(-6f, sectionGainDb(peaks(0.5f, 1f)))
        assertEquals(18f, sectionGainDb(peaks(0.001f, 0.002f)))
        // One knock on the phone does not turn the crowd down.
        assertEquals(12f, sectionGainDb(peaks(0.01f, 0.125f).also { it[42] = 1f }))
        assertEquals(-6f, sectionGainDb(FloatArray(0)))
    }

    @Test
    fun `previous and next skip the section the playhead is in`() {
        val e = edit(MicSection(10_000, 20_000), MicSection(30_000, 40_000))
        assertEquals(0, e.previousIndex(30_200))
        assertEquals(1, e.previousIndex(35_000))
        assertNull(e.nextIndex(30_000))
        assertEquals(1, e.nextIndex(15_000))
        assertEquals(1, e.indexAt(30_000))
        assertNull(e.indexAt(40_000))
    }
}
