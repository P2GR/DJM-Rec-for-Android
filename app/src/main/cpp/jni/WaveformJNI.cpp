#include <jni.h>

#include <algorithm>
#include <new>
#include <vector>

#include "../WaveformAnalyzer.h"

// The recorder's 3-band analyzer, run offline over a decoded file for the post-set editor, so
// the editor draws the same waveform the recorder showed. Calls for a handle must not overlap.
namespace {
struct OfflineWaveform {
    explicit OfflineWaveform(int sampleRate) : analyzer(sampleRate) {}
    djmrec::WaveformAnalyzer analyzer;
    uint32_t read = 0; // bins already handed out
    std::vector<int32_t> pcm;
    std::vector<float> snapshot = std::vector<float>(djmrec::WaveformAnalyzer::kBinCount * 4);
    std::vector<float> bands;
};

OfflineWaveform* fromHandle(jlong handle) {
    return reinterpret_cast<OfflineWaveform*>(handle);
}
} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_audiopro_djmrec_editor_NativeWaveform_open(JNIEnv* /*env*/, jobject /*thiz*/, jint sampleRate) {
    return reinterpret_cast<jlong>(new (std::nothrow) OfflineWaveform(sampleRate));
}

JNIEXPORT jint JNICALL
Java_com_audiopro_djmrec_editor_NativeWaveform_framesPerBin(JNIEnv* /*env*/, jobject /*thiz*/, jlong handle) {
    OfflineWaveform* waveform = fromHandle(handle);
    return waveform ? waveform->analyzer.framesPerBin() : 0;
}

/**
 * Analyzes @p frames frames of @p channels interleaved samples (-1..1) and writes the bins they
 * complete to @p bins as low, mid, high. Returns how many, or -1 if the block does not fit.
 */
JNIEXPORT jint JNICALL
Java_com_audiopro_djmrec_editor_NativeWaveform_push(
    JNIEnv* env, jobject /*thiz*/, jlong handle, jdoubleArray samples, jint channels, jint frames,
    jfloatArray bins) {
    OfflineWaveform* waveform = fromHandle(handle);
    if (!waveform || !samples || !bins || channels < 1 || frames < 0) return -1;
    const size_t count = static_cast<size_t>(frames) * static_cast<size_t>(channels);
    if (env->GetArrayLength(samples) < static_cast<jsize>(count)) return -1;
    // Every completed bin must still be in the analyzer's snapshot and fit in [bins].
    const int capacity = std::min<int>(env->GetArrayLength(bins) / 3, djmrec::WaveformAnalyzer::kBinCount);
    if (static_cast<long long>(frames) > static_cast<long long>(capacity - 1) * waveform->analyzer.framesPerBin()) return -1;
    if (frames == 0) return 0;

    waveform->pcm.resize(count);
    auto* source = static_cast<jdouble*>(env->GetPrimitiveArrayCritical(samples, nullptr));
    if (!source) return -1;
    for (size_t i = 0; i < count; ++i) {
        waveform->pcm[i] = static_cast<int32_t>(std::clamp(source[i], -1.0, 1.0) * 2147483647.0);
    }
    env->ReleasePrimitiveArrayCritical(samples, source, JNI_ABORT);
    waveform->analyzer.pushFrames(waveform->pcm.data(), static_cast<size_t>(frames), channels, 0,
                                  std::min(channels, 2));

    uint32_t end = 0;
    waveform->analyzer.getBins(waveform->snapshot.data(), &end);
    const int added = static_cast<int>(end - waveform->read);
    waveform->read = end;
    waveform->bands.resize(static_cast<size_t>(added) * 3);
    for (int i = 0; i < added; ++i) {
        const int bin = djmrec::WaveformAnalyzer::kBinCount - added + i;
        for (int band = 0; band < 3; ++band) waveform->bands[i * 3 + band] = waveform->snapshot[bin * 4 + 1 + band];
    }
    env->SetFloatArrayRegion(bins, 0, added * 3, waveform->bands.data());
    return added;
}

JNIEXPORT void JNICALL
Java_com_audiopro_djmrec_editor_NativeWaveform_close(JNIEnv* /*env*/, jobject /*thiz*/, jlong handle) {
    delete fromHandle(handle);
}

} // extern "C"
