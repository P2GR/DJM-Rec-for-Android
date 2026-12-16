#pragma once

#include <cstddef>
#include <cstdint>
#include <cstdio>
#include <string>
#include <vector>

#include "writers/AudioWriter.h"

// lame.h stays out of this header; forward-declare its handle.
struct lame_global_struct;

namespace djmrec {

/**
 * MPEG Layer III (MP3) writer backed by LAME: 320 kbps CBR, joint stereo, at the capture
 * rate when it is a legal MP3 rate, otherwise resampled by LAME to 44.1/48 kHz (the same
 * rate map the livestream PCM path uses). Takes the engine's left-justified int32 PCM
 * directly. Mono or stereo input.
 */
class Mp3Writer final : public AudioWriter {
public:
    Mp3Writer() = default;
    ~Mp3Writer() override;

    bool open(const std::string& path, const AudioFormatInfo& format) override;
    bool openFd(int fd, const AudioFormatInfo& format) override;
    bool writeFrames(const int32_t* interleaved, size_t frameCount) override;
    bool close() override;
    bool checkpoint() override;
    uint64_t bytesWritten() const override { return mBytesWritten; }

    /** Output rate for a capture rate: itself when MP3-legal, else 44.1 or 48 kHz. */
    static int encoderRateFor(int captureRate);

private:
    bool begin(const AudioFormatInfo& format, FILE* file);
    bool writeEncoded(int bytes);

    FILE* mFile = nullptr;
    lame_global_struct* mLame = nullptr;
    int mChannels = 2;
    std::vector<unsigned char> mOut;
    uint64_t mBytesWritten = 0;
};

} // namespace djmrec
