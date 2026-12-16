#pragma once

#include <algorithm>
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <memory>

namespace djmrec {

/**
 * The phone's built-in mic as one extra channel of the recording, on the mixer's clock.
 *
 * Producer (MicCapture's reader thread, through JNI): push() appends mono samples to a lock-free
 * single-producer/single-consumer ring; a block that does not fit is dropped and counted.
 *
 * Consumer (the capture thread): pull() returns exactly the samples asked for, one per captured
 * mixer frame. A 4-point cubic resampler reads the ring at a ratio steered by a slow PI loop
 * (critically damped, kLoopSeconds) that holds the ring's fill at kTargetSeconds, so the mic's
 * clock drift is corrected while recording and the mic stays a constant delay behind the set.
 * The fill is the last push plus the time since it, which removes the saw-tooth of block-wise
 * delivery. A (re)start waits for the target fill and then drops the excess, so every start gets
 * the same delay. Before that, after an underrun and while the mic is stopped, pull() returns
 * zeros. pull() never blocks, locks or allocates.
 */
class PhoneMicInput {
public:
    static constexpr size_t kCapacity = size_t{1} << 17; // samples: 2.7 s at 48 kHz
    static constexpr double kTargetSeconds = 0.1;
    static constexpr double kLoopSeconds = 30.0;
    static constexpr double kFilterSeconds = 2.0;         // smooths the fill before the loop
    static constexpr double kMaxCorrection = 1e-3;        // ±1000 ppm
    static constexpr double kResyncSeconds = 0.5;         // this far above the target: jump back

    PhoneMicInput() : mBuffer(std::make_unique<float[]>(kCapacity)) {}

    // --- Control thread (not the capture thread); calls are serialized by the caller. ---

    /**
     * Mic samples at @p micRate start arriving for a recording at @p outputRate. A new
     * recording forgets the clock estimate and the counters; a resume keeps them.
     */
    void begin(int micRate, int outputRate, bool newRecording) {
        mPendingMicRate.store(micRate, std::memory_order_relaxed);
        mPendingOutputRate.store(outputRate, std::memory_order_relaxed);
        if (newRecording) {
            mForgetClock.store(true, std::memory_order_relaxed);
            mUnderruns.store(0, std::memory_order_relaxed);
            mOverruns.store(0, std::memory_order_relaxed);
        }
        mLastPushNs.store(0, std::memory_order_relaxed);
        mActive.store(true, std::memory_order_relaxed);
        mEpoch.fetch_add(1, std::memory_order_release);
    }

    /** The mic stopped (set paused or closed): pull() returns zeros, push() ignores input. */
    void end() { mActive.store(false, std::memory_order_release); }

    // --- Producer ---

    void push(const int16_t* samples, size_t count, int64_t nowNs) {
        if (!samples || count == 0 || !mActive.load(std::memory_order_acquire)) return;
        const uint64_t write = mWriteIndex.load(std::memory_order_relaxed);
        const uint64_t read = mReadIndex.load(std::memory_order_acquire);
        if (count > kCapacity - (write - read)) {
            mOverruns.fetch_add(1, std::memory_order_relaxed);
            return;
        }
        for (size_t i = 0; i < count; ++i) mBuffer[(write + i) & kMask] = samples[i] * (1.0f / 32768.0f);
        mLastPushNs.store(nowNs, std::memory_order_relaxed);
        mWriteIndex.store(write + count, std::memory_order_release);
    }

    // --- Consumer (capture thread) ---

