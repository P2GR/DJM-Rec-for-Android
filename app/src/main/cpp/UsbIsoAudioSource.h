#pragma once
#include "ChannelActivity.h"

#include <atomic>
#include <array>
#include <chrono>
#include <condition_variable>
#include <cstdint>
#include <functional>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#include "PioneerMixerProfiles.h"

struct libusb_context;
struct libusb_device_handle;
struct libusb_transfer;

namespace djmrec {

/**
 * Captures the raw isochronous USB audio stream directly via libusb, bypassing AAudio /
 * AudioRecord entirely.
 *
 * Why: Android's audio HAL only ever exposes channels 1/2 (or, at best, the full interleaved
 * N-channel block starting at channel 1) of a UAC2 interface -- there is no public API to
 * select an arbitrary channel *offset*. DJ mixers such as the Pioneer DJM-A9 expose one
 * combined multichannel interface, which AAudio cannot target pair-by-pair. This class
 * configures the selected pair when needed, then demuxes it from the isochronous IN endpoint.
 *
 * How: libusb_wrap_sys_device() wraps an already-open, already-permission-granted fd (from
 * Kotlin's `UsbDeviceConnection.getFileDescriptor()`) -- libusb never calls open() on the
 * device node itself, which is exactly why this works without root on stock Android.
 *
 * Threading: start()/stop() are expected to be called from a single control thread (the
 * caller is responsible for not calling them concurrently). Internally, a dedicated thread
 * pumps libusb_handle_events_timeout_completed(); the FrameCallback supplied to start() is
 * invoked synchronously from that thread and must not block or perform blocking I/O.
 *
 * Lifetime contract: the Kotlin-side UsbDeviceConnection that produced Config::fd MUST remain
 * open (not .close()'d) for the entire time this object is running -- closing it invalidates
 * the fd out from under libusb mid-capture.
 */
class UsbIsoAudioSource {
public:
    struct Config {
        int fd = -1;                  // UsbDeviceConnection.getFileDescriptor()
        int interfaceNumber = -1;      // AudioStreaming interface number
        int alternateSetting = -1;     // alt setting that activates the isochronous endpoint
        int endpointAddress = -1;      // e.g. 0x81 (bit 7 set = IN)
        int maxPacketSize = 0;         // wMaxPacketSize from the endpoint descriptor
        int totalChannels = 2;         // channels in the *wire* format (e.g. 12 for the DJM-A9)
        int subframeSize = 4;          // bytes per sample container (1/2/3/4)
        int bitResolution = 24;        // significant bits per sample within the container
        int extractChannelOffset = 0;  // 0-indexed first channel of the stereo pair; -1 = auto-pick loudest pair
        int clockControlInterfaceNumber = -1;
        int clockSourceId = -1;
        bool clockSupportsFrequencySet = false;
        int requestedSampleRate = 48000;
        int feedbackEndpointAddress = -1;
        int feedbackMaxPacketSize = 0;
        int vendorId = -1;
        int productId = -1;
        std::vector<uint8_t> rawDescriptors;
        // Multitrack ("advanced mode"): also hand every decoded wire channel to the callback,
        // and never re-route all Pioneer outputs to MIX when the stream starts silent -- that
        // fallback would overwrite the per-track routing.
        bool emitAllChannels = false;
        bool disableRouteFallback = false;
    };

    struct TransferStatsSnapshot {
        uint64_t packetsCompleted = 0;
        uint64_t packetsMissed = 0;
        uint64_t packetsEmpty = 0;
        uint64_t packetsPartial = 0;
        uint64_t bytesReceived = 0;
        uint64_t nonZeroBytesReceived = 0;
        uint64_t resubmitFailures = 0;
    };

    /** Canonical (left-justified, sign-extended) int32 interleaved STEREO frames, plus -- only
     *  when Config::emitAllChannels -- the same frames with every wire channel (@p allChannels,
     *  @p wireChannels per frame; null otherwise).
     *  Invoked on this object's internal libusb event-handling thread -- must not block. */
    using FrameCallback = std::function<void(const int32_t* interleavedStereo,
                                             const int32_t* allChannels, int wireChannels,
                                             size_t frameCount)>;

    UsbIsoAudioSource() = default;
    ~UsbIsoAudioSource();

    UsbIsoAudioSource(const UsbIsoAudioSource&) = delete;
    UsbIsoAudioSource& operator=(const UsbIsoAudioSource&) = delete;

    /** Returns an empty string on success, or a human-readable error otherwise. */
    std::string start(const Config& config, FrameCallback callback);

    /** Idempotent; safe to call even if start() failed partway through or was never called. */
    void stop();

    bool isRunning() const { return mRunning.load(std::memory_order_acquire); }
    int openedSampleRate() const { return mOpenedSampleRate.load(std::memory_order_acquire); }

    /**
     * Waits briefly for the active endpoint's frame cadence, then returns the measured rate.
     * This is the authoritative fallback when UAC2 clock controls are read-only or unavailable.
     */
    int waitForMeasuredSampleRate(int timeoutMs);

    TransferStatsSnapshot getTransferStats() const;

    /** First channel of the stereo pair being emitted; -1 while AUTO has not locked a pair. */
    int resolvedChannelOffset() const { return mResolvedChannelOffset.load(std::memory_order_relaxed); }

