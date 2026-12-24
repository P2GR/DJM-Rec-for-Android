package com.audiopro.djmrec.usb

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PioneerTrackRoutingTest {
    /**
     * Per-output capture options from the Linux kernel's sound/usb/mixer_quirks.c
     * (`snd_djm_opts_<model>_capN`, low byte of each wValue). The app's catalogs must only
     * offer sources the mixer firmware actually accepts on that output.
     */
    private val kernelA9 = listOf(
        listOf(0x07, 0x08, 0x09, 0x0a, 0x0e, 0x11, 0x12, 0x13, 0x14, 0x31, 0x32, 0x33, 0x34),
        listOf(0x01, 0x02, 0x03, 0x05, 0x06, 0x07, 0x08, 0x09, 0x0a, 0x0e),
        listOf(0x01, 0x02, 0x03, 0x05, 0x06, 0x07, 0x08, 0x09, 0x0a, 0x0e),
        listOf(0x01, 0x02, 0x03, 0x05, 0x06, 0x07, 0x08, 0x09, 0x0a, 0x0e),
        listOf(0x01, 0x02, 0x03, 0x05, 0x06, 0x07, 0x08, 0x09, 0x0a, 0x0e)
    )
    private val kernel750Mk2 = List(4) { listOf(0x00, 0x02, 0x03, 0x06, 0x07, 0x08, 0x09, 0x0a) } +
        listOf(listOf(0x07, 0x08, 0x09, 0x0a, 0x11, 0x12, 0x13, 0x14))
    private val kernel450 = List(2) { listOf(0x03, 0x00, 0x06, 0x07, 0x08, 0x09, 0x0d, 0x0a) } +
        listOf(listOf(0x0a, 0x11, 0x12, 0x07, 0x08, 0x09, 0x0d))
    private val v10All = listOf(0x03, 0x00, 0x02, 0x06, 0x10, 0x07, 0x08, 0x09, 0x0a, 0x21, 0x22)
    private val kernelV10 = List(6) { if (it == 1 || it == 4) v10All - 0x03 else v10All }
    private val kernel850 = listOf(
        listOf(0x00, 0x03, 0x06, 0x07, 0x08, 0x09, 0x0a, 0x0f),
        listOf(0x00, 0x01, 0x06, 0x07, 0x08, 0x09, 0x0a, 0x0f),
        listOf(0x00, 0x01, 0x06, 0x07, 0x08, 0x09, 0x0a, 0x0f),
        listOf(0x00, 0x03, 0x06, 0x07, 0x08, 0x09, 0x0a, 0x0f)
    )
    /** No kernel table: the route table in the official Windows driver DJM-900nexusaudio64.sys 1.810. */
    private val driver900Nxs = listOf(
        listOf(0x03, 0x00, 0x02, 0x06, 0x07, 0x08, 0x09, 0x0a),
        listOf(0x00, 0x01, 0x02, 0x06, 0x07, 0x08, 0x09, 0x0a),
        listOf(0x00, 0x01, 0x02, 0x06, 0x07, 0x08, 0x09, 0x0a),
        listOf(0x03, 0x00, 0x02, 0x06, 0x07, 0x08, 0x09, 0x0a)
    )
    /** The route table in the official Windows driver DJM-900SRTAudio64.sys 1.310. */
    private val driver900Srt = List(4) { listOf(0x03, 0x00, 0x02, 0x06, 0x07, 0x08, 0x09, 0x0a) }
    private val kernelTables = mapOf(
        PioneerMixerProfile.DJM_900NXS to driver900Nxs,
        PioneerMixerProfile.DJM_900SRT to driver900Srt,
        PioneerMixerProfile.DJM_A9 to kernelA9,
        PioneerMixerProfile.DJM_750MK2 to kernel750Mk2,
        PioneerMixerProfile.DJM_900NXS2 to kernel750Mk2,
        PioneerMixerProfile.DJM_450 to kernel450,
        PioneerMixerProfile.DJM_250MK2 to kernel450,
        PioneerMixerProfile.DJM_V10 to kernelV10,
        PioneerMixerProfile.DJM_750 to kernel850, // Pioneer's DJM-750 driver holds the DJM-850's table
        PioneerMixerProfile.DJM_850 to kernel850
    )
    /** Each write-only model's `snd_djm_ctls_*` default, which the app restores on stop. */
    private val kernelDefaults = mapOf(
        PioneerMixerProfile.DJM_900NXS2 to listOf(0x03, 0x03, 0x03, 0x03, 0x0a),
        PioneerMixerProfile.DJM_450 to listOf(0x06, 0x06, 0x0a),
        PioneerMixerProfile.DJM_250MK2 to listOf(0x06, 0x06, 0x0a),
        PioneerMixerProfile.DJM_V10 to listOf(0x02, 0x06, 0x03, 0x03, 0x00, 0x03),
        PioneerMixerProfile.DJM_750 to listOf(0x03, 0x00, 0x00, 0x03),
        PioneerMixerProfile.DJM_850 to listOf(0x03, 0x00, 0x00, 0x03)
    )

    @Test
    fun `catalogs only offer sources the kernel lists for each output`() {
        kernelTables.forEach { (profile, kernel) ->
            val catalog = PioneerTrackRouting.catalogFor(profile)!!
            assertEquals(profile.outputCount, catalog.outputs.size, profile.displayName)
            catalog.outputs.forEachIndexed { output, codes ->
                assertTrue(kernel[output].containsAll(codes), "${profile.displayName} output ${output + 1}: $codes")
            }
        }
    }

    @Test
    fun `presets put the mix on the master slot and every channel post-fader`() {
        kernelTables.keys.forEach { profile ->
            val catalog = PioneerTrackRouting.catalogFor(profile)!!
            assertEquals(PioneerTrackRouting.REC_OUT, catalog.preset[catalog.masterOutput])
            catalog.preset.forEachIndexed { output, code ->
                assertTrue(code in catalog.outputs[output], "${profile.displayName} preset for output ${output + 1}")
                if (output != catalog.masterOutput) assertEquals(PioneerTrackRouting.POST_FADER, code)
            }
        }
        assertEquals(0, PioneerTrackRouting.catalogFor(PioneerMixerProfile.DJM_A9)!!.masterOffset)
        assertEquals(8, PioneerTrackRouting.catalogFor(PioneerMixerProfile.DJM_750MK2)!!.masterOffset)
    }

    @Test
    fun `mixers that cannot report routes restore the kernel defaults`() {
        kernelDefaults.forEach { (profile, defaults) ->
            val catalog = PioneerTrackRouting.catalogFor(profile)!!
            assertTrue(catalog.writeOnly, profile.displayName)
            assertEquals(defaults, catalog.restoreDefaults, profile.displayName)
            defaults.forEachIndexed { output, code -> assertTrue(code in kernelTables[profile]!![output]) }
        }
        assertEquals(false, PioneerTrackRouting.catalogFor(PioneerMixerProfile.DJM_A9)!!.writeOnly)
        assertEquals(false, PioneerTrackRouting.catalogFor(PioneerMixerProfile.DJM_750MK2)!!.writeOnly)
        assertNull(PioneerTrackRouting.catalogFor(PioneerMixerProfile.DJM_S11)) // no kernel table
        assertNull(PioneerTrackRouting.catalogFor(PioneerMixerProfile.DJM_V5)) // no kernel table
        assertNull(PioneerTrackRouting.catalogFor(null))
    }

    @Test
    fun `the DJM-900NXS offers its manual's Mixer Audio Output table`() {
        val catalog = PioneerTrackRouting.catalogFor(PioneerMixerProfile.DJM_900NXS)!!
        // Operating instructions, "Setting the audio data output from this unit to the computer".
        val manual = listOf(
            listOf("CH1 Post-fader", "CH1 Phono", "CH1 CD/Line", "CH1 Digital"),
            listOf("CH2 Post-fader", "CH2 CD/Line", "CH2 Line", "CH2 Digital"),
            listOf("CH3 Post-fader", "CH3 CD/Line", "CH3 Line", "CH3 Digital"),
            listOf("CH4 Post-fader", "CH4 Phono", "CH4 CD/Line", "CH4 Digital")
        )
        manual.forEachIndexed { output, inputs ->
            val labels = PioneerTrackRouting.options(catalog, output).map { it.label }
            assertEquals(inputs.toSet(), labels.take(4).toSet())
            assertEquals(listOf(PioneerTrackRouting.CROSSFADER_A, PioneerTrackRouting.CROSSFADER_B,
                PioneerTrackRouting.MIC, PioneerTrackRouting.REC_OUT), catalog.outputs[output].drop(4))
        }
        // The manual and the driver list CD/Line before Line, so 0x00 is CD/Line, as on the DJM-850.
        val ch2 = PioneerTrackRouting.options(catalog, 1).associate { it.code to it.label }
        assertEquals("CH2 CD/Line", ch2[0x00])
        assertEquals("CH2 Line", ch2[0x01])
        assertEquals(List(4) { PioneerTrackRouting.POST_FADER }, catalog.restoreDefaults)
        assertEquals(0, catalog.masterOffset)
    }

    @Test
    fun `the DJM-750, DJM-850 and DJM-900SRT name 0x00 CD-Line, as their manuals and drivers do`() {
        listOf(PioneerMixerProfile.DJM_750, PioneerMixerProfile.DJM_850).forEach { profile ->
            val labels = PioneerTrackRouting.options(PioneerTrackRouting.catalogFor(profile)!!, 1).associate { it.code to it.label }
            assertEquals("CH2 CD/Line", labels[PioneerTrackRouting.LINE], profile.displayName)
            assertEquals("CH2 Line", labels[PioneerTrackRouting.CD_LINE], profile.displayName)
        }
        val srt = PioneerTrackRouting.catalogFor(PioneerMixerProfile.DJM_900SRT)!!
        // Manual: Control Tone PHONO, CD/LINE and DIGITAL on every channel.
        (0 until 4).forEach { output ->
            assertEquals(listOf("CH${output + 1} Post-fader", "CH${output + 1} Phono", "CH${output + 1} CD/Line", "CH${output + 1} Digital"),
                PioneerTrackRouting.options(srt, output).take(4).map { it.label })
        }
        assertEquals(List(4) { PioneerTrackRouting.PHONO }, srt.restoreDefaults)
    }

    @Test
    fun `per-channel sources are named after the channel of their output`() {
        val a9 = PioneerTrackRouting.catalogFor(PioneerMixerProfile.DJM_A9)!!
        assertEquals("CH1 Post-fader", PioneerTrackRouting.options(a9, 1).first().label)
        assertEquals("CH4 Phono", PioneerTrackRouting.source(PioneerTrackRouting.PHONO, 4).label)
        val mk2 = PioneerTrackRouting.catalogFor(PioneerMixerProfile.DJM_750MK2)!!
        assertEquals("CH1 Post-fader", PioneerTrackRouting.options(mk2, 0).first().label)
        assertEquals("Rec Out", PioneerTrackRouting.options(mk2, 4).first().label)
        assertEquals("CH3 Post-fader", PioneerTrackRouting.source(0x13, null).label)
        assertEquals("CH2 Pre-fader", PioneerTrackRouting.source(0x32, null).label)
        assertEquals("Source 0x42", PioneerTrackRouting.source(0x42, null).label)
        assertTrue(PioneerTrackRouting.options(a9, 9).isEmpty())
    }

    @Test
    fun `a remix starts with what makes up the mix and nothing twice`() {
        val labels = (0..0x34).flatMap { code -> listOf(null, 1).map { PioneerTrackRouting.source(code, it).label } } +
            listOf("USB 3-4", "USB 5", "Master (raw)")
        assertEquals(setOf("Post-fader", "CH1 Post-fader", "CH2 Post-fader", "CH3 Post-fader", "CH4 Post-fader", "Mic", "Aux", "USB 3-4", "USB 5"),
            labels.filter(PioneerTrackRouting::startsInRemix).toSet())
    }
}