    void pull(float* out, size_t count, int64_t nowNs) {
        if (count == 0) return;
        const uint32_t epoch = mEpoch.load(std::memory_order_acquire);
        if (epoch != mSeenEpoch) restart(epoch);
        if (!mActive.load(std::memory_order_acquire) || mNominal <= 0.0) {
            std::fill(out, out + count, 0.0f);
            return;
        }
        const uint64_t write = mWriteIndex.load(std::memory_order_acquire);
        const int64_t lastPush = mLastPushNs.load(std::memory_order_relaxed);
        uint64_t read = mReadIndex.load(std::memory_order_relaxed);
        const double sinceLastPush = lastPush > 0
            ? std::clamp(static_cast<double>(nowNs - lastPush) * 1e-9, 0.0, 0.1) : 0.0;
        const double target = kTargetSeconds * mMicRate;
        double fill = static_cast<double>(write - read) + sinceLastPush * mMicRate;
        if (mPriming || fill - target > kResyncSeconds * mMicRate) {
            if (static_cast<double>(write - read) < target) {
                std::fill(out, out + count, 0.0f);
                return;
            }
            if (!mPriming) mOverruns.fetch_add(1, std::memory_order_relaxed);
            const uint64_t excess = std::min<uint64_t>(write - read, static_cast<uint64_t>(fill - target));
            read += excess;
            fill -= static_cast<double>(excess);
            if (mPriming) {
                std::fill(mHistory, mHistory + 4, 0.0f);
                mPhase = 1.0;
                mPriming = false;
            }
            mFiltered = 0.0;
        }

        const double dt = static_cast<double>(count) / mOutputRate;
        mFiltered += ((fill - target) / mMicRate - mFiltered) * std::min(1.0, dt / kFilterSeconds);
        mIntegral = std::clamp(mIntegral + mFiltered * dt, -kMaxIntegral, kMaxIntegral);
        const double correction = std::clamp(kKp * mFiltered + kKi * mIntegral, -kMaxCorrection, kMaxCorrection);
        mPpm.store(static_cast<float>(correction * 1e6), std::memory_order_relaxed);
        const double ratio = mNominal * (1.0 + correction);

        const uint64_t available = write - read;
        uint64_t used = 0;
        for (size_t i = 0; i < count; ++i) {
            while (mPhase >= 1.0) {
                if (used == available) {
                    // The mic fell behind: zeros, then start over at the target delay.
                    std::fill(out + i, out + count, 0.0f);
                    mUnderruns.fetch_add(1, std::memory_order_relaxed);
                    mPriming = true;
                    mReadIndex.store(read + used, std::memory_order_release);
                    return;
                }
                mHistory[0] = mHistory[1];
                mHistory[1] = mHistory[2];
                mHistory[2] = mHistory[3];
                mHistory[3] = mBuffer[(read + used++) & kMask];
                mPhase -= 1.0;
            }
            out[i] = cubic(static_cast<float>(mPhase));
            mPhase += ratio;
        }
        mLastPosition = static_cast<double>(read + used) - 3.0 + (mPhase - ratio);
        mReadIndex.store(read + used, std::memory_order_release);
    }

    // --- Diagnostics (any thread) ---

    uint64_t underruns() const { return mUnderruns.load(std::memory_order_relaxed); }
    uint64_t overruns() const { return mOverruns.load(std::memory_order_relaxed); }
    float ppm() const { return mPpm.load(std::memory_order_relaxed); }
    bool active() const { return mActive.load(std::memory_order_relaxed); }
    /** Consumer thread (tests): input sample index of the last sample pull() returned. */
    double lastPosition() const { return mLastPosition; }

private:
    static constexpr uint64_t kMask = kCapacity - 1;
    static constexpr double kKp = 2.0 / kLoopSeconds;
    static constexpr double kKi = 1.0 / (kLoopSeconds * kLoopSeconds);
    static constexpr double kMaxIntegral = kMaxCorrection / kKi;

    void restart(uint32_t epoch) {
        mSeenEpoch = epoch;
        const int micRate = mPendingMicRate.load(std::memory_order_relaxed);
        const int outputRate = mPendingOutputRate.load(std::memory_order_relaxed);
        mMicRate = micRate;
        mOutputRate = outputRate;
        mNominal = micRate > 0 && outputRate > 0 ? static_cast<double>(micRate) / outputRate : 0.0;
        if (mForgetClock.exchange(false, std::memory_order_relaxed)) mIntegral = 0.0;
        mFiltered = 0.0;
        mPriming = true;
        // Whatever is queued predates this start.
        mReadIndex.store(mWriteIndex.load(std::memory_order_acquire), std::memory_order_release);
    }

    /** 4-point cubic (Catmull-Rom) between mHistory[1] and mHistory[2]. */
    float cubic(float t) const {
        const float* y = mHistory;
        const float c1 = 0.5f * (y[2] - y[0]);
        const float c2 = y[0] - 2.5f * y[1] + 2.0f * y[2] - 0.5f * y[3];
        const float c3 = 0.5f * (y[3] - y[0]) + 1.5f * (y[1] - y[2]);
        return ((c3 * t + c2) * t + c1) * t + y[1];
    }

    std::unique_ptr<float[]> mBuffer;
    std::atomic<uint64_t> mWriteIndex{0};
    std::atomic<uint64_t> mReadIndex{0};
    std::atomic<int64_t> mLastPushNs{0};
    std::atomic<int> mPendingMicRate{0};
    std::atomic<int> mPendingOutputRate{0};
    std::atomic<bool> mActive{false};
    std::atomic<bool> mForgetClock{false};
    std::atomic<uint32_t> mEpoch{0};
    std::atomic<uint64_t> mUnderruns{0};
    std::atomic<uint64_t> mOverruns{0};
    std::atomic<float> mPpm{0.0f};

    // Capture thread only.
    uint32_t mSeenEpoch = 0;
    double mMicRate = 0.0;
    double mOutputRate = 1.0;
    double mNominal = 0.0;
    double mPhase = 1.0;
    double mFiltered = 0.0;
    double mIntegral = 0.0;
    double mLastPosition = 0.0;
    bool mPriming = true;
    float mHistory[4] = {0.0f, 0.0f, 0.0f, 0.0f};
};

} // namespace djmrec