    /**
     * Multitrack only: routes Pioneer USB output @p output (0-based pair) to vendor source
     * @p source. The previous route is read first and the change verified by reading it back,
     * so stop() can restore it; outputs whose route cannot be read are refused. Mixers that
     * cannot report routes pass @p restoreSource (>= 0): the route is written without a read
     * and stop() writes @p restoreSource back. Blocking control transfers -- call from a
     * control thread, never the audio callback. Returns 0 on success or a negative kRoute* error.
     */
    int setPioneerOutputSource(int output, int source, int restoreSource = -1);
    /** Current vendor source of Pioneer USB output @p output, or -1 when it cannot be read. */
    int readPioneerOutputSource(int output);

    static constexpr int kRouteUnsupported = -1;
    static constexpr int kRouteUnreadable = -2;
    static constexpr int kRouteWriteFailed = -3;
    static constexpr int kRouteNotVerified = -4;

    /** Release-safe, read-only snapshot used by exported support reports. */
    std::string diagnosticSummary() const;

private:
    void eventThreadLoop();
    void handleCompletedTransfer(libusb_transfer* transfer);
    void handlePlaybackTransfer(libusb_transfer* transfer);
    void demuxAndEmit(const uint8_t* data, size_t length);
    /** A missed packet becomes the silence it would have carried, so the timeline keeps its length. */
    void emitMissedPacketSilence();
    void updateMeasuredSampleRate(size_t payloadBytes);
    bool submitTransfer(libusb_transfer* transfer);
    bool submitPlaybackTransfer(libusb_transfer* transfer);
    bool startPioneerPlaybackSilence(int sampleRate);
    void configurePioneerRecordingRoute();
    void routeAllPioneerOutputsToMix();
    void routePioneerOutputToMix(int output);
    void restorePioneerRecordingRoute();

    static void onTransferComplete(libusb_transfer* transfer);
    static void onPlaybackTransferComplete(libusb_transfer* transfer);

    static constexpr int kNumTransfers = 8;
    static constexpr int kPacketsPerTransfer = 16;

    Config mConfig{};
    FrameCallback mCallback;

    libusb_context* mContext = nullptr;
    libusb_device_handle* mHandle = nullptr;
    int mClaimedClockControlInterface = -1;
    int mClaimedPlaybackInterface = -1;
    const PioneerMixerProfile* mMixerProfile = nullptr;
    std::array<int, 6> mPioneerOriginalSources{{-1, -1, -1, -1, -1, -1}};
    std::array<int, 6> mPioneerAppliedSources{{-1, -1, -1, -1, -1, -1}};
    std::array<bool, 6> mPioneerRoutesChanged{{false, false, false, false, false, false}};
    std::array<bool, 6> mPioneerRouteWriteOnly{{false, false, false, false, false, false}};
    mutable std::mutex mDiagnosticMutex;
    std::vector<libusb_transfer*> mTransfers;
    std::vector<libusb_transfer*> mPlaybackTransfers;
    int mPlaybackPacketsPerSecond = 0;
    int mPlaybackFrameBytes = 0;
    int mPlaybackMaxPacketSize = 0;
    uint64_t mPlaybackFrameRemainder = 0;
    std::atomic<int> mPioneerFallbackStage{0};
    // -999 means no request was sent; libusb errors use -1 through -99.
    std::atomic<int> mEndpointRateSetResult{-999};
    std::atomic<int> mDjm450RouteSetResult{-999};
    std::atomic<int> mDjm450RouteValue{-1};

    std::atomic<bool> mRunning{false};
    std::atomic<int> mOutstandingTransfers{0};
    std::atomic<uint64_t> mPacketsCompleted{0};
    std::atomic<uint64_t> mPacketsMissed{0};
    std::atomic<uint64_t> mPacketsEmpty{0};
    std::atomic<uint64_t> mPacketsPartial{0};
    std::atomic<uint64_t> mBytesReceived{0};
    std::atomic<uint64_t> mNonZeroBytesReceived{0};
    std::atomic<uint64_t> mResubmitFailures{0};
    std::thread mEventThread;

    std::vector<uint8_t> mCarryover; // partial-frame bytes carried over between packets
    std::vector<uint8_t> mWorking;   // scratch: carryover + newest packet, reused per call
    std::vector<int32_t> mScratch;   // reusable decode buffer, grown as needed
    std::vector<int32_t> mWideScratch; // every decoded wire channel (Config::emitAllChannels)
    std::vector<uint8_t> mMissedPacketSilence; // libusb event thread only
    std::vector<uint32_t> mPairPeaks;
    ChannelActivity mChannelActivity;
    std::atomic<int> mResolvedChannelOffset{-1};
    size_t mFramesSincePeakLog = 0;
    bool mLoggedPayloadWindow = false;
    bool mLoggedPayloadSignal = false;
    uint64_t mBytesSincePeakLog = 0;
    uint64_t mNonZeroBytesSincePeakLog = 0;
    int mRawPacketDumpsLogged = 0; // caps one-time hex dumps of raw iso packet payload at capture start
    std::atomic<int> mOpenedSampleRate{0};

    std::mutex mRateProbeMutex;
    std::condition_variable mRateProbeReady;
    std::chrono::steady_clock::time_point mRateProbeStart{};
    uint64_t mRateProbeBytes = 0;
    bool mRateProbeStarted = false;
    std::atomic<bool> mRateProbeResolved{false};
    uint64_t mRateProbePackets = 0;
    int mCapturePacketsPerSecond = 0;
    int mConfirmedClockRate = 0;         // expected rate: mixer profile or clock/endpoint query
    std::atomic<int> mPacketSampleRate{0}; // measured from packet cadence, 0 if unusable
};

} // namespace djmrec
