#pragma once

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <utility>
#include <vector>

namespace djmrec {

struct Complex {
    float re, im;
};

/** FFTs of real signals whose length is a power of two, up to the length it was made for. One thread at a time. */
class RealFft {
public:
    static constexpr double kPi = 3.14159265358979323846;

    explicit RealFft(int longest) : mScratch(static_cast<size_t>(longest / 2)) {
        for (int n = 4; n <= longest; n *= 2) {
            // w^k, then w^2k, then w^3k: read in one run each, so the compiler can vectorize the passes.
            std::vector<Complex> table;
            for (int power = 1; power <= 3; ++power) {
                for (int k = 0; k < n / 4; ++k) {
                    const double angle = -2.0 * kPi * power * k / n;
                    table.push_back({static_cast<float>(std::cos(angle)), static_cast<float>(std::sin(angle))});
                }
            }
            mTables.push_back(std::move(table));
        }
    }

    /** @p n samples to n / 2 + 1 bins. */
    void forward(const float* in, Complex* out, int n) const {
        const int half = n / 2;
        transform(reinterpret_cast<const Complex*>(in), out, half, 1);
        const Complex* w = table(n);
        out[half] = {out[0].re - out[0].im, 0.0f};
        out[0] = {out[0].re + out[0].im, 0.0f};
        out[half / 2].im = -out[half / 2].im;
        for (int k = 1; k < half / 2; ++k) {
            const Complex a = out[k], b = {out[half - k].re, -out[half - k].im};
            const float re = 0.5f * (a.re - b.re), im = 0.5f * (a.im - b.im);
            const Complex even = {0.5f * (a.re + b.re), 0.5f * (a.im + b.im)};
            const Complex odd = {re * w[k].im + im * w[k].re, im * w[k].im - re * w[k].re};
            out[k] = {even.re + odd.re, even.im + odd.im};
            out[half - k] = {even.re - odd.re, odd.im - even.im};
        }
    }

    /** n / 2 + 1 bins back to @p n samples. */
    void inverse(const Complex* in, float* out, int n) {
        const int half = n / 2;
        const Complex* w = table(n);
        const float scale = 1.0f / static_cast<float>(n);
        // Conjugated on the way in and out, which turns the forward transform around.
        mScratch[0] = {scale * (in[0].re + in[half].re), -scale * (in[0].re - in[half].re)};
        mScratch[half / 2] = {2.0f * scale * in[half / 2].re, 2.0f * scale * in[half / 2].im};
        for (int k = 1; k < half / 2; ++k) {
            const Complex a = in[k], b = {in[half - k].re, -in[half - k].im};
            const float re = a.re - b.re, im = a.im - b.im;
            const Complex even = {a.re + b.re, a.im + b.im};
            const Complex odd = {re * w[k].im - im * w[k].re, re * w[k].re + im * w[k].im};
            mScratch[k] = {scale * (even.re + odd.re), -scale * (even.im + odd.im)};
            mScratch[half - k] = {scale * (even.re - odd.re), scale * (even.im - odd.im)};
        }
        transform(mScratch.data(), reinterpret_cast<Complex*>(out), half, 1);
        for (int i = 1; i < n; i += 2) out[i] = -out[i];
    }

private:
    const Complex* table(int n) const {
        int index = 0;
        while ((4 << index) < n) ++index;
        return mTables[static_cast<size_t>(index)].data();
    }

    /** Radix 4, depth first, so the work on any stretch stays within the cache. */
    void transform(const Complex* in, Complex* out, int n, int stride) const {
        if (n == 2) {
            const Complex a = in[0], b = in[stride];
            out[0] = {a.re + b.re, a.im + b.im};
            out[1] = {a.re - b.re, a.im - b.im};
            return;
        }
        const int m = n / 4;
        for (int i = 0; i < 4; ++i) {
            if (m == 1) out[i] = in[i * stride];
            else transform(in + i * stride, out + i * m, m, stride * 4);
        }
        butterflies(out, out + m, out + 2 * m, out + 3 * m, table(n), m);
    }

