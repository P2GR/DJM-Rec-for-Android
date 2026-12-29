// Host check of MusicRemover: a pretend booth, in which the mic hears the set through a room together with a voice.
// Run: g++ -std=c++17 -O3 -ffast-math -I app/src/main/cpp app/src/test/cpp/MusicRemoverTest.cpp -o music_test && ./music_test
#include "MusicRemover.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <random>
#include <vector>

using djmrec::MusicRemover;
using Samples = std::vector<float>;

namespace {

int failures = 0;

void check(bool ok, const char* what, double value) {
    std::printf("%s %s: %.1f dB\n", ok ? "ok  " : "FAIL", what, value);
    if (!ok) ++failures;
}

/** Level of the middle half, where a window counts most, in dB. */
double level(const Samples& samples) {
    double sum = 0.0;
    for (size_t i = samples.size() / 4; i < samples.size() * 3 / 4; ++i) sum += static_cast<double>(samples[i]) * samples[i];
    return 10.0 * std::log10(sum / (samples.size() / 2) + 1e-20);
}

float peak(const Samples& samples) {
    float most = 0.0f;
    for (const float sample : samples) most = std::max(most, std::fabs(sample));
    return most;
}

struct Booth {
    explicit Booth(int sampleRate, bool mono = false) : rate(sampleRate), frames(MusicRemover::windowFrames(sampleRate)) {
        std::mt19937 random(7);
        std::normal_distribution<float> noise(0.0f, 0.1f);
        left.resize(frames);
        right.resize(frames);
        voice.resize(frames);
        music.resize(frames);
        for (int i = 0; i < frames; ++i) {
            // Bass-heavy like music, and partly the same on both sides.
            const float middle = noise(random);
            left[i] = middle + noise(random) + (i > 0 ? 0.8f * left[i - 1] : 0.0f);
            right[i] = mono ? left[i] : middle + noise(random) + (i > 0 ? 0.8f * right[i - 1] : 0.0f);
            // Half a second on, half a second off.
            voice[i] = (i / (rate / 2)) % 2 == 0 ? noise(random) : 0.0f;
        }
        // Direct sound after 20 ms, as process() expects, and 0.2 s of sparse echoes that die away.
        for (int tap = rate / 50; tap < rate / 5; tap += 1 + static_cast<int>(random() % 60)) {
            const float decay = std::exp(-9.0f * (tap - rate / 50) / (0.3f * rate));
            const float l = decay * noise(random) * 3.0f, r = decay * noise(random) * 3.0f;
            for (int i = tap; i < frames; ++i) music[i] += l * left[i - tap] + r * right[i - tap];
        }
        const float loudest = peak(music);
        for (float& sample : music) sample *= 0.4f / loudest;
    }

    Samples heard(float voiceGain) const {
        Samples mic = music;
        for (int i = 0; i < frames; ++i) mic[i] += voiceGain * voice[i];
        return mic;
    }

    int rate, frames;
    Samples left, right, voice, music;
};

Samples cleaned(const Booth& booth, const Samples& left, const Samples& right, Samples mic) {
    MusicRemover(booth.rate).process(left, right, mic);
    return mic;
}

/** @p signal @p frames later, or earlier when negative. */
Samples moved(const Samples& signal, int frames) {
    Samples out(signal.size(), 0.0f);
    for (int i = 0; i < static_cast<int>(out.size()); ++i) {
        if (i - frames >= 0 && i - frames < static_cast<int>(out.size())) out[i] = signal[i - frames];
    }
    return out;
}

/** What is left next to the voice, against the voice itself: the lift does not count. */
double traces(const Booth& booth, const Samples& out) {
    double match = 0.0, own = 0.0;
    for (int i = booth.frames / 4; i < booth.frames * 3 / 4; ++i) {
        const double fade = std::pow(std::sin(3.14159265358979 * (i + 0.5) / booth.frames), 2);
        match += out[i] * fade * booth.voice[i];
        own += fade * fade * booth.voice[i] * booth.voice[i];
    }
    Samples rest = out, voice = booth.voice;
    for (int i = 0; i < booth.frames; ++i) {
        const double fade = std::pow(std::sin(3.14159265358979 * (i + 0.5) / booth.frames), 2);
        voice[i] = static_cast<float>(voice[i] * fade * match / own);
        rest[i] -= voice[i];
    }
    return level(rest) - level(voice);
}

} // namespace

int main() {
    const Booth booth(48000);
    // The voice lies 15 dB under the music.
    const float voiceGain = static_cast<float>(std::pow(10.0, (level(booth.music) - level(booth.voice) - 15.0) / 20.0));
    const Samples mic = booth.heard(voiceGain);
    const int millis = booth.rate / 1000;

    double left = traces(booth, cleaned(booth, booth.left, booth.right, mic));
    check(left < -10.0, "music left against a voice that was 15 dB under it", left);
    for (int off : {-15, 15}) {
        left = traces(booth, cleaned(booth, moved(booth.left, off * millis), moved(booth.right, off * millis), mic));
        check(left < -8.0, off < 0 ? "the same, lined up 15 ms early" : "the same, lined up 15 ms late", left);
    }

    // The mic's clock runs 20 ppm fast, 10 samples over the window, or 250 while it settles at the start of a recording.
    for (double slide : {20e-6, 250e-6}) {
        Samples slid(mic.size());
        for (int i = 0; i < booth.frames; ++i) {
            const double at = std::max(0.0, i - slide * i);
            const int whole = static_cast<int>(at);
            const float part = static_cast<float>(at - whole);
            slid[i] = whole + 1 < booth.frames ? booth.music[whole] * (1.0f - part) + booth.music[whole + 1] * part : 0.0f;
        }
        left = level(cleaned(booth, booth.left, booth.right, slid)) - level(slid);
        check(left < -10.0, slide < 1e-4 ? "music left with a mic clock that slides" : "the same, while it settles", left); // up to 12 dB of lift included
    }

    // A clap over quiet music would clip when lifted by the full 12 dB.
    Samples clap = booth.music;
    for (int i = 0; i < 200; ++i) clap[booth.frames / 2 + i] += i % 2 == 0 ? 0.55f : -0.55f;
    left = 20.0 * std::log10(peak(cleaned(booth, booth.left, booth.right, clap)));
    check(left > -3.0 && left < 0.01, "a clap stays within full scale", left);

    // Another app had the mic for half a second: the set must not come out there instead.
    Samples dropout = mic;
    const int gap = booth.frames / 2;
    std::fill_n(dropout.begin() + gap, booth.rate / 2, 0.0f);
    dropout = cleaned(booth, booth.left, booth.right, dropout);
    left = level(Samples(dropout.begin() + gap, dropout.begin() + gap + booth.rate / 2));
    check(left < -190.0, "silent where the mic was off", left);

    const Samples silence(mic.size(), 0.0f);
    const Booth mono(48000, true);
    left = traces(mono, cleaned(mono, mono.left, mono.right, mono.heard(voiceGain)));
    check(left < -8.0, "a mono set", left);
    left = level(cleaned(booth, silence, silence, mic)) - level(mic);
    check(std::fabs(left) < 3.0, "a silent set leaves the mic alone", left);
    left = level(cleaned(booth, booth.left, booth.right, silence));
    check(left < -190.0, "a silent mic stays silent", left);

    std::printf(failures == 0 ? "all ok\n" : "%d failed\n", failures);
    return failures == 0 ? 0 : 1;
}
