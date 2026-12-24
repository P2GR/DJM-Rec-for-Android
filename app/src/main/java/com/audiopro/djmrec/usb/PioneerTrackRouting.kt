package com.audiopro.djmrec.usb

import androidx.compose.runtime.Immutable

/** A source a Pioneer mixer can send on one of its USB output pairs. */
@Immutable
data class MixerSendSource(val code: Int, val label: String, val detail: String)

/**
 * What each USB output pair of a Pioneer mixer can carry, for multitrack routing.
 *
 * Source codes, per-output options and defaults come from the Linux kernel's snd-usb-audio
 * Pioneer DJM quirks (sound/usb/mixer_quirks.c, `snd_djm_opts_*`), which use the same vendor
 * control as this app (wIndex 0x8002, wValue = (output + 1) << 8 | source). For the DJM-750,
 * DJM-850, DJM-900NXS and DJM-900SRT they come from Pioneer's own Windows drivers, which hold
 * the same table as 16-bit codes per USB pair (e.g. at 0x7540 in the 64-bit .sys). The A9 and
 * 750MK2 report their routes, so the app restores what was there before. The other models
 * cannot (the DJM-900NXS2's route GET always answers the same bytes), like in the kernel,
 * which only ever writes them: their catalogs carry [Catalog.restoreDefaults], the routing
 * the kernel itself sets up, which the app puts back when capture stops.
 */
object PioneerTrackRouting {
    const val LINE = 0x00
    const val CD_LINE = 0x01
    const val DIGITAL = 0x02
    const val PHONO = 0x03
    const val PRE_FADER = 0x05
    const val POST_FADER = 0x06
    const val CROSSFADER_A = 0x07
    const val CROSSFADER_B = 0x08
    const val MIC = 0x09
    const val REC_OUT = 0x0A
    const val REC_OUT_NO_MIC = 0x0E
    const val AUX = 0x0D
    const val FX_SEND = 0x10
    const val EXT1_SEND = 0x21
    const val EXT2_SEND = 0x22
    private const val CH_POST_FADER_BASE = 0x10 // 0x11..0x14 = CH1..CH4 post-fader
    private const val CH_PRE_FADER_BASE = 0x30  // 0x31..0x34 = CH1..CH4 pre-fader

    @Immutable
    data class Catalog(
        /** USB output (0-based pair) that carries the master in advanced mode. */
        val masterOutput: Int,
        /** Source codes per USB output, most useful first. */
        val outputs: List<List<Int>>,
        /** Mixer channel whose own sends an output carries (CH n), or null for a shared slot. */
        val channelOfOutput: List<Int?>,
        /** Routing applied when advanced mode starts: master, then each channel post-fader. */
        val preset: List<Int>,
        /** Null when the mixer reports its routes; else the routing put back when capture stops. */
        val restoreDefaults: List<Int>? = null,
        /** Model-specific names for source codes (the DJM-850 swaps Line and CD/Line). */
        val labels: Map<Int, String> = emptyMap()
    ) {
        val masterOffset: Int get() = masterOutput * 2
        val writeOnly: Boolean get() = restoreDefaults != null
    }

    private val channelSlot900 = listOf(
        POST_FADER, LINE, DIGITAL, PHONO, CROSSFADER_A, CROSSFADER_B, MIC, REC_OUT
    )

    /** DJM-750MK2: USB 1/2..7/8 = CH1..CH4, USB 9/10 = master slot. */
    private val fourChannelCatalog = Catalog(
        masterOutput = 4,
        outputs = List(4) { channelSlot900 } + listOf(
            listOf(REC_OUT, MIC, CROSSFADER_A, CROSSFADER_B, 0x11, 0x12, 0x13, 0x14)
        ),
        channelOfOutput = listOf(1, 2, 3, 4, null),
        preset = listOf(POST_FADER, POST_FADER, POST_FADER, POST_FADER, REC_OUT)
    )

    /** DJM-A9: USB 1/2 = master slot, USB 3/4..9/10 = CH1..CH4. */
    private val a9Catalog = Catalog(
        masterOutput = 0,
        outputs = listOf(
            listOf(REC_OUT, REC_OUT_NO_MIC, MIC, CROSSFADER_A, CROSSFADER_B,
                0x11, 0x12, 0x13, 0x14, 0x31, 0x32, 0x33, 0x34)
        ) + List(4) {
            listOf(POST_FADER, PRE_FADER, CD_LINE, DIGITAL, PHONO,
                CROSSFADER_A, CROSSFADER_B, MIC, REC_OUT, REC_OUT_NO_MIC)
        },
        channelOfOutput = listOf(null, 1, 2, 3, 4),
        preset = listOf(REC_OUT, POST_FADER, POST_FADER, POST_FADER, POST_FADER)
    )