    static void butterflies(Complex* __restrict a, Complex* __restrict b, Complex* __restrict c, Complex* __restrict d,
                            const Complex* __restrict w, int m) {
        for (int k = 0; k < m; ++k) {
            const float br = b[k].re * w[k].re - b[k].im * w[k].im, bi = b[k].re * w[k].im + b[k].im * w[k].re;
            const float cr = c[k].re * w[k + m].re - c[k].im * w[k + m].im, ci = c[k].re * w[k + m].im + c[k].im * w[k + m].re;
            const float dr = d[k].re * w[k + 2 * m].re - d[k].im * w[k + 2 * m].im;
            const float di = d[k].re * w[k + 2 * m].im + d[k].im * w[k + 2 * m].re;
            const float s0r = a[k].re + cr, s0i = a[k].im + ci, s1r = a[k].re - cr, s1i = a[k].im - ci;
            const float s2r = br + dr, s2i = bi + di, s3r = br - dr, s3i = bi - di;
            a[k].re = s0r + s2r;
            a[k].im = s0i + s2i;
            b[k].re = s1r + s3i;
            b[k].im = s1i - s3r;
            c[k].re = s0r - s2r;
            c[k].im = s0i - s2i;
            d[k].re = s1r - s3i;
            d[k].im = s1i + s3r;
        }
    }

    std::vector<std::vector<Complex>> mTables; // for 4, 8, 16, ... points
    std::vector<Complex> mScratch;
};

/**
 * Takes the booth's music out of the phone mic and leaves what the set does not hold: voices and the
 * crowd. The mic hears the recorded set through the speakers and the room, so the filter from each
 * side of the set to the mic is worked out by least squares, and the music it predicts is subtracted.
 *
 * One window (windowFrames) at a time, each on its own, so windows can run on several threads:
 *  1. a rough look and then a rough fit of a room filter of 0.34 s, to see how far the mic's clock slides within
 *     the window: PhoneMicInput holds the delay, but in a recording's first half minute it still has to settle;
 *  2. the set is stretched by that slide and fitted again;
 *  3. a short filter, renewed every second, takes what moves in the room and the slide's bends;
 *  4. hush() turns down what then still follows the music: distortion and the longest reverb.
 * A window fades in and out, so windows that overlap by half add up to the whole mic and hide their edges,
 * where the fit has too little to go on.
 *
 * The fits run on frames under a sine taper, half overlapping: the taper's product with itself
 * shifted over by a lag is the same for the fit and for the prediction, so it cancels out. The
 * system is solved by conjugate gradients, with every matrix product done by FFT.
 */
class MusicRemover {
public:
    explicit MusicRemover(int sampleRate) : mRate(sampleRate), mTaps(longTaps(sampleRate)), mFft(4 * mTaps) {}

    /** Frames in a window: 10.2 s at 48 kHz. */
    static int windowFrames(int sampleRate) { return 30 * longTaps(sampleRate); }

