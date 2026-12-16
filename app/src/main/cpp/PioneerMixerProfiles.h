#pragma once

#include <array>

namespace djmrec {

enum class PioneerRouteReadMode {
    None,
    SingleOutputZeroBased,
    SingleOutputOneBased,
    AllOutputs
};

constexpr int kAlphaThetaVendorId = 0x2B73;
/** Older Pioneer DJ products (DJM-750, DJM-850) use Pioneer's own vendor ID. */
constexpr int kPioneerVendorId = 0x08E4;

struct PioneerMixerProfile {
    const char* name;
    int productIdFirst;
    int productIdLast;
    int outputCount;
    int defaultOutput;
    std::array<int, 6> mixWithMicSources;
    std::array<int, 6> mixWithoutMicSources;
    PioneerRouteReadMode routeReadMode;
    bool usesEndpointSampleRate;
    bool requiresPlaybackTraffic;
    int playbackInterface;
    int playbackAlternateSetting;
    int playbackOutChannels;
    int playbackOutSubframeBytes;
    int captureInChannels;
    int captureInSubframeBytes;
    int captureInBitResolution;
    int fixedCaptureInSampleRate;
    int vendorId = kAlphaThetaVendorId;
};

// Values derived from installed Pioneer/AlphaTheta setup DLLs and kernel drivers.
// Channel counts cross-verified against Linux kernel snd-usb-audio quirks-table.h
// (torvalds/linux master, 2026-08-14).
// DJM-A9 capture uses standard UAC AudioStreaming (captureInChannels=0 -- read from descriptor).
constexpr PioneerMixerProfile kDjmA9Profile{
    "DJM-A9", 0x003C, 0x003C, 5, 4,
    {0x09, 0x09, 0x09, 0x09, 0x09, -1},
    {0x0A, 0x0A, 0x0A, 0x0A, 0x0A, -1},
    PioneerRouteReadMode::SingleOutputZeroBased, true, true, 1, 1, 10, 3, 0, 0, 0, 0
};

// DJM-V10_Setup.dll exposes six USB input pairs. Its raw route table maps MIX(REC OUT) to
// source 0x0A for every pair. The kernel quirk confirms the vendor-class if0/alt1 wire format.
// Route GET semantics were not established, so only the pre-capture SET path uses this mapping.
constexpr PioneerMixerProfile kDjmV10Profile{
    "DJM-V10", 0x0034, 0x0034, 6, 0,
    {0x0A, 0x0A, 0x0A, 0x0A, 0x0A, 0x0A},
    {0x0A, 0x0A, 0x0A, 0x0A, 0x0A, 0x0A},
    PioneerRouteReadMode::None, true, true, 0, 1,
    12, 3, 12, 3, 24, 0
};

constexpr PioneerMixerProfile kDjmV5Profile{
    "DJM-V5", 0x0058, 0x005B, 4, 0,
    {0x0A, 0x0A, 0x0A, 0x0A, -1, -1},
    {0x0E, 0x0E, 0x0E, 0x0E, -1, -1},
    PioneerRouteReadMode::SingleOutputOneBased, true, false, -1, -1, 0, 0, 0, 0, 0, 0
};

// requiresPlaybackTraffic added 2026-07-20: a raw hex dump of the capture endpoint's untouched
// wire bytes (taken before any channel/format demux) confirmed genuine all-zero payload across
// every MIX-routed output pair, with music confirmed audibly playing on the mixer at the time --
// ruling out both "no signal at the source" and "wrong channel/bit-depth guess" (a format error
// would misplace real nonzero bytes, not zero them). The remaining hypothesis, mirrored from
// DJM-A9's confirmed-working requiresPlaybackTraffic mechanism: this endpoint may only emit real
// audio once the host is also driving its OUT direction. Unlike DJM-A9 (separate playback
// interface/alt-setting from its capture interface), DJM-900NXS2's OUT endpoint (0x01) lives on
// the SAME vendor-class interface+alt-setting (if0/alt1) as its IN capture endpoint (0x82) --
// untested territory, since no prior USBPcap capture confirms what this OUT endpoint expects.
// ALSA quirk (Linux kernel quirks-table.h) confirms: 10 playback channels, 12 capture channels.
constexpr PioneerMixerProfile kDjm900Nxs2Profile{
    "DJM-900NXS2", 0x000A, 0x000A, 5, 0,
    {0x0A, 0x0A, 0x0A, 0x0A, 0x0A, -1},
    {0x0A, 0x0A, 0x0A, 0x0A, 0x0A, -1},
    PioneerRouteReadMode::AllOutputs, true, true, 0, 1,
    10, 3,  // playback OUT keepalive (10ch per ALSA snd-usb-audio quirk)
    12, 3, 24, 96000 // capture IN PCM
};

// Same vendor-class interface topology as DJM-900NXS2: isochronous IN endpoint (0x82) lives on
// if0/alt1 declared as USB_CLASS_VENDOR_SPEC (255), OUT endpoint (0x01) on the same interface.
// requiresPlaybackTraffic and vendor-capture override applied per the same evidence chain.
// ALSA quirk: "10 channels playback & 12 channels capture @ 48kHz S24LE" -- unlike the
// DJM-900NXS2 the 750MK2 only runs at 48 kHz. It accepts a 96 kHz SET_CUR but keeps streaming
// 48 kHz, which recorded every set at double speed while this profile said 96 kHz (issue #4).
constexpr PioneerMixerProfile kDjm750Mk2Profile{
    "DJM-750MK2", 0x001B, 0x001B, 5, 0,
    {0x0F, 0x0F, 0x0F, 0x0F, 0x0A, -1},
    {0x0F, 0x0F, 0x0F, 0x0F, 0x0A, -1},
    PioneerRouteReadMode::AllOutputs, true, true, 0, 1,
    10, 3,  // playback OUT keepalive (10ch per ALSA snd-usb-audio quirk)
    12, 3, 24, 48000 // capture IN PCM
};

constexpr PioneerMixerProfile kDjm450Profile{
    "DJM-450", 0x0013, 0x0013, 3, 0,
    {0x0A, 0x0A, 0x0A, -1, -1, -1},
    {0x0A, 0x0A, 0x0A, -1, -1, -1},
    PioneerRouteReadMode::None, true, true, 0, 1,
    8, 3,  // playback OUT PCM
    8, 3, 24, 48000 // capture IN PCM
};

// -1 preserves a fixed/unconfigurable pair; AUTO uses the profile's default MIX pair.
constexpr int pioneerMixRouteValue(const PioneerMixerProfile& profile, int channelOffset) {
    if (channelOffset < -1 || (channelOffset >= 0 && channelOffset % 2 != 0)) return -1;
    const int output = channelOffset < 0 ? profile.defaultOutput : channelOffset / 2;
    if (output < 0 || output >= profile.outputCount) return -1;
    const int source = profile.mixWithoutMicSources[output];
    return source < 0 ? -1 : ((output + 1) << 8) | source;
}

// Linux ALSA quirks-table.h and mixer_quirks.c: separate UAC2 interfaces,
// fixed 48 kHz, and MIX REC OUT available on capture pair 5/6 only.
constexpr PioneerMixerProfile kDjmS11Profile{
    "DJM-S11", 0x0037, 0x0037, 3, 2,
    {-1, -1, 0x0A, -1, -1, -1},
    {-1, -1, 0x0A, -1, -1, -1},
    PioneerRouteReadMode::None, false, true, 1, 1,
    14, 3, 10, 3, 24, 48000
};

// Linux quirks-table.h: vendor-class if0/alt1, 8ch capture on EP 0x82 and 8ch playback on
// EP 0x01, S24_3LE, 48 kHz only. mixer_quirks.c gives it the DJM-450's route table (USB 1/2
// and 3/4 per channel, 5/6 the mix), so it takes the DJM-450's write-only route setup.
constexpr PioneerMixerProfile kDjm250Mk2Profile{
    "DJM-250MK2", 0x0017, 0x0017, 3, 0,
    {0x0A, 0x0A, 0x0A, -1, -1, -1},
    {0x0A, 0x0A, 0x0A, -1, -1, -1},
    PioneerRouteReadMode::None, true, true, 0, 1,
    8, 3, 8, 3, 24, 48000
};

// DJM-750 (MK1) and DJM-850: Pioneer vendor ID, vendor-class if0/alt1, 8ch capture on EP 0x86
// and 8ch playback on EP 0x05, S24_3LE at 44.1/48/96 kHz (Linux quirks-table.h). The kernel
// sends the same endpoint rate SET_CUR as for the DJM-900NXS2, to the capture endpoint.
constexpr PioneerMixerProfile kDjm750Profile{
    "DJM-750", 0x017F, 0x017F, 4, 0,
    {0x0A, 0x0A, 0x0A, 0x0A, -1, -1},
    {0x0A, 0x0A, 0x0A, 0x0A, -1, -1},
    PioneerRouteReadMode::None, true, true, 0, 1,
    8, 3, 8, 3, 24, 0, kPioneerVendorId
};

constexpr PioneerMixerProfile kDjm850Profile{
    "DJM-850", 0x0163, 0x0163, 4, 0,
    {0x0A, 0x0A, 0x0A, 0x0A, -1, -1},
    {0x0A, 0x0A, 0x0A, 0x0A, -1, -1},
    PioneerRouteReadMode::None, true, true, 0, 1,
    8, 3, 8, 3, 24, 0, kPioneerVendorId
};

// DJM-900NXS (USB product string "DJM-900nexus"): no Linux support, but the USB descriptors in
// its official firmware 1.32 image are the DJM-850's: vendor-class if0/alt1 with isochronous
// async EP 0x05 OUT and EP 0x86 IN (1024 bytes), audio control on if1, MIDI on if2 (EP 0x87).
// Four USB output pairs, 24-bit at 44.1/48/96 kHz (operating instructions).
constexpr PioneerMixerProfile kDjm900NxsProfile{
    "DJM-900NXS", 0x0158, 0x0158, 4, 0,
    {0x0A, 0x0A, 0x0A, 0x0A, -1, -1},
    {0x0A, 0x0A, 0x0A, 0x0A, -1, -1},
    PioneerRouteReadMode::None, true, true, 0, 1,
    8, 3, 8, 3, 24, 0, kPioneerVendorId
};

// DJM-900SRT: encrypted firmware, but its Windows driver 1.310 is the DJM-900NXS's build with the
// same four-pair route table, so it gets the DJM-900NXS's USB design.
constexpr PioneerMixerProfile kDjm900SrtProfile{
    "DJM-900SRT", 0x0188, 0x0188, 4, 0,
    {0x0A, 0x0A, 0x0A, 0x0A, -1, -1},
    {0x0A, 0x0A, 0x0A, 0x0A, -1, -1},
    PioneerRouteReadMode::None, true, true, 0, 1,
    8, 3, 8, 3, 24, 0, kPioneerVendorId
};

// DJ controllers with a mixer-style USB interface: vendor-class if0/alt1, fixed 44.1 kHz, wire
// format from Linux quirks-table.h (DDJ-1000: a 2024 patch tested on the hardware). The master
// returns on a fixed record pair, so no route is read or written, except the DDJ-SZ's USB 9/10:
// the kernel sets it to REC OUT (sent here by UsbAudioManager) and sends the endpoint rate.
constexpr PioneerMixerProfile kDdj1000Profile{
    "DDJ-1000", 0x0020, 0x0020, 6, 5,
    {-1, -1, -1, -1, -1, -1},
    {-1, -1, -1, -1, -1, -1},
    PioneerRouteReadMode::None, false, true, 0, 1,
    6, 3, 12, 3, 24, 44100
};

constexpr PioneerMixerProfile kDdjSx3Profile{
    "DDJ-SX3", 0x0023, 0x0023, 5, 4,
    {-1, -1, -1, -1, -1, -1},
    {-1, -1, -1, -1, -1, -1},
    PioneerRouteReadMode::None, false, true, 0, 1,
    12, 4, 10, 4, 32, 44100
};

constexpr PioneerMixerProfile kDdjSzProfile{
    "DDJ-SZ", 0x0191, 0x0191, 5, 4,
    {-1, -1, -1, -1, 0x0A, -1},
    {-1, -1, -1, -1, 0x0A, -1},
    PioneerRouteReadMode::None, true, true, 0, 1,
    10, 3, 10, 3, 24, 44100, kPioneerVendorId
};

constexpr PioneerMixerProfile kDdjSr2Profile{
    "DDJ-SR2", 0x001E, 0x001E, 3, 2,
    {-1, -1, -1, -1, -1, -1},
    {-1, -1, -1, -1, -1, -1},
    PioneerRouteReadMode::None, false, true, 0, 1,
    4, 3, 6, 3, 24, 44100
};

/** Only the default output can carry the mix, so AUTO must not lock onto a deck or input pair. */
constexpr bool onlyDefaultOutputCarriesMix(const PioneerMixerProfile& profile) {
    for (int output = 0; output < profile.outputCount; ++output) {
        if (output != profile.defaultOutput && profile.mixWithoutMicSources[output] >= 0) return false;
    }
    return true;
}
static_assert(onlyDefaultOutputCarriesMix(kDjmS11Profile) && onlyDefaultOutputCarriesMix(kDdjSzProfile) &&
              onlyDefaultOutputCarriesMix(kDdj1000Profile), "fixed record pairs");
static_assert(!onlyDefaultOutputCarriesMix(kDjmA9Profile) && !onlyDefaultOutputCarriesMix(kDjm750Mk2Profile),
              "mixers that route every pair keep AUTO");

/** Write-only models whose MIX route is set once after interface and rate setup. */
constexpr bool usesPostSetupMixRoute(const PioneerMixerProfile* profile) {
    return profile == &kDjm450Profile || profile == &kDjm250Mk2Profile;
}

inline const PioneerMixerProfile* findPioneerMixerProfile(int vendorId, int productId) {
    constexpr const PioneerMixerProfile* profiles[] = {
        &kDjmA9Profile, &kDjmV10Profile, &kDjmV5Profile, &kDjm900Nxs2Profile,
        &kDjm750Mk2Profile, &kDjm450Profile, &kDjmS11Profile, &kDjm250Mk2Profile,
        &kDjm750Profile, &kDjm850Profile, &kDjm900NxsProfile, &kDjm900SrtProfile,
        &kDdj1000Profile, &kDdjSx3Profile, &kDdjSzProfile, &kDdjSr2Profile
    };
    for (const auto* profile : profiles) {
        if (vendorId == profile->vendorId &&
            productId >= profile->productIdFirst && productId <= profile->productIdLast) {
            return profile;
        }
    }
    return nullptr;
}

} // namespace djmrec
