package com.audiopro.djmrec.editor

import com.audiopro.djmrec.storage.MicSection
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** At 1000 Hz a millisecond is a frame, and windows of 200 frames start every 100. */
class CleanMicTest {
    private val hop = 100
    private val made = Collections.synchronizedList(mutableListOf<Long>())

    /** A mic that holds 10,000 everywhere, in windows that fade as the real ones do. */
    private fun window(k: Long): ShortArray {
        made += k
        return ShortArray(2 * hop) { (10_000 * sin(PI * (it + 0.5) / (2 * hop)).pow(2)).roundToInt().toShort() }
    }

    private fun mic(keep: Int = 100, workers: Int = 2, make: (Long) -> ShortArray = ::window) = CleanMic(1_000, hop, keep, workers, make)

    private fun PcmDecoder.levels(frames: Int): List<Int> {
        val block = DoubleArray(32)
        val levels = mutableListOf<Int>()
        while (levels.size < frames) repeat(read(block, minOf(32, frames - levels.size))) { levels += (block[it] * 32_767).roundToInt() }
        return levels
    }

    private fun CleanMic.awaitDone() {
        val end = System.nanoTime() + 5_000_000_000L
        while (progress.value < 1f) if (System.nanoTime() > end) error("not done: ${progress.value}") else Thread.sleep(5)
    }

    @Test
    fun `windows add up to the whole mic where it is heard, and only those are made`() {
        val mic = mic()
        // Heard 30 frames later in the file: 380-630, so hops 3 to 6.
        mic.hear(listOf(MicSection(350, 600)), offsetFrames = 30)
        val levels = mic.open(0) { true }.levels(1_000)
        assertTrue(levels.subList(380, 630).all { it in 9_998..10_002 }, "${levels.subList(380, 630)}")
        assertTrue((levels.take(200) + levels.drop(800)).all { it == 0 })
        assertEquals(listOf<Long>(3, 4, 5, 6, 7), made.sorted())
    }

    @Test
    fun `the player hears silence until a window is made, which then fades in`() {
        val gate = CountDownLatch(1)
        val mic = mic(make = { gate.await(5, TimeUnit.SECONDS); window(it) })
        mic.hear(listOf(MicSection(0, 1_000)))
        val reader = mic.open(250) { false }
        assertTrue(reader.levels(32).all { it == 0 })
        gate.countDown()
        mic.open(200) { true }.levels(200)
        val levels = reader.levels(96)
        assertEquals(0, levels.first())
        assertTrue(levels.zipWithNext().all { (a, b) -> b - a in -2..600 }, "$levels")
        assertTrue(levels.last() in 9_998..10_002)
    }

    @Test
    fun `what plays is made first, and a long section slides along`() {
        val mic = mic(keep = 4, workers = 1)
        mic.hear(listOf(MicSection(0, 2_000)), fromMillis = 1_000)
        mic.awaitDone()
        mic.open(1_000) { true }.levels(600)
        val order = made.toList()
        assertEquals((10L..16L).toList(), order.take(7))
        assertTrue(order.all { it in 10..18 }, "$order")
    }

    @Test
    fun `an export misses nothing when the player asks for another place meanwhile`() {
        val mic = mic(keep = 4, workers = 1) { Thread.sleep(5); window(it) }
        val whole = listOf(MicSection(0, 2_000))
        mic.hear(whole)
        val player = thread { repeat(30) { mic.hear(whole, fromMillis = 1_500); Thread.sleep(3) } }
        val levels = mic.open(100) { true }.levels(1_000)
        player.join()
        assertTrue(levels.all { it in 9_998..10_002 }, "$levels")
    }

    @Test
    fun `without sections the work stops`() {
        val mic = mic()
        mic.hear(listOf(MicSection(0, 500)))
        assertTrue(mic.open(0) { true }.levels(600).any { it > 0 })
        mic.hear(emptyList())
        made.clear()
        assertTrue(mic.open(0) { true }.levels(500).all { it == 0 })
        assertEquals(emptyList(), made)
    }
}