    /**
     * Takes the music out of @p mic, in place. All three hold windowFrames() samples. The set (@p left, @p right)
     * lies 20 ms earlier than the mic hears it: that still finds the music when the line-up is up to 20 ms off,
     * either way, and leaves the rest of the filter for the room. What comes out stays within full scale, is
     * silent where the mic was off, and is faded in and out.
     */
    void process(std::vector<float> left, std::vector<float> right, std::vector<float>& mic) {
        std::vector<float> fade(mic.size());
        for (size_t i = 0; i < fade.size(); ++i) fade[i] = static_cast<float>(std::pow(std::sin(RealFft::kPi * (i + 0.5) / fade.size()), 2));
        const auto loudest = [&] { // the energy of the loudest 0.4 s, the block loudness meters use
            const size_t block = static_cast<size_t>(mRate) * 2 / 5;
            float most = 0.0f;
            for (size_t from = 0; from + block <= mic.size(); from += block) {
                float sum = 0.0f;
                for (size_t i = from; i < from + block; ++i) sum += fade[i] * fade[i] * mic[i] * mic[i];
                most = std::max(most, sum);
            }
            return most;
        };
        const float before = loudest();
        // Where the mic was off (before it opened, or while another app had it) the set misleads the fit. Only the
        // end of it counts: the room still echoes that when the mic is back.
        const std::vector<std::pair<size_t, size_t>> gaps = silences(mic);
        for (const auto& [from, to] : gaps) {
            const size_t until = to - std::min(to - from, static_cast<size_t>(mTaps));
            std::fill(left.begin() + from, left.begin() + until, 0.0f);
            std::fill(right.begin() + from, right.begin() + until, 0.0f);
        }
        double slide = roughSlide(left, right, mic);
        predict(stretched(left, slide), stretched(right, slide), mic, mTaps, 0, 5, 3e-4f, 0.8);
        slide += clockSlide();
        left = stretched(left, slide);
        right = stretched(right, slide);
        std::vector<float> music = predict(left, right, mic, mTaps, 0, 15, 3e-4f, 0.8);
        for (size_t i = 0; i < mic.size(); ++i) mic[i] -= music[i];
        const std::vector<float> rest = predict(left, right, mic, mTaps / 8, 24, 10, 3e-3f, 0.1);
        for (size_t i = 0; i < mic.size(); ++i) {
            mic[i] -= rest[i];
            music[i] += rest[i];
        }
        hush(music, mic);
        for (const auto& [from, to] : gaps) std::fill(mic.begin() + from, mic.begin() + to, 0.0f);
        // Little may be left without the music. Its loudest moment is made as loud as the mic's was, by at most
        // 12 dB, so a mic section keeps the volume it was given.
        const float after = loudest();
        float gain = after > 0.0f ? std::clamp(std::sqrt(before / after), 1.0f, 4.0f) : 1.0f;
        // Windows that add up never pass full scale when none of them does.
        for (const float sample : mic) gain = std::min(gain, 1.0f / std::max(1e-6f, std::fabs(sample)));
        for (size_t i = 0; i < mic.size(); ++i) mic[i] *= gain * fade[i];
    }

private:
    using Spectrum = std::vector<Complex>;

    /** A symmetric 2 x 2 matrix per frequency, left and right against each other. */
    struct Matrix {
        Spectrum ll, rr, lr;
    };

    static int longTaps(int sampleRate) { return sampleRate > 50000 ? 32768 : 16384; }

    /** The stretches, from and to, of at least 10 ms in which @p signal is exactly silent. */
    std::vector<std::pair<size_t, size_t>> silences(const std::vector<float>& signal) const {
        std::vector<std::pair<size_t, size_t>> found;
        size_t from = 0;
        for (size_t i = 0; i <= signal.size(); ++i) {
            if (i < signal.size() && signal[i] == 0.0f) continue;
            if (i - from >= static_cast<size_t>(mRate / 100)) found.emplace_back(from, i);
            from = i + 1;
        }
        return found;
    }

    /** sum += weight * conj(a) * b */
    static void accumulate(Complex* __restrict sum, const Complex* __restrict a, const Complex* __restrict b, float weight, int bins) {
        for (int k = 0; k < bins; ++k) {
            sum[k].re += weight * (a[k].re * b[k].re + a[k].im * b[k].im);
            sum[k].im += weight * (a[k].re * b[k].im - a[k].im * b[k].re);
        }
    }

    /** sum += weight * a * b */
    static void addProduct(Complex* __restrict sum, const Complex* __restrict a, const Complex* __restrict b, float weight, int bins) {
        for (int k = 0; k < bins; ++k) {
            sum[k].re += weight * (a[k].re * b[k].re - a[k].im * b[k].im);
            sum[k].im += weight * (a[k].re * b[k].im + a[k].im * b[k].re);
        }
    }

    /** Weights that level out the mic's spectrum, so bass does not decide the whole fit; zeros when it is silent. */
    static std::vector<float> levelling(const Spectrum& power, int size) {
        const int bins = static_cast<int>(power.size()), reach = size / 1024;
        double top = 0.0, sum = 0.0;
        for (const Complex& bin : power) top = std::max(top, static_cast<double>(bin.re));
        std::vector<float> weights(power.size(), 0.0f);
        if (top <= 0.0) return weights;
        int from = 0, to = 0;
        for (int k = 0; k < bins; ++k) {
            while (to < std::min(bins, k + reach + 1)) sum += power[to++].re;
            while (from < k - reach) sum -= power[from++].re;
            weights[k] = static_cast<float>(1.0 / (std::max(sum, 0.0) / (to - from) + 1e-4 * top));
        }
        return weights;
    }

