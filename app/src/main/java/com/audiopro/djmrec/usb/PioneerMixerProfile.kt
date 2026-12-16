package com.audiopro.djmrec.usb

/** USB identities with known Pioneer mixer (or mixer-style controller) USB contracts and optional proprietary routing. */
enum class PioneerMixerProfile(
    val displayName: String,
    val productIds: Set<Int>,
    val defaultCaptureChannelOffset: Int,
    val outputCount: Int,
    val routeReadMode: RouteReadMode,
    val mixWithoutMicSources: List<Int>,
    val requiresPlaybackTraffic: Boolean = false,
    val playbackInterface: Int = -1,
    val playbackAlternateSetting: Int = -1,
    /**
     * Some models (confirmed: DJM-900NXS2) don't declare their audio-carrying interface under
     * the standard USB Audio Class (class 1 / subclass 2) at all -- the isochronous IN endpoint
     * lives on a USB_CLASS_VENDOR_SPEC (255) interface instead, which
     * [com.audiopro.djmrec.usb.UsbAudioDescriptorParser.findAudioStreamingInterfaces] never
     * looks at. When set (>= 0), [UsbAudioManager] falls back to scanning this exact
     * (interface, alt setting) for its isochronous IN endpoint regardless of declared class, and
     * uses [vendorCaptureChannelCount]/[vendorCaptureSubframeSize]/[vendorCaptureBitResolution]
     * as the wire format, since a vendor-class interface has no CS_INTERFACE AS_GENERAL/FORMAT_TYPE
     * descriptors to read those from.
     *
     * DJM-900NXS2 values: endpoint (0x82 IN / 0x01 OUT, both isochronous, 1024B, interval 1)
     * confirmed via on-device descriptor dump (2026-07-20). Channel count/subframe/bit
     * resolution are NOT confirmed -- no CS descriptor declares them, and no known Pioneer driver
     * for this model has been decompiled. The guess of 10ch/24-bit mirrors the DJM-A9's confirmed
     * playbackChannels=10/subframeBytes=3, since both share the identical 5-output
     * PioneerMixerProfile shape (suggesting the same underlying multichannel wire template).
     * `extractChannelOffset = -1` (auto-pick loudest pair) is used at the call site specifically
     * to stay robust against this channel-count guess being off by a constant factor.
     *
     * UPDATE 2026-07-20 (a): a raw hex dump of the untouched capture-endpoint wire bytes (see
     * [com.audiopro.djmrec.diagnostics] logcat output, `raw iso packet #N dump`) confirmed
     * genuine all-zero payload on every MIX-routed pair while music was confirmed audibly playing
     * on the mixer -- this rules out the channel/bit-depth guess above as the cause of silence (a
     * wrong format would misplace real nonzero bytes into the wrong slots, not zero them). Fixed
     * by sending the UAC1 SET_CUR sampling-frequency control transfer unconditionally (see
     * `setPioneerCaptureSampleRate` call site in native `UsbIsoAudioSource.cpp`), matching
     * Pioneer's own driver sequence captured via USBPcap -- real audio started flowing.
     *
     * UPDATE 2026-07-20 (b): once real audio was flowing, recordings came out quiet and
     * "washing machine"-distorted. Testing the real captured wire bytes from Pioneer's own driver
     * (whit_sound_on.pcapng, device 2b73:000a, endpoint 0x82) against every plausible
     * channel-count/subframe combination -- scoring each by how smooth/autocorrelated the decoded
     * samples come out, since real audio is continuous and a wrong stride produces near-noise --
     * showed 12 channels at 3-byte (24-bit) subframes fits roughly 10x better than every other
     * combination, including the 10-channel guess below. Corroborated independently: this app's
     * own observed capture packets are consistently 216 bytes, which divides evenly into 6 frames
     * of 12ch x 3B (36B/frame) but never evenly into the old assumed 10ch x 3B (30B/frame,
     * 216/30=7.2) -- a whole session's worth of packets that never once contained a whole number
     * of "frames" under the old assumption. vendorCaptureChannelCount corrected to 12.
     */
    val vendorCaptureInterface: Int = -1,
    val vendorCaptureAlternateSetting: Int = -1,
    val vendorCaptureChannelCount: Int = -1,
    val vendorCaptureSubframeSize: Int = -1,
    val vendorCaptureBitResolution: Int = -1,
    val vendorCaptureSampleRates: List<Int> = emptyList(),
    /**
     * Extra 0-based output indices (beyond [defaultCaptureChannelOffset]'s output) that
     * [com.audiopro.djmrec.usb.UsbAudioManager.establishPioneerRoute] should also set to MIX.
     * DJM-900NXS2: a USBPcap capture of Pioneer's Setting Utility confirmed both output 1
     * (USB1/2) and output 5 (USB9/10, index 4) accept `source=0x0A` for MIX -- routing both
     * up front means the app's own USB-channel-pair picker (and the auto-pick-loudest-pair
     * fallback) can land on either without a second round of vendor requests.
     */
    val additionalMixOutputs: List<Int> = emptyList(),
    /** AlphaTheta, or Pioneer's own ID on older models (DJM-750, DJM-850). */
    val vendorId: Int = ALPHATHETA_VENDOR_ID
) {
    DJM_A9(
        "DJM-A9", setOf(0x003C), 8, 5, RouteReadMode.SINGLE_OUTPUT_ZERO_BASED,
        listOf(0x0A, 0x0A, 0x0A, 0x0A, 0x0A), true, 1, 1
    ),
    DJM_V10(
        "DJM-V10", setOf(0x0034), 0, 6, RouteReadMode.NONE,
        List(6) { 0x0A },
        requiresPlaybackTraffic = true, playbackInterface = 0, playbackAlternateSetting = 1,
        vendorCaptureInterface = 0, vendorCaptureAlternateSetting = 1,
        vendorCaptureChannelCount = 12, vendorCaptureSubframeSize = 3,
        vendorCaptureBitResolution = 24,
        vendorCaptureSampleRates = listOf(44_100, 48_000, 96_000)
    ),
    DJM_V5(
        "DJM-V5", setOf(0x0058, 0x0059, 0x005A, 0x005B), 0, 4,
        RouteReadMode.SINGLE_OUTPUT_ONE_BASED, listOf(0x0E, 0x0E, 0x0E, 0x0E)
    ),
    DJM_900NXS2(
        "DJM-900NXS2", setOf(0x000A), 0, 5, RouteReadMode.ALL_OUTPUTS,
        listOf(0x0A, 0x0A, 0x0A, 0x0A, 0x0A),
        requiresPlaybackTraffic = true, playbackInterface = 0, playbackAlternateSetting = 1,
        vendorCaptureInterface = 0, vendorCaptureAlternateSetting = 1,
        vendorCaptureChannelCount = 12, vendorCaptureSubframeSize = 3, vendorCaptureBitResolution = 24,
        vendorCaptureSampleRates = listOf(96_000),
        additionalMixOutputs = listOf(4)
    ),
    // Fixed 48 kHz per the ALSA quirk ("12 channels capture @ 48kHz"); see kDjm750Mk2Profile.
    DJM_750MK2(
        "DJM-750MK2", setOf(0x001B), 0, 5, RouteReadMode.ALL_OUTPUTS,
        listOf(0x0F, 0x0F, 0x0F, 0x0F, 0x0A),
        requiresPlaybackTraffic = true, playbackInterface = 0, playbackAlternateSetting = 1,
        vendorCaptureInterface = 0, vendorCaptureAlternateSetting = 1,
        vendorCaptureChannelCount = 12, vendorCaptureSubframeSize = 3,
        vendorCaptureBitResolution = 24, vendorCaptureSampleRates = listOf(48_000)
    ),
    // ALSA DJM-S11 contract: capture if2, playback if1, MIX REC OUT on USB5/6 only.
    DJM_S11(
        "DJM-S11", setOf(0x0037), 4, 3, RouteReadMode.NONE,
        listOf(-1, -1, 0x0A),
        requiresPlaybackTraffic = true, playbackInterface = 1, playbackAlternateSetting = 1,
        vendorCaptureInterface = 2, vendorCaptureAlternateSetting = 1,
        vendorCaptureChannelCount = 10, vendorCaptureSubframeSize = 3,
        vendorCaptureBitResolution = 24, vendorCaptureSampleRates = listOf(48_000)
    ),
    DJM_450(
        "DJM-450", setOf(0x0013), 0, 3, RouteReadMode.NONE,
        listOf(0x0A, 0x0A, 0x0A),
        requiresPlaybackTraffic = true, playbackInterface = 0, playbackAlternateSetting = 1,
        vendorCaptureInterface = 0, vendorCaptureAlternateSetting = 1,
        vendorCaptureChannelCount = 8, vendorCaptureSubframeSize = 3,
        vendorCaptureBitResolution = 24, vendorCaptureSampleRates = listOf(48_000)
    ),
    // Linux quirks-table.h / mixer_quirks.c: the DJM-450's wire format and route table, 48 kHz only.
    DJM_250MK2(
        "DJM-250MK2", setOf(0x0017), 0, 3, RouteReadMode.NONE,
        listOf(0x0A, 0x0A, 0x0A),
        requiresPlaybackTraffic = true, playbackInterface = 0, playbackAlternateSetting = 1,
        vendorCaptureInterface = 0, vendorCaptureAlternateSetting = 1,
        vendorCaptureChannelCount = 8, vendorCaptureSubframeSize = 3,
        vendorCaptureBitResolution = 24, vendorCaptureSampleRates = listOf(48_000)
    ),
    // Linux quirks-table.h: Pioneer vendor ID, vendor-class if0/alt1, 8ch S24_3LE at 44.1/48/96 kHz.
    DJM_750(
        "DJM-750", setOf(0x017F), 0, 4, RouteReadMode.NONE,
        List(4) { 0x0A },
        requiresPlaybackTraffic = true, playbackInterface = 0, playbackAlternateSetting = 1,
        vendorCaptureInterface = 0, vendorCaptureAlternateSetting = 1,
        vendorCaptureChannelCount = 8, vendorCaptureSubframeSize = 3,
        vendorCaptureBitResolution = 24, vendorCaptureSampleRates = listOf(44_100, 48_000, 96_000),
        vendorId = 0x08E4 // PIONEER_VENDOR_ID: the companion is not initialized yet here
    ),
    DJM_850(
        "DJM-850", setOf(0x0163), 0, 4, RouteReadMode.NONE,
        List(4) { 0x0A },
        requiresPlaybackTraffic = true, playbackInterface = 0, playbackAlternateSetting = 1,
        vendorCaptureInterface = 0, vendorCaptureAlternateSetting = 1,
        vendorCaptureChannelCount = 8, vendorCaptureSubframeSize = 3,
        vendorCaptureBitResolution = 24, vendorCaptureSampleRates = listOf(44_100, 48_000, 96_000),
        vendorId = 0x08E4 // PIONEER_VENDOR_ID: the companion is not initialized yet here
    ),
    // The original DJM-900NXS ("DJM-900nexus" over USB): its firmware 1.32 carries the DJM-850's
    // USB descriptors, so it records the same way.
    DJM_900NXS(
        "DJM-900NXS", setOf(0x0158), 0, 4, RouteReadMode.NONE,
        List(4) { 0x0A },
        requiresPlaybackTraffic = true, playbackInterface = 0, playbackAlternateSetting = 1,
        vendorCaptureInterface = 0, vendorCaptureAlternateSetting = 1,
        vendorCaptureChannelCount = 8, vendorCaptureSubframeSize = 3,
        vendorCaptureBitResolution = 24, vendorCaptureSampleRates = listOf(44_100, 48_000, 96_000),
        vendorId = 0x08E4
    ),
    // DJM-900SRT (product ID from its Windows driver 1.310): its firmware is encrypted, but that
    // driver is the same build as the DJM-850's and DJM-900NXS's, with the same four-pair table.
    DJM_900SRT(
        "DJM-900SRT", setOf(0x0188), 0, 4, RouteReadMode.NONE,
        List(4) { 0x0A },
        requiresPlaybackTraffic = true, playbackInterface = 0, playbackAlternateSetting = 1,
        vendorCaptureInterface = 0, vendorCaptureAlternateSetting = 1,
        vendorCaptureChannelCount = 8, vendorCaptureSubframeSize = 3,
        vendorCaptureBitResolution = 24, vendorCaptureSampleRates = listOf(44_100, 48_000, 96_000),
        vendorId = 0x08E4
    ),
    // DJ controllers with a mixer-style USB interface: vendor-class if0/alt1, 44.1 kHz only, wire
    // format from Linux quirks-table.h. The master comes back on a fixed record pair (VirtualDJ's
    // preset audio setups), so no route is written except the DDJ-SZ's.
    // DDJ-1000: a 2024 kernel patch tested on the hardware (6 out, 12 in); records IN 11/12.
    DDJ_1000(
        "DDJ-1000", setOf(0x0020), 10, 6, RouteReadMode.NONE,
        List(6) { -1 },
        requiresPlaybackTraffic = true, playbackInterface = 0, playbackAlternateSetting = 1,
        vendorCaptureInterface = 0, vendorCaptureAlternateSetting = 1,
        vendorCaptureChannelCount = 12, vendorCaptureSubframeSize = 3,
        vendorCaptureBitResolution = 24, vendorCaptureSampleRates = listOf(44_100)
    ),
    // 32-bit samples (S32_LE); records IN 9/10.
    DDJ_SX3(
        "DDJ-SX3", setOf(0x0023), 8, 5, RouteReadMode.NONE,
        List(5) { -1 },
        requiresPlaybackTraffic = true, playbackInterface = 0, playbackAlternateSetting = 1,
        vendorCaptureInterface = 0, vendorCaptureAlternateSetting = 1,
        vendorCaptureChannelCount = 10, vendorCaptureSubframeSize = 4,
        vendorCaptureBitResolution = 32, vendorCaptureSampleRates = listOf(44_100)
    ),
    // Records USB 9/10, which the kernel's DDJ-SZ "arm" sequence sets to MIX (REC OUT), 0x050A.
    DDJ_SZ(
        "DDJ-SZ", setOf(0x0191), 8, 5, RouteReadMode.NONE,
        listOf(-1, -1, -1, -1, 0x0A),
        requiresPlaybackTraffic = true, playbackInterface = 0, playbackAlternateSetting = 1,
        vendorCaptureInterface = 0, vendorCaptureAlternateSetting = 1,
        vendorCaptureChannelCount = 10, vendorCaptureSubframeSize = 3,
        vendorCaptureBitResolution = 24, vendorCaptureSampleRates = listOf(44_100),
        vendorId = 0x08E4
    ),
    // Records channels 5/6.
    DDJ_SR2(
        "DDJ-SR2", setOf(0x001E), 4, 3, RouteReadMode.NONE,
        List(3) { -1 },
        requiresPlaybackTraffic = true, playbackInterface = 0, playbackAlternateSetting = 1,
        vendorCaptureInterface = 0, vendorCaptureAlternateSetting = 1,
        vendorCaptureChannelCount = 6, vendorCaptureSubframeSize = 3,
        vendorCaptureBitResolution = 24, vendorCaptureSampleRates = listOf(44_100)
    );

    val hasVendorCaptureOverride: Boolean get() = vendorCaptureInterface >= 0

    /** Recording confirmed by the project owner; other profiles still need physical testing. */
    val isHardwareConfirmed: Boolean get() = this == DJM_A9 || this == DJM_750MK2

    enum class RouteReadMode(val responseLength: Int) {
        NONE(0),
        SINGLE_OUTPUT_ZERO_BASED(2),
        SINGLE_OUTPUT_ONE_BASED(2),
        ALL_OUTPUTS(5)
    }

    fun routeReadValue(outputIndex: Int): Int = when (routeReadMode) {
        RouteReadMode.NONE -> 0
        RouteReadMode.SINGLE_OUTPUT_ZERO_BASED -> outputIndex
        RouteReadMode.SINGLE_OUTPUT_ONE_BASED -> outputIndex + 1
        RouteReadMode.ALL_OUTPUTS -> 0
    }

    fun decodeRouteSource(response: ByteArray, outputIndex: Int): Int? = when (routeReadMode) {
        RouteReadMode.NONE -> null
        RouteReadMode.SINGLE_OUTPUT_ZERO_BASED,
        RouteReadMode.SINGLE_OUTPUT_ONE_BASED -> response.getOrNull(1)?.toInt()?.and(0xFF)
        RouteReadMode.ALL_OUTPUTS -> response.getOrNull(outputIndex)?.toInt()?.and(0xFF)
    }

    fun isRouteResponseValid(response: ByteArray, outputIndex: Int): Boolean =
        response.size == routeReadMode.responseLength && when (routeReadMode) {
            RouteReadMode.NONE -> false
            RouteReadMode.SINGLE_OUTPUT_ZERO_BASED ->
                response.firstOrNull()?.toInt()?.and(0xFF) == outputIndex
            RouteReadMode.SINGLE_OUTPUT_ONE_BASED ->
                response.firstOrNull()?.toInt()?.and(0xFF) == outputIndex + 1
            RouteReadMode.ALL_OUTPUTS -> outputIndex in response.indices
        }

    companion object {
        const val ALPHATHETA_VENDOR_ID = 0x2B73
        const val PIONEER_VENDOR_ID = 0x08E4
        const val ROUTE_GET_REQUEST = 0x00
        const val ROUTE_SET_REQUEST = 0x03
        const val ROUTE_INDEX = 0x8002

        fun find(vendorId: Int, productId: Int): PioneerMixerProfile? =
            entries.firstOrNull { it.vendorId == vendorId && productId in it.productIds }
    }
}
