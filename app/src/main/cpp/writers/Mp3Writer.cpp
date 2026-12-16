#include "writers/Mp3Writer.h"

#include <android/log.h>
#include <unistd.h>

#include <algorithm>
#include <cerrno>

#include <lame.h>

#define TAG "Mp3Writer"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace djmrec {

namespace {
constexpr int kChunkFrames = 4096;
// LAME's documented worst case for one encode call: 1.25 * samples + 7200 bytes.
constexpr size_t kOutBytes = kChunkFrames * 5 / 4 + 7200;
} // namespace

int Mp3Writer::encoderRateFor(int captureRate) {
    if (captureRate >= 32000 && captureRate <= 48000) return captureRate;
    return captureRate % 11025 == 0 ? 44100 : 48000;
}

Mp3Writer::~Mp3Writer() {
    close();
}

bool Mp3Writer::open(const std::string& path, const AudioFormatInfo& format) {
    FILE* file = std::fopen(path.c_str(), "wb");
    if (file == nullptr) return false;
    return begin(format, file);
}

bool Mp3Writer::openFd(int fd, const AudioFormatInfo& format) {
    // The engine's fd owner closes its own copy right after handing it over, so keep ours.
    const int owned = ::dup(fd);
    if (owned < 0) return false;
    FILE* file = ::fdopen(owned, "wb");
    if (file == nullptr) {
        ::close(owned);
        return false;
    }
    return begin(format, file);
}

bool Mp3Writer::begin(const AudioFormatInfo& format, FILE* file) {
    lame_t lame = nullptr;
    if (format.sampleRate > 0 && (format.channelCount == 1 || format.channelCount == 2)) {
        lame = lame_init();
    }
    if (lame != nullptr) {
        lame_set_num_channels(lame, format.channelCount);
        lame_set_in_samplerate(lame, format.sampleRate);
        lame_set_out_samplerate(lame, encoderRateFor(format.sampleRate));
        lame_set_mode(lame, format.channelCount == 2 ? JOINT_STEREO : MONO);
        lame_set_VBR(lame, vbr_off);
        lame_set_brate(lame, 320);
        lame_set_quality(lame, 2); // LAME's recommended high-quality setting
        lame_set_bWriteVbrTag(lame, 0); // CBR: players compute the length; no seek-back needed
        if (lame_init_params(lame) < 0) {
            lame_close(lame);
            lame = nullptr;
        }
    }
    if (lame == nullptr) {
        LOGE("MP3: unsupported capture format %d Hz / %d ch", format.sampleRate, format.channelCount);
        std::fclose(file);
        return false;
    }
    mFile = file;
    mLame = lame;
    mChannels = format.channelCount;
    mOut.resize(kOutBytes);
    mBytesWritten = 0;
    return true;
}

bool Mp3Writer::writeEncoded(int bytes) {
    if (bytes < 0) {
        LOGE("LAME encode failed: %d", bytes);
        return false;
    }
    if (bytes > 0 && std::fwrite(mOut.data(), 1, static_cast<size_t>(bytes), mFile) != static_cast<size_t>(bytes)) {
        return false;
    }
    mBytesWritten += static_cast<uint64_t>(bytes);
    return true;
}

bool Mp3Writer::writeFrames(const int32_t* interleaved, size_t frameCount) {
    if (mFile == nullptr || mLame == nullptr || interleaved == nullptr) return false;
    // LAME's int API takes full-range 32-bit samples: exactly the engine's left-justified PCM.
    for (size_t offset = 0; offset < frameCount; offset += kChunkFrames) {
        const int frames = static_cast<int>(std::min<size_t>(kChunkFrames, frameCount - offset));
        const int32_t* pcm = interleaved + offset * mChannels;
        const int bytes = mChannels == 2
            ? lame_encode_buffer_interleaved_int(mLame, pcm, frames, mOut.data(), static_cast<int>(mOut.size()))
            : lame_encode_buffer_int(mLame, pcm, pcm, frames, mOut.data(), static_cast<int>(mOut.size()));
        if (!writeEncoded(bytes)) return false;
    }
    return true;
}

bool Mp3Writer::close() {
    if (mFile == nullptr) return true; // never opened or already closed
    bool ok = true;
    if (mLame != nullptr) {
        ok = writeEncoded(lame_encode_flush(mLame, mOut.data(), static_cast<int>(mOut.size())));
        lame_close(mLame);
        mLame = nullptr;
    }
    ok = std::fflush(mFile) == 0 && ok;
    ok = std::fclose(mFile) == 0 && ok;
    mFile = nullptr;
    return ok;
}

bool Mp3Writer::checkpoint() {
    if (mFile == nullptr) return false;
    if (std::fflush(mFile) != 0) return false;
    // fsync keeps crash recovery meaningful; tolerate fds where the provider refuses it.
    return ::fsync(::fileno(mFile)) == 0 || errno == EINVAL;
}

} // namespace djmrec