    /**
     * The music in @p heard, as the set predicts it through filters of @p taps samples: one pair for the
     * whole window, or a new pair every @p fitFrames / 2 frames, faded from one to the next.
     */
    std::vector<float> predict(const std::vector<float>& left, const std::vector<float>& right, const std::vector<float>& heard,
                               int taps, int fitFrames, int iterations, float noise, double decaySeconds) {
        const int size = 4 * taps, hop = 2 * taps, bins = 2 * taps + 1;
        const int frames = static_cast<int>(heard.size()) / hop - 1;
        std::vector<float> taper(size), block(size);
        for (int i = 0; i < size; ++i) taper[i] = static_cast<float>(std::sin(RealFft::kPi * (i + 0.5) / size));
        Spectrum l(static_cast<size_t>(frames) * bins), r(l.size());
        mHeard.resize(l.size());
        mMusic.assign(l.size(), {0.0f, 0.0f});
        for (int frame = 0; frame < frames; ++frame) {
            const auto analyze = [&](const std::vector<float>& signal, Spectrum& to) {
                for (int i = 0; i < size; ++i) block[i] = signal[static_cast<size_t>(frame) * hop + i] * taper[i];
                mFft.forward(block.data(), &to[static_cast<size_t>(frame) * bins], size);
            };
            analyze(left, l);
            analyze(right, r);
            analyze(heard, mHeard);
        }

        const int step = fitFrames > 0 ? fitFrames / 2 : frames;
        for (int start = fitFrames > 0 ? -step : 0; start < frames; start += step) {
            const int from = std::max(0, start), to = fitFrames > 0 ? std::min(frames, start + fitFrames) : frames;
            const auto fade = [&](int frame) {
                const double at = fitFrames > 0 ? (frame - start + 0.5) / fitFrames : (frame + 1.0) / (frames + 1.0);
                return static_cast<float>(std::pow(std::sin(RealFft::kPi * at), 2));
            };
            Matrix set{Spectrum(bins), Spectrum(bins), Spectrum(bins)};
            Spectrum toLeft(bins), toRight(bins), power(bins);
            for (int frame = from; frame < to; ++frame) {
                const size_t at = static_cast<size_t>(frame) * bins;
                accumulate(set.ll.data(), &l[at], &l[at], fade(frame), bins);
                accumulate(set.rr.data(), &r[at], &r[at], fade(frame), bins);
                accumulate(set.lr.data(), &l[at], &r[at], fade(frame), bins);
                accumulate(toLeft.data(), &l[at], &mHeard[at], fade(frame), bins);
                accumulate(toRight.data(), &r[at], &mHeard[at], fade(frame), bins);
                accumulate(power.data(), &mHeard[at], &mHeard[at], fade(frame), bins);
            }
            const std::vector<float> weights = levelling(power, size);
            for (Spectrum* sum : {&set.ll, &set.rr, &set.lr, &toLeft, &toRight}) {
                for (int k = 0; k < bins; ++k) {
                    (*sum)[k].re *= weights[k];
                    (*sum)[k].im *= weights[k];
                }
            }
            const std::vector<float> filters = solve(set, toLeft, toRight, taps, iterations, noise, decaySeconds);
            if (filters.empty()) continue;
            std::copy_n(filters.begin(), taps, block.begin());
            std::fill(block.begin() + taps, block.end(), 0.0f);
            mFft.forward(block.data(), toLeft.data(), size);
            std::copy_n(filters.begin() + taps, taps, block.begin());
            mFft.forward(block.data(), toRight.data(), size);
            for (int frame = from; frame < to; ++frame) {
                const size_t at = static_cast<size_t>(frame) * bins;
                const float share = fitFrames > 0 ? fade(frame) : 1.0f;
                addProduct(&mMusic[at], toLeft.data(), &l[at], share, bins);
                addProduct(&mMusic[at], toRight.data(), &r[at], share, bins);
            }
        }

        std::vector<float> music(heard.size(), 0.0f);
        for (int frame = 0; frame < frames; ++frame) {
            mFft.inverse(&mMusic[static_cast<size_t>(frame) * bins], block.data(), size);
            for (int i = 0; i < size; ++i) music[static_cast<size_t>(frame) * hop + i] += block[i] * taper[i];
        }
        return music;
    }

