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
    fun `a new section gets the default level and fades and is selected`() {
        val (next, joined) = edit(MicSection(10_000, 20_000)).add(50_000, 40_000, duration)!!
        assertFalse(joined)
        assertEquals(MicSection(40_000, 50_000, -6f, 500), next.current)
        assertEquals(1, next.selected)
        assertNull(next.undo)
    }

    @Test
    fun `a section shorter than a second is not added`() {
        assertNull(edit().add(10_000, 10_900, duration))
    }

    @Test
    fun `a section is clamped to the set`() {
        val (next, _) = edit().add(-5_000, duration + 9_000, duration)!!
        assertEquals(MicSection(0, duration), next.current)
    }

    @Test
    fun `an overlapping section joins the ones it touches and can be undone`() {
        val before = edit(MicSection(10_000, 20_000, gainDb = -3f, markedLive = true), MicSection(30_000, 40_000), MicSection(90_000, 95_000))
        val (joined, didJoin) = before.add(15_000, 35_000, duration)!!
        assertTrue(didJoin)
        assertEquals(listOf(MicSection(10_000, 40_000, gainDb = -3f, markedLive = true), MicSection(90_000, 95_000)), joined.sections)
        assertEquals(0, joined.selected)
        assertEquals(before.sections, joined.undone().sections)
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
    fun `other edits drop the undo step, and undo keeps the current offset`() {
        val deleted = edit(MicSection(1_000, 5_000), MicSection(10_000, 15_000), selected = 0).delete()!!
        assertNull(deleted.withGain(-3f).undo)
        assertNull(deleted.cycleFade().undo)
        val nudged = deleted.withOffset(39_000)
        assertEquals(39_000L, nudged.undone().mix.offsetMicros)
        assertEquals(2, nudged.undone().sections.size)
    }

    @Test
    fun `gain is held to -24 to +6 dB and fades cycle`() {
        val selected = edit(MicSection(1_000, 5_000, fadeMillis = 500), selected = 0)
        assertEquals(6f, selected.withGain(12f).current!!.gainDb)
        assertEquals(-24f, selected.withGain(-40f).current!!.gainDb)
        val fades = generateSequence(selected) { it.cycleFade() }.drop(1).take(4).map { it.current!!.fadeMillis }.toList()
        assertEquals(listOf(1_000L, 2_000L, 200L, 500L), fades)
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