    /** DJM-900NXS2: the DJM-750MK2's table; restores to the kernel's Phono / Rec Out defaults. */
    private val nxs2Catalog = fourChannelCatalog.copy(restoreDefaults = listOf(PHONO, PHONO, PHONO, PHONO, REC_OUT))

    /** DJM-450 and DJM-250MK2: USB 1/2 and 3/4 = CH1 and CH2, USB 5/6 = master slot. */
    private val twoChannelSlot = listOf(POST_FADER, PHONO, LINE, CROSSFADER_A, CROSSFADER_B, MIC, AUX, REC_OUT)
    private val twoChannelCatalog = Catalog(
        masterOutput = 2,
        outputs = listOf(twoChannelSlot, twoChannelSlot,
            listOf(REC_OUT, 0x11, 0x12, CROSSFADER_A, CROSSFADER_B, MIC, AUX)),
        channelOfOutput = listOf(1, 2, null),
        preset = listOf(POST_FADER, POST_FADER, REC_OUT),
        restoreDefaults = listOf(POST_FADER, POST_FADER, REC_OUT)
    )

    /** DJM-V10: USB 1/2..11/12 = CH1..CH6; the master takes CH1's pair. CH2 and CH5 have no phono. */
    private val v10Slot = listOf(POST_FADER, PHONO, LINE, DIGITAL, FX_SEND, CROSSFADER_A, CROSSFADER_B,
        MIC, REC_OUT, EXT1_SEND, EXT2_SEND)
    private val v10Catalog = Catalog(
        masterOutput = 0,
        outputs = List(6) { if (it == 1 || it == 4) v10Slot - PHONO else v10Slot },
        channelOfOutput = listOf(1, 2, 3, 4, 5, 6),
        preset = listOf(REC_OUT) + List(5) { POST_FADER },
        restoreDefaults = listOf(DIGITAL, POST_FADER, PHONO, PHONO, LINE, PHONO)
    )

    /**
     * DJM-750 (MK1) and DJM-850: USB 1/2..7/8 = CH1..CH4; the master takes CH1's pair. Their
     * Windows drivers (DJM-750 1.400, DJM-850 1.510) hold the same route table, in the order of
     * their manuals' Mixer Audio Output table: 0x00 is CD/Line and 0x01 is Line on both. The
     * kernel's DJM-750 table (0x01 on CH1/CH4, the two names swapped) contradicts Pioneer's driver.
     * The restore is each list's first entry, as the kernel uses for the DJM-850 and DJM-900NXS2.
     */
    private val djm850Catalog = Catalog(
        masterOutput = 0,
        outputs = List(4) { output ->
            val inputs = if (output == 0 || output == 3) listOf(LINE, PHONO) else listOf(LINE, CD_LINE)
            listOf(POST_FADER) + inputs + listOf(CROSSFADER_A, CROSSFADER_B, MIC, REC_OUT)
        },
        channelOfOutput = listOf(1, 2, 3, 4),
        preset = listOf(REC_OUT, POST_FADER, POST_FADER, POST_FADER),
        restoreDefaults = listOf(PHONO, LINE, LINE, PHONO),
        labels = mapOf(LINE to "CD/Line", CD_LINE to "Line")
    )

    /**
     * DJM-900NXS: no kernel table. The official Windows driver (DJM-900nexusaudio64.sys 1.810)
     * holds the route table in the manual's Mixer Audio Output order: 0x00 is CD/Line on every
     * channel and 0x01 is Line on CH2/CH3, numbered like the DJM-850. The setting utility's
     * default is post-fader on all four pairs (user report from the macOS utility, untested).
     */
    private val djm900NxsCatalog = djm850Catalog.copy(
        outputs = djm850Catalog.outputs.map { it.take(3) + DIGITAL + it.drop(3) },
        restoreDefaults = List(4) { POST_FADER }
    )