    /** The filters (left, then right) whose prediction lies closest to what was heard; none when there is nothing to fit. */
    std::vector<float> solve(const Matrix& set, const Spectrum& toLeft, const Spectrum& toRight, int taps, int iterations,
                             float noise, double decaySeconds) {
        const int size = 4 * taps;
        std::vector<float> lags(size), residual(2 * taps);
        mFft.inverse(toLeft.data(), lags.data(), size);
        std::copy_n(lags.begin(), taps, residual.begin());
        mFft.inverse(toRight.data(), lags.data(), size);
        std::copy_n(lags.begin(), taps, residual.begin() + taps);

        // The matrix holds one value per lag, so a product with it is a convolution. Its smoothed copy is easy to invert.
        Matrix exact, inverse;
        const auto convolution = [&](const Spectrum& correlation, Spectrum& full, Spectrum& smooth) {
            mFft.inverse(correlation.data(), lags.data(), size);
            std::vector<float> ring(2 * taps, 0.0f);
            ring[0] = lags[0];
            for (int lag = 1; lag < taps; ++lag) {
                ring[lag] = lags[lag];
                ring[2 * taps - lag] = lags[size - lag];
            }
            full.resize(taps + 1);
            smooth.resize(taps + 1);
            mFft.forward(ring.data(), full.data(), 2 * taps);
            for (int lag = 1; lag < taps; ++lag) {
                const float share = 1.0f - static_cast<float>(lag) / taps;
                ring[lag] *= share;
                ring[2 * taps - lag] *= share;
            }
            mFft.forward(ring.data(), smooth.data(), 2 * taps);
            return static_cast<double>(lags[0]);
        };
        const double level = 0.5 * (convolution(set.ll, exact.ll, inverse.ll) + convolution(set.rr, exact.rr, inverse.rr));
        convolution(set.lr, exact.lr, inverse.lr);
        if (level <= 0.0) return {};

        // A room's echo dies away, so late taps are held closer to zero.
        std::vector<float> damping(taps);
        for (int i = 0; i < taps; ++i) {
            damping[i] = static_cast<float>(noise * level * std::exp(std::min(13.8 * i / (decaySeconds * mRate), 12.0)));
        }
        const double floor = 3.0 * noise * level;
        for (int k = 0; k <= taps; ++k) {
            const double ll = inverse.ll[k].re + floor, rr = inverse.rr[k].re + floor;
            const Complex lr = inverse.lr[k];
            const double scale = 1.0 / (ll * rr - static_cast<double>(lr.re) * lr.re - static_cast<double>(lr.im) * lr.im);
            inverse.ll[k] = {static_cast<float>(rr * scale), 0.0f};
            inverse.rr[k] = {static_cast<float>(ll * scale), 0.0f};
            inverse.lr[k] = {static_cast<float>(-lr.re * scale), static_cast<float>(-lr.im * scale)};
        }

        const auto dot = [](const std::vector<float>& a, const std::vector<float>& b) {
            double sum = 0.0;
            for (size_t i = 0; i < a.size(); ++i) sum += static_cast<double>(a[i]) * b[i];
            return sum;
        };
        std::vector<float> filters(2 * taps, 0.0f), better(2 * taps), product(2 * taps);
        multiply(inverse, residual, better, taps);
        std::vector<float> direction = better;
        double progress = dot(residual, better);
        for (int i = 0; i < iterations && progress > 0.0; ++i) {
            multiply(exact, direction, product, taps);
            for (int k = 0; k < taps; ++k) {
                product[k] += damping[k] * direction[k];
                product[taps + k] += damping[k] * direction[taps + k];
            }
            const double curve = dot(direction, product);
            if (!(curve > 0.0)) break;
            const float length = static_cast<float>(progress / curve);
            for (size_t k = 0; k < filters.size(); ++k) {
                filters[k] += length * direction[k];
                residual[k] -= length * product[k];
            }
            multiply(inverse, residual, better, taps);
            const double next = dot(residual, better);
            const float turn = static_cast<float>(next / progress);
            for (size_t k = 0; k < direction.size(); ++k) direction[k] = better[k] + turn * direction[k];
            progress = next;
        }
        return filters;
    }

