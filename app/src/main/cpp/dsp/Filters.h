#pragma once
#include <algorithm>
#include <cmath>
#include <vector>

namespace vc {

constexpr float kPi = 3.14159265358979f;
inline float dbToLin(float db) { return std::pow(10.f, db / 20.f); }
inline float linToDb(float x) { return 20.f * std::log10(std::max(x, 1e-9f)); }
inline float onePole(float ms, float sr) { return std::exp(-1.f / (0.001f * ms * sr)); }

// RBJ cookbook biquad, transposed direct form II.
class Biquad {
public:
    void highPass(float sr, float f, float q = 0.707f) {
        const Base b = base(sr, f, q);
        set((1 + b.c) / 2, -(1 + b.c), (1 + b.c) / 2, 1 + b.al, -2 * b.c, 1 - b.al);
    }
    void lowPass(float sr, float f, float q = 0.707f) {
        const Base b = base(sr, f, q);
        set((1 - b.c) / 2, 1 - b.c, (1 - b.c) / 2, 1 + b.al, -2 * b.c, 1 - b.al);
    }
    void peak(float sr, float f, float q, float db) {
        const Base b = base(sr, f, q);
        const float a = std::pow(10.f, db / 40.f);
        set(1 + b.al * a, -2 * b.c, 1 - b.al * a, 1 + b.al / a, -2 * b.c, 1 - b.al / a);
    }
    void lowShelf(float sr, float f, float db) { shelf(sr, f, db, 1.f); }
    void highShelf(float sr, float f, float db) { shelf(sr, f, db, -1.f); }