    /**
     * DJM-900SRT: Phono, CD/Line and Digital on every channel. Its Windows driver (1.310) lists
     * 03, 00, 02 per channel in its manual's order, so 0x00 is CD/Line here too.
     */
    private val djm900SrtCatalog = djm900NxsCatalog.copy(
        outputs = List(4) { listOf(POST_FADER, PHONO, LINE, DIGITAL, CROSSFADER_A, CROSSFADER_B, MIC, REC_OUT) },
        restoreDefaults = List(4) { PHONO }
    )

    fun catalogFor(profile: PioneerMixerProfile?): Catalog? = when (profile) {
        PioneerMixerProfile.DJM_A9 -> a9Catalog
        PioneerMixerProfile.DJM_750MK2 -> fourChannelCatalog
        PioneerMixerProfile.DJM_900NXS2 -> nxs2Catalog
        PioneerMixerProfile.DJM_450, PioneerMixerProfile.DJM_250MK2 -> twoChannelCatalog
        PioneerMixerProfile.DJM_V10 -> v10Catalog
        PioneerMixerProfile.DJM_750, PioneerMixerProfile.DJM_850 -> djm850Catalog
        PioneerMixerProfile.DJM_900NXS -> djm900NxsCatalog
        PioneerMixerProfile.DJM_900SRT -> djm900SrtCatalog
        else -> null
    }

    private val REMIX_START = Regex("Post-fader$|^(Mic|Aux|USB [\\d-]+)$")

    /**
     * Whether a track with this [label] is on when a remix starts. The other sources repeat those (the
     * full mix, a crossfader side, a send) or hold what was only cued (pre-fader and the inputs).
     */
    fun startsInRemix(label: String): Boolean = REMIX_START.containsMatchIn(label)

    /** Options for USB output [output], or empty when it cannot be routed. */
    fun options(catalog: Catalog, output: Int): List<MixerSendSource> =
        catalog.outputs.getOrNull(output).orEmpty().map { source(it, catalog.channelOfOutput.getOrNull(output), catalog.labels) }

    fun source(code: Int, channel: Int?, labels: Map<Int, String> = emptyMap()): MixerSendSource {
        val ch = channel?.let { "CH$it " }.orEmpty()
        labels[code]?.let { return MixerSendSource(code, "$ch$it", "Pre-fader, before the channel fader") }
        return when (code) {
            LINE -> MixerSendSource(code, "${ch}Line", "Pre-fader, before the channel fader")
            CD_LINE -> MixerSendSource(code, "${ch}CD/Line", "Pre-fader, before the channel fader")
            DIGITAL -> MixerSendSource(code, "${ch}Digital", "Pre-fader, before the channel fader")
            PHONO -> MixerSendSource(code, "${ch}Phono", "Pre-fader; the turntable/DVS input")
            PRE_FADER -> MixerSendSource(code, "${ch}Pre-fader", "Includes everything you cue")
            POST_FADER -> MixerSendSource(code, "${ch}Post-fader", "What this channel sends to the mix")
            CROSSFADER_A -> MixerSendSource(code, "Crossfader A", "Channels assigned to side A")
            CROSSFADER_B -> MixerSendSource(code, "Crossfader B", "Channels assigned to side B")
            MIC -> MixerSendSource(code, "Mic", "Microphone input")
            REC_OUT -> MixerSendSource(code, "Rec Out", "The full mix")
            REC_OUT_NO_MIC -> MixerSendSource(code, "Rec Out (no mic)", "The full mix without the mic")
            AUX -> MixerSendSource(code, "Aux", "The AUX input")
            FX_SEND -> MixerSendSource(code, "FX Send", "What this channel sends to the effects")
            EXT1_SEND -> MixerSendSource(code, "EXT1 Send", "The external send 1 bus")
            EXT2_SEND -> MixerSendSource(code, "EXT2 Send", "The external send 2 bus")
            in (CH_POST_FADER_BASE + 1)..(CH_POST_FADER_BASE + 4) ->
                MixerSendSource(code, "CH${code - CH_POST_FADER_BASE} Post-fader", "What this channel sends to the mix")
            in (CH_PRE_FADER_BASE + 1)..(CH_PRE_FADER_BASE + 4) ->
                MixerSendSource(code, "CH${code - CH_PRE_FADER_BASE} Pre-fader", "Includes everything you cue")
            else -> MixerSendSource(
                code, "Source 0x" + code.toString(16).uppercase().padStart(2, '0'), "Set on the mixer"
            )
        }
    }
}