    /** @p out = matrix * @p in, both a left and a right filter. */
    void multiply(const Matrix& matrix, const std::vector<float>& in, std::vector<float>& out, int taps) {
        std::vector<float> ring(2 * taps, 0.0f);
        Spectrum left(taps + 1), right(taps + 1), sum(taps + 1);
        std::copy_n(in.begin(), taps, ring.begin());
        mFft.forward(ring.data(), left.data(), 2 * taps);
        std::copy_n(in.begin() + taps, taps, ring.begin());
        mFft.forward(ring.data(), right.data(), 2 * taps);
        addProduct(sum.data(), matrix.ll.data(), left.data(), 1.0f, taps + 1);
        addProduct(sum.data(), matrix.lr.data(), right.data(), 1.0f, taps + 1);
        mFft.inverse(sum.data(), ring.data(), 2 * taps);
        std::copy_n(ring.begin(), taps, out.begin());
        std::fill(sum.begin(), sum.end(), Complex{0.0f, 0.0f});
        accumulate(sum.data(), matrix.lr.data(), left.data(), 1.0f, taps + 1);
        addProduct(sum.data(), matrix.rr.data(), right.data(), 1.0f, taps + 1);
        mFft.inverse(sum.data(), ring.data(), 2 * taps);
        std::copy_n(ring.begin(), taps, out.begin() + taps);
    }

    /**
     * The slide at which the mic's matches with the set line up best over the frames, in steps that clockSlide() can
     * refine. That one alone reads too little of a large slide, as its prediction then holds all delays at once.
     */
    double roughSlide(const std::vector<float>& left, const std::vector<float>& right, const std::vector<float>& heard) {
        const int size = 4 * mTaps, hop = 2 * mTaps, bins = 2 * mTaps + 1;
        const int frames = static_cast<int>(heard.size()) / hop - 1;
        std::vector<float> taper(size), block(size), matches(static_cast<size_t>(frames) * size);
        for (int i = 0; i < size; ++i) taper[i] = static_cast<float>(std::sin(RealFft::kPi * (i + 0.5) / size));
        for (int frame = 0; frame < frames; ++frame) {
            Spectrum set(bins), mic(bins), power(bins), cross(bins);
            const size_t at = static_cast<size_t>(frame) * hop;
            for (int i = 0; i < size; ++i) block[i] = taper[i] * (left[at + i] + right[at + i]);
            mFft.forward(block.data(), set.data(), size);
            for (int i = 0; i < size; ++i) block[i] = taper[i] * heard[at + i];
            mFft.forward(block.data(), mic.data(), size);
            accumulate(power.data(), mic.data(), mic.data(), 1.0f, bins);
            accumulate(cross.data(), set.data(), mic.data(), 1.0f, bins);
            const std::vector<float> weights = levelling(power, size);
            for (int k = 0; k < bins; ++k) {
                cross[k].re *= weights[k];
                cross[k].im *= weights[k];
            }
            mFft.inverse(cross.data(), &matches[static_cast<size_t>(frame) * size], size);
        }
        double best = 0.0, most = 0.0;
        for (int step = -kRoughSteps; step <= kRoughSteps; ++step) {
            const double slide = step * kRoughStep;
            double total = 0.0;
            for (int lag = 0; lag < mTaps / 4; ++lag) { // 85 ms: the first sound and the early echoes
                float sum = 0.0f;
                for (int frame = 0; frame < frames; ++frame) {
                    const int moved = lag + static_cast<int>(std::lround(slide * hop * (frame - 0.5 * (frames - 1))));
                    sum += matches[static_cast<size_t>(frame) * size + (moved + size) % size];
                }
                total += static_cast<double>(sum) * sum;
            }
            if (total > most) {
                most = total;
                best = slide;
            }
        }
        return best;
    }

