// Host check of PhoneMicInput's drift control: 3 h of a phone mic running +/-50 ppm against the
// mixer clock, with jittery block sizes and delivery times on both sides.
// Run: g++ -std=c++17 -O2 -I app/src/main/cpp app/src/test/cpp/PhoneMicInputTest.cpp -o mic_test && ./mic_test
#include "PhoneMicInput.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <memory>
#include <random>
#include <vector>

using djmrec::PhoneMicInput;

namespace {

struct Scenario {
    const char* name;
    double outputRate;  // mixer frames per second (the reference clock)
    int micRate;        // the rate AudioRecord reports
    double drift;       // mic's true rate is micRate * (1 + drift)
    bool jittery;       // random block sizes and delivery delays; else fixed 20 ms / 1 ms blocks
    bool pause = false; // the set (and the mic) pause for a minute after 1 h
};

bool run(const Scenario& s) {
    constexpr double kSeconds = 3 * 3600.0;
    constexpr double kSettledAfter = 600.0;
    constexpr double kPauseStart = 3600.0, kPauseEnd = 3660.0;
    std::mt19937_64 random(42);
    std::uniform_int_distribution<int> micBlock(240, 1200), usbBlock(8, 480);
    std::uniform_real_distribution<double> micDelay(0.0, 0.004), usbDelay(0.0, 0.002);

    auto mic = std::make_unique<PhoneMicInput>();
    mic->begin(s.micRate, static_cast<int>(s.outputRate), true);
    const double micTrueRate = s.micRate * (1.0 + s.drift);
    std::vector<int16_t> micSamples(2048);
    std::vector<float> out(512);

    uint64_t micProduced = 0, usbConsumed = 0, micSkipped = 0;
    bool paused = false, resumed = false;
    double nextPush = 0.0, nextPull = 0.0, lastPush = 0.0, lastPull = 0.0;
    size_t pushSize = 0, pullSize = 0;
    auto planPush = [&] {
        pushSize = s.jittery ? micBlock(random) : static_cast<size_t>(s.micRate / 50);
        const double complete = static_cast<double>(micProduced + pushSize) / micTrueRate;
        nextPush = lastPush = std::max(lastPush, complete + (s.jittery ? micDelay(random) : 0.0));
    };
    auto planPull = [&] {
        pullSize = s.jittery ? usbBlock(random) : static_cast<size_t>(s.outputRate / 1000);
        const double complete = static_cast<double>(usbConsumed + pullSize) / s.outputRate;
        nextPull = lastPull = std::max(lastPull, complete + (s.jittery ? usbDelay(random) : 0.0));
    };
    planPush();
    planPull();

    double minLag = 1e9, maxLag = -1e9;
    uint64_t underrunsAtSettle = 0, overrunsAtSettle = 0;
    bool settled = false;
    while (nextPull < kSeconds) {
        const double now = std::min(nextPush, nextPull);
        if (s.pause && !paused && now >= kPauseStart) { paused = true; mic->end(); }
        if (s.pause && paused && !resumed && now >= kPauseEnd) { resumed = true; mic->begin(s.micRate, static_cast<int>(s.outputRate), false); }
        const bool inPause = paused && !resumed;
        if (nextPush <= nextPull && inPause) {
            micProduced += pushSize; // AudioRecord is stopped: these samples are never heard
            micSkipped += pushSize;
            planPush();
        } else if (inPause) {
            usbConsumed += pullSize; // the set is paused: nothing goes into the file
            planPull();
        } else if (nextPush <= nextPull) {
            for (size_t i = 0; i < pushSize; ++i) {
                micSamples[i] = static_cast<int16_t>(8000.0 * std::sin(0.01 * static_cast<double>(micProduced + i)));
            }
            mic->push(micSamples.data(), pushSize, static_cast<int64_t>(nextPush * 1e9));
            micProduced += pushSize;
            planPush();
        } else {
            mic->pull(out.data(), pullSize, static_cast<int64_t>(nextPull * 1e9));
            usbConsumed += pullSize;
            if (!settled && nextPull >= kSettledAfter) {
                settled = true;
                underrunsAtSettle = mic->underruns();
                overrunsAtSettle = mic->overruns();
            }
            // After a resume, measure once the loop has settled again.
            if (settled && !(resumed && nextPull < kPauseEnd + kSettledAfter)) {
                // How long ago the mic heard the sample that now lands on this mixer frame.
                const double lag = static_cast<double>(usbConsumed - 1) / s.outputRate - (mic->lastPosition() + static_cast<double>(micSkipped)) / micTrueRate;
                minLag = std::min(minLag, lag);
                maxLag = std::max(maxLag, lag);
            }
            planPull();
        }
    }
    const double spreadMs = (maxLag - minLag) * 1000.0;
    const uint64_t underruns = mic->underruns() - underrunsAtSettle;
    const uint64_t overruns = mic->overruns() - overrunsAtSettle;
    const bool ok = spreadMs < 0.5 && underruns == 0 && overruns == 0 &&
        std::fabs(mic->ppm() - s.drift * 1e6) < 15.0; // instantaneous: carries the loop's noise
    std::printf("%-31s lag %.2f..%.2f ms (spread %.3f ms), %.1f ppm, underruns %llu, overruns %llu: %s\n",
                s.name, minLag * 1000.0, maxLag * 1000.0, spreadMs, mic->ppm(),
                static_cast<unsigned long long>(underruns), static_cast<unsigned long long>(overruns),
                ok ? "ok" : "FAIL");
    return ok;
}

} // namespace

int main() {
    const Scenario scenarios[] = {
        {"+50 ppm, jittery", 48000.0, 48000, 50e-6, true},
        {"-50 ppm, jittery", 48000.0, 48000, -50e-6, true},
        {"+50 ppm, fixed 20 ms / 1 ms", 48000.0, 48000, 50e-6, false},
        {"-50 ppm, 48 k mic, 44.1 k set", 44100.0, 48000, -50e-6, true},
        {"+50 ppm, jittery, paused 1 min", 48000.0, 48000, 50e-6, true, true},
    };
    bool ok = true;
    for (const auto& scenario : scenarios) ok = run(scenario) && ok;
    return ok ? 0 : 1;
}