    float process(float x) {
        const float y = b0 * x + z1;
        z1 = b1 * x - a1 * y + z2;
        z2 = b2 * x - a2 * y;
        if (std::fabs(z1) < 1e-20f) z1 = 0;
        if (std::fabs(z2) < 1e-20f) z2 = 0;
        return y;
    }

private:
    struct Base { float c, al, s; };
    static Base base(float sr, float f, float q) {
        const float w = 2 * kPi * std::min(f, sr * 0.45f) / sr;
        return {std::cos(w), std::sin(w) / (2 * q), std::sin(w)};
    }
    void shelf(float sr, float f, float db, float dir) {
        const Base b = base(sr, f, 0.707f);
        const float a = std::pow(10.f, db / 40.f);
        const float k = 2 * std::sqrt(a) * b.al;
        const float c = b.c * dir;
        set(a * ((a + 1) - (a - 1) * c + k), dir * 2 * a * ((a - 1) - (a + 1) * c),
            a * ((a + 1) - (a - 1) * c - k), (a + 1) + (a - 1) * c + k,
            dir * -2 * ((a - 1) + (a + 1) * c), (a + 1) + (a - 1) * c - k);
    }
    void set(float nb0, float nb1, float nb2, float na0, float na1, float na2) {
        b0 = nb0 / na0; b1 = nb1 / na0; b2 = nb2 / na0; a1 = na1 / na0; a2 = na2 / na0;
    }
    float b0 = 1, b1 = 0, b2 = 0, a1 = 0, a2 = 0, z1 = 0, z2 = 0;
};

// Downward expander / gate with an adaptive noise floor estimate.
class NoiseGate {
public:
    void prepare(float sr) {
        attack = onePole(2.f, sr);
        release = onePole(120.f, sr);
        envCoeff = onePole(8.f, sr);
        holdSamples = static_cast<int>(0.15f * sr);
        floorRise = std::pow(2.f, 1.f / (3.f * sr));  // +6 dB per 3 s
    }
    void set(float thresholdDb, float reduction) {
        enabled = thresholdDb > -79.5f || reduction > 0.001f;
        threshold = thresholdDb > -79.5f ? dbToLin(thresholdDb) : 0.f;
        amount = reduction;
    }
    float process(float x) {
        // RMS level, so single noise spikes do not open the gate.
        power = x * x + envCoeff * (power - x * x);
        const float env = std::sqrt(power);
        if (settle > 0) --settle;
        // Minimum follower: falls immediately, creeps up slowly.
        noiseFloor = std::min(settle == 0 && env > 1e-5f ? env : noiseFloor, noiseFloor * floorRise);
        noiseFloor = std::clamp(noiseFloor, 1e-5f, 0.02f);
        if (!enabled) return x;
        const float open = std::max(threshold, noiseFloor * (1.f + 3.f * amount));
        if (env >= open) hold = holdSamples;
        else if (hold > 0) --hold;
        const float target = hold > 0 ? 1.f : dbToLin(-12.f - 36.f * amount);
        const float c = target > gain ? attack : release;
        gain = target + c * (gain - target);
        return x * gain;
    }

private:
    float attack = 0, release = 0, envCoeff = 0, floorRise = 1;
    float power = 0, noiseFloor = 0.001f, gain = 1, threshold = 0, amount = 0;
    int hold = 0, holdSamples = 0, settle = 2000;
    bool enabled = false;
};

class Compressor {
public:
    void prepare(float sr) { attack = onePole(5.f, sr); release = onePole(120.f, sr); }
    void set(float thresholdDb, float r, float makeupDb) {
        threshold = thresholdDb; slope = 1.f - 1.f / std::max(r, 1.f); makeup = dbToLin(makeupDb);
    }
    float process(float x) {
        const float a = std::fabs(x);
        const float c = a > env ? attack : release;
        env = a + c * (env - a);
        const float over = linToDb(env) - threshold;
        const float g = over > 0 ? dbToLin(-over * slope) : 1.f;
        return x * g * makeup;
    }

private:
    float attack = 0, release = 0, env = 0, threshold = 0, slope = 0, makeup = 1;
};

// Compact Freeverb style mono reverb.
class Reverb {
public:
    void prepare(float sr) {
        const int combTimes[4] = {1116, 1277, 1422, 1557};
        const int apTimes[2] = {556, 341};
        const float k = sr / 44100.f;
        for (int i = 0; i < 4; ++i) combs[i].buf.assign(static_cast<size_t>(combTimes[i] * k), 0.f);
        for (int i = 0; i < 2; ++i) aps[i].buf.assign(static_cast<size_t>(apTimes[i] * k), 0.f);
    }
    void set(float m, float size) { mix = m; feedback = 0.7f + 0.27f * size; }
    float process(float x) {
        float wet = 0;
        for (auto& c : combs) {
            const float y = c.buf[c.pos];
            c.store = y * 0.75f + c.store * 0.25f;
            if (std::fabs(c.store) < 1e-18f) c.store = 0;
            c.buf[c.pos] = x * 0.25f + c.store * feedback;
            c.advance();
            wet += y;
        }
        for (auto& a : aps) {
            const float y = a.buf[a.pos];
            a.buf[a.pos] = wet + y * 0.5f;
            a.advance();
            wet = y - wet;
        }
        return x * (1.f - mix * 0.5f) + wet * mix;
    }

private:
    struct Line {
        std::vector<float> buf;
        size_t pos = 0;
        float store = 0;
        void advance() { if (++pos >= buf.size()) pos = 0; }
    };
    Line combs[4], aps[2];
    float mix = 0, feedback = 0.8f;
};

// Look-ahead brick-wall limiter. |output| <= kCeiling is guaranteed.
class Limiter {
public:
    static constexpr float kCeiling = 0.97f;
    void prepare(float sr) {
        delay.assign(static_cast<size_t>(sr * 0.0015f) + 1, 0.f);
        release = onePole(60.f, sr);
        attack = std::exp(-5.f / static_cast<float>(delay.size()));
        pos = 0; gain = 1; peakHold = 0; holdCount = 0;
    }
    int latency() const { return static_cast<int>(delay.size()); }
    float process(float x) {
        if (!std::isfinite(x)) x = 0;
        const float a = std::fabs(x);
        if (a >= peakHold) { peakHold = a; holdCount = latency() + 1; }
        else if (--holdCount <= 0) { peakHold = a; holdCount = latency() + 1; }
        const float target = peakHold > kCeiling ? kCeiling / peakHold : 1.f;
        const float c = target < gain ? attack : release;
        gain = target + c * (gain - target);
        const float out = delay[pos] * gain;
        delay[pos] = x;
        if (++pos >= delay.size()) pos = 0;
        return std::clamp(out, -kCeiling, kCeiling);
    }

private:
    std::vector<float> delay;
    size_t pos = 0;
    float gain = 1, attack = 0, release = 0, peakHold = 0;
    int holdCount = 0;
};

}  // namespace vc