    /** Samples per sample that the mic runs later and later against the last prediction, from its delay in each frame. */
    double clockSlide() {
        const int size = 4 * mTaps, bins = 2 * mTaps + 1, hop = 2 * mTaps, reach = mTaps / 800;
        const int frames = static_cast<int>(mHeard.size()) / bins;
        std::vector<double> energy(frames, 0.0);
        for (int frame = 0; frame < frames; ++frame) {
            for (int k = 0; k < bins; ++k) {
                const Complex bin = mHeard[static_cast<size_t>(frame) * bins + k];
                energy[frame] += static_cast<double>(bin.re) * bin.re + static_cast<double>(bin.im) * bin.im;
            }
        }
        const double loudest = *std::max_element(energy.begin(), energy.end());
        std::vector<std::pair<int, double>> delays;
        std::vector<float> lags(size);
        for (int frame = 0; frame < frames; ++frame) {
            if (energy[frame] <= 0.01 * loudest) continue; // before the set starts, or a pause
            const size_t at = static_cast<size_t>(frame) * bins;
            Spectrum power(bins), cross(bins);
            accumulate(power.data(), &mHeard[at], &mHeard[at], 1.0f, bins);
            accumulate(cross.data(), &mMusic[at], &mHeard[at], 1.0f, bins);
            const std::vector<float> weights = levelling(power, size);
            for (int k = 0; k < bins; ++k) {
                cross[k].re *= weights[k];
                cross[k].im *= weights[k];
            }
            mFft.inverse(cross.data(), lags.data(), size);
            const auto match = [&](int lag) { return lags[(lag + size) % size]; };
            int best = 0;
            for (int lag = -reach; lag <= reach; ++lag) if (match(lag) > match(best)) best = lag;
            const float before = match(best - 1), peak = match(best), after = match(best + 1), bend = before - 2.0f * peak + after;
            delays.emplace_back(frame * hop, best + (bend < 0.0f ? 0.5 * (before - after) / bend : 0.0));
        }
        std::vector<double> slopes;
        for (size_t i = 0; i < delays.size(); ++i) {
            for (size_t j = i + 1; j < delays.size(); ++j) {
                slopes.push_back((delays[j].second - delays[i].second) / (delays[j].first - delays[i].first));
            }
        }
        if (slopes.size() < 6) return 0.0;
        std::nth_element(slopes.begin(), slopes.begin() + slopes.size() / 2, slopes.end());
        return std::clamp(slopes[slopes.size() / 2], -kMostSlide, kMostSlide);
    }

    /** @p signal played back slower by @p slide, around its middle, with a 16-point sinc. */
    static std::vector<float> stretched(const std::vector<float>& signal, double slide) {
        constexpr int kPhases = 256, kReach = 8;
        float kernel[kPhases + 1][2 * kReach];
        for (int phase = 0; phase <= kPhases; ++phase) {
            for (int i = 0; i < 2 * kReach; ++i) {
                const double x = static_cast<double>(phase) / kPhases - (i - kReach + 1);
                const double sinc = x == 0.0 ? 1.0 : std::sin(RealFft::kPi * x) / (RealFft::kPi * x);
                kernel[phase][i] = static_cast<float>(sinc * std::pow(std::cos(RealFft::kPi * x / (2 * kReach + 2)), 2));
            }
        }
        const int frames = static_cast<int>(signal.size());
        std::vector<float> out = signal;
        for (int i = 0; i < frames; ++i) {
            const double position = i - slide * (i - 0.5 * frames);
            const int whole = static_cast<int>(std::floor(position)), first = whole - kReach + 1;
            if (first < 0 || first + 2 * kReach > frames) continue;
            const float* weights = kernel[static_cast<int>(std::lround((position - whole) * kPhases))];
            float sum = 0.0f;
            for (int k = 0; k < 2 * kReach; ++k) sum += signal[first + k] * weights[k];
            out[i] = sum;
        }
        return out;
    }

