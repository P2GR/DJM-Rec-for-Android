package com.audiopro.djmrec.editor

import com.audiopro.djmrec.storage.MicMix
import com.audiopro.djmrec.storage.MicSection
import kotlin.math.max
import kotlin.math.min

/**
 * One state of the phone-mic editor: the mix, the selected section (index into the sorted,
 * non-overlapping sections) and one step of undo for delete and split. Every other edit
 * drops the undo step, so an undo never throws a later change away.
 */
internal data class MicEdit(
    val mix: MicMix,
    val selected: Int? = null,
    val undo: MicEdit? = null
) {
    val sections: List<MicSection> get() = mix.sections
    val current: MicSection? get() = selected?.let { sections.getOrNull(it) }

    fun select(index: Int?) = copy(selected = index?.takeIf { it in sections.indices })

    /**
     * A new section of [ADD_MILLIS] from [atMillis], cut short by the next section or the set's end.
     * Null inside a section, or where less than [MIN_LENGTH_MILLIS] is free.
     */
    fun add(atMillis: Long, durationMillis: Long, gainDb: Float): MicEdit? {
        if (indexAt(atMillis) != null) return null
        val floor = sections.lastOrNull { it.endMillis <= atMillis }?.endMillis ?: 0L
        val ceiling = sections.firstOrNull { it.startMillis > atMillis }?.startMillis ?: durationMillis
        val end = min(atMillis + ADD_MILLIS, ceiling)
        val start = min(atMillis, end - MIN_LENGTH_MILLIS)
        return if (start < floor) null else with(MicSection(start, end, gainDb))
    }

    /** The mic through the whole set, to split and delete from; only without sections. */
    fun addWhole(durationMillis: Long, gainDb: Float): MicEdit? =
        if (sections.isEmpty()) with(MicSection(0, durationMillis, gainDb)) else null

    private fun with(section: MicSection): MicEdit {
        val sorted = (sections + section).sortedBy { it.startMillis }
        return MicEdit(mix.copy(sections = sorted), sorted.indexOf(section))
    }

    /** Can the selected section be split at [atMillis]: at least [SPLIT_MARGIN_MILLIS] inside it. */
    fun canSplit(atMillis: Long): Boolean =
        current?.let { atMillis >= it.startMillis + SPLIT_MARGIN_MILLIS && atMillis <= it.endMillis - SPLIT_MARGIN_MILLIS } == true

    /** The selected section cut in two at [atMillis]; the second half is selected. */
    fun split(atMillis: Long): MicEdit? {
        val index = selected ?: return null
        if (!canSplit(atMillis)) return null
        val section = sections[index]
        val list = sections.toMutableList()
        list[index] = section.copy(endMillis = atMillis)
        list.add(index + 1, section.copy(startMillis = atMillis))
        return MicEdit(mix.copy(sections = list), index + 1, copy(undo = null))
    }

    /** Without the selected section; the one after it is selected. */
    fun delete(): MicEdit? {
        val index = selected ?: return null
        val list = sections.filterIndexed { i, _ -> i != index }
        return MicEdit(mix.copy(sections = list), index.takeIf { it < list.size }, copy(undo = null))
    }

    /**
     * Moves the selected section's start (or end) edge to [toMillis], never past its neighbour
     * or the set and never shorter than [MIN_LENGTH_MILLIS].
     */
    fun moveEdge(start: Boolean, toMillis: Long, durationMillis: Long): MicEdit {
        val index = selected ?: return this
        val section = sections[index]
        val moved = if (start) {
            val floor = sections.getOrNull(index - 1)?.endMillis ?: 0L
            section.copy(startMillis = toMillis.coerceIn(floor, max(floor, section.endMillis - MIN_LENGTH_MILLIS)))
        } else {
            val ceiling = sections.getOrNull(index + 1)?.startMillis ?: durationMillis
            section.copy(endMillis = toMillis.coerceIn(min(ceiling, section.startMillis + MIN_LENGTH_MILLIS), ceiling))
        }
        return replace(index, moved)
    }

    fun withGain(gainDb: Float): MicEdit {
        val index = selected ?: return this
        return replace(index, sections[index].copy(gainDb = gainDb.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)))
    }

    /** Only sections are part of the undo: this and [withoutMusic] stay as they are now. */
    fun withOffset(offsetMicros: Long?) = copy(mix = mix.copy(offsetMicros = offsetMicros))

    fun withoutMusic(on: Boolean) = copy(mix = mix.copy(withoutMusic = on))

    fun undone(): MicEdit = undo?.let { it.copy(mix = mix.copy(sections = it.sections)) } ?: this

    /** The last section starting at least half a second before [atMillis] (so "previous" leaves the current one). */
    fun previousIndex(atMillis: Long): Int? = sections.indexOfLast { it.startMillis < atMillis - SPLIT_MARGIN_MILLIS }.takeIf { it >= 0 }

    fun nextIndex(atMillis: Long): Int? = sections.indexOfFirst { it.startMillis > atMillis + 10 }.takeIf { it >= 0 }

    /** Index of the section under [atMillis], if any. */
    fun indexAt(atMillis: Long): Int? = sections.indexOfFirst { atMillis >= it.startMillis && atMillis < it.endMillis }.takeIf { it >= 0 }

    private fun replace(index: Int, section: MicSection): MicEdit {
        val list = sections.toMutableList()
        list[index] = section
        return copy(mix = mix.copy(sections = list), undo = null)
    }

    companion object {
        const val MIN_LENGTH_MILLIS = 1_000L
        const val SPLIT_MARGIN_MILLIS = 500L
        const val ADD_MILLIS = 20_000L
        const val MIN_GAIN_DB = -24f
        const val MAX_GAIN_DB = 24f
    }
}