    /**
     * Turns down, per moment and frequency, what is left in @p rest where the music was strong. How much of the
     * music leaks through is measured per band, in the moments with the least else in them.
     */
    void hush(const std::vector<float>& music, std::vector<float>& rest) {
        constexpr float kFloor = 0.2f, kStrength = 2.0f, kMostLeak = 0.5f; // the floor is -14 dB
        const int size = mTaps / 8, hop = size / 4, bins = size / 2 + 1;
        const int frames = (static_cast<int>(rest.size()) - size) / hop + 1;
        std::vector<float> taper(size), block(size);
        for (int i = 0; i < size; ++i) taper[i] = static_cast<float>(std::sin(RealFft::kPi * i / size)); // the root of a Hann window
        Spectrum left(static_cast<size_t>(frames) * bins), played(bins);
        std::vector<float> leftPower(left.size()), musicPower(left.size());
        const auto row = [&](std::vector<float>& of, int frame) { return &of[static_cast<size_t>(frame) * bins]; };
        for (int frame = 0; frame < frames; ++frame) {
            const size_t at = static_cast<size_t>(frame) * hop;
            Complex* bin = &left[static_cast<size_t>(frame) * bins];
            for (int i = 0; i < size; ++i) block[i] = rest[at + i] * taper[i];
            mFft.forward(block.data(), bin, size);
            for (int i = 0; i < size; ++i) block[i] = music[at + i] * taper[i];
            mFft.forward(block.data(), played.data(), size);
            for (int k = 0; k < bins; ++k) {
                row(leftPower, frame)[k] = bin[k].re * bin[k].re + bin[k].im * bin[k].im;
                row(musicPower, frame)[k] = played[k].re * played[k].re + played[k].im * played[k].im;
            }
        }
        // Smoothed over time both ways, so nothing arrives late; the music also leaves a tail, for the reverb.
        for (std::vector<float>* power : {&leftPower, &musicPower}) {
            for (int k = 0; k < bins; ++k) row(*power, 0)[k] *= 0.35f;
            for (int frame = 1; frame < frames; ++frame) glide(row(*power, frame), row(*power, frame - 1), bins);
            for (int frame = frames - 2; frame >= 0; --frame) glide(row(*power, frame), row(*power, frame + 1), bins);
        }
        std::vector<float> tail(bins, 0.0f);
        for (int frame = 0; frame < frames; ++frame) {
            float* power = row(musicPower, frame);
            for (int k = 0; k < bins; ++k) {
                tail[k] = 0.94f * tail[k] + 0.06f * power[k];
                power[k] += 0.5f * tail[k];
            }
        }
        std::vector<float> leaks(frames);
        for (int low = 0, high = 2; low < bins; low = high, high = std::min(bins, std::max(high + 1, static_cast<int>(high * 1.24)))) {
            for (int frame = 0; frame < frames; ++frame) {
                float remains = 0.0f, was = 0.0f;
                for (int k = low; k < high; ++k) {
                    remains += row(leftPower, frame)[k];
                    was += row(musicPower, frame)[k];
                }
                leaks[frame] = was > 0.0f ? remains / was : kMostLeak;
            }
            const int quiet = frames * 15 / 100;
            std::nth_element(leaks.begin(), leaks.begin() + quiet, leaks.end());
            const float leak = kStrength * std::min(leaks[quiet], kMostLeak);
            for (int frame = 0; frame < frames; ++frame) {
                Complex* bin = &left[static_cast<size_t>(frame) * bins];
                for (int k = low; k < high; ++k) {
                    const float remains = row(leftPower, frame)[k];
                    const float gain = remains > 0.0f ? std::max(kFloor, 1.0f - leak * row(musicPower, frame)[k] / remains) : 1.0f;
                    bin[k].re *= gain;
                    bin[k].im *= gain;
                }
            }
        }
        std::fill(rest.begin(), rest.end(), 0.0f);
        for (int frame = 0; frame < frames; ++frame) {
            mFft.inverse(&left[static_cast<size_t>(frame) * bins], block.data(), size);
            for (int i = 0; i < size; ++i) rest[static_cast<size_t>(frame) * hop + i] += 0.5f * block[i] * taper[i];
        }
    }

    /** One step of the smoothing in hush(). */
    static void glide(float* __restrict power, const float* __restrict neighbour, int bins) {
        for (int k = 0; k < bins; ++k) power[k] = 0.35f * power[k] + 0.65f * neighbour[k];
    }

    static constexpr double kRoughStep = 4e-5;
    static constexpr int kRoughSteps = 10;     // up to 400 ppm; PhoneMicInput stays below that, also at the start
    static constexpr double kMostSlide = 5e-5; // what roughSlide() can leave; more is a misread

    const int mRate;
    const int mTaps;
    RealFft mFft;
    Spectrum mHeard, mMusic; // the frames of the last predict(), for clockSlide()
};

} // namespace djmrec
