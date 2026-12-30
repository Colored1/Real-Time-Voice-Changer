#include "PsolaShifter.h"
#include "Filters.h"

namespace vc {

void PsolaShifter::prepare(float sampleRate) {
    sr = sampleRate;
    minPeriod = static_cast<int>(sr / 500.f);
    maxPeriod = static_cast<int>(sr / 80.f);
    unvoicedPeriod = static_cast<int>(sr * 0.005f);
    hop = static_cast<int>(sr * 0.0053f);
    delay = maxPeriod * 17 / 6;  // ~35 ms
    in_.assign(kRing, 0.f);
    acc_.assign(kRing, 0.f);
    wsum_.assign(kRing, 0.f);
    dec_.assign(static_cast<size_t>(maxPeriod * 5 / (2 * kDecim) + 2), 0.f);
    diff_.assign(static_cast<size_t>(maxPeriod / kDecim + 2), 0.f);
    written = outPos = lastMark = 0;
    nextAnalysis = hop;
    markCount = 0;
    synth = 0;
    voiced = false;
    period = unvoicedPeriod;
}

void PsolaShifter::set(float pitchRatio, float formantRatio, bool robotMode) {
    pitch = std::clamp(pitchRatio, 0.5f, 2.f);
    formant = std::clamp(formantRatio, 0.75f, 1.4f);
    robot = robotMode;
}

// YIN on a 4x decimated copy, then refined at full rate.
void PsolaShifter::analyse() {
    const int maxTau = maxPeriod / kDecim;
    const int minTau = std::max(2, minPeriod / kDecim);
    const int win = maxTau * 3 / 2;
    const int len = win + maxTau;
    const int64_t start = written - static_cast<int64_t>(len) * kDecim;
    float energy = 0;
    for (int i = 0; i < len; ++i) {
        float s = 0;
        for (int k = 0; k < kDecim; ++k) s += input(start + i * kDecim + k);
        dec_[i] = s / kDecim;
        energy += dec_[i] * dec_[i];
    }
    if (energy / len < 1e-6f) { voiced = false; period = unvoicedPeriod; return; }

    float running = 0;
    int best = 0;
    float bestVal = 1e9f;
    diff_[0] = 1;
    for (int tau = 1; tau <= maxTau; ++tau) {
        float d = 0;
        for (int i = 0; i < win; ++i) {
            const float e = dec_[len - win + i] - dec_[len - win + i - tau];
            d += e * e;
        }
        running += d;
        diff_[tau] = running > 0 ? d * tau / running : 1.f;
    }
    for (int tau = minTau; tau < maxTau; ++tau) {
        if (diff_[tau] < 0.18f) {
            while (tau + 1 < maxTau && diff_[tau + 1] < diff_[tau]) ++tau;
            best = tau;
            bestVal = diff_[tau];
            break;
        }
    }
    if (best == 0) {
        for (int tau = minTau; tau < maxTau; ++tau)
            if (diff_[tau] < bestVal) { bestVal = diff_[tau]; best = tau; }
        if (bestVal > 0.35f) { voiced = false; period = unvoicedPeriod; return; }
    }

    const int coarse = best * kDecim;
    const int w = std::min(maxPeriod, std::max(coarse * 2, 256));
    float bestErr = 1e30f;
    int refined = coarse;
    for (int tau = std::max(minPeriod, coarse - kDecim); tau <= std::min(maxPeriod, coarse + kDecim); ++tau) {
        float d = 0;
        for (int i = 1; i <= w; ++i) {
            const float e = input(written - i) - input(written - i - tau);
            d += e * e;
        }
        if (d < bestErr) { bestErr = d; refined = tau; }
    }
    period = std::clamp(refined, minPeriod, maxPeriod);
    voiced = true;
}

// Place the next analysis mark one period after the previous one, aligned by
// cross-correlation so every grain starts at the same point of the cycle.
void PsolaShifter::addMark() {
    const int p = voiced ? period : unvoicedPeriod;
    int64_t pos = lastMark + p;
    if (voiced) {
        const int search = p / 8;
        const int half = p / 2;
        float best = -1e30f;
        int bestOff = 0;
        for (int off = -search; off <= search; ++off) {
            float c = 0, e = 1e-9f;
            for (int i = -half; i < half; i += 2) {
                const float a = input(pos + off + i);
                c += a * input(lastMark + i);
                e += a * a;
            }
            const float score = c / std::sqrt(e);
            if (score > best) { best = score; bestOff = off; }
        }
        pos += bestOff;
    }
    lastMark = pos;
    marks[markCount % kMarks] = {pos, p, voiced};
    ++markCount;
}

void PsolaShifter::addGrain() {
    const int64_t target = static_cast<int64_t>(synth) - delay;
    Mark m = {target, unvoicedPeriod, false};
    int64_t bestDist = INT64_MAX;
    for (int i = markCount - 1; i >= 0 && i >= markCount - kMarks; --i) {
        const Mark& c = marks[i % kMarks];
        const int64_t dist = c.pos > target ? c.pos - target : target - c.pos;
        if (dist > bestDist) break;  // marks are ordered in time
        bestDist = dist;
        m = c;
    }

    const int half = static_cast<int>(static_cast<float>(m.period) / formant);
    const auto centre = static_cast<int64_t>(std::llround(synth));
    for (int k = -half; k < half; ++k) {
        const int64_t dst = centre + k;
        if (dst < outPos) continue;
        const float w = 0.5f + 0.5f * std::cos(kPi * k / half);
        const float srcF = static_cast<float>(k) * formant;
        const auto i0 = static_cast<int64_t>(std::floor(srcF));
        const float frac = srcF - static_cast<float>(i0);
        const float s = input(m.pos + i0) * (1 - frac) + input(m.pos + i0 + 1) * frac;
        acc_[dst & kMask] += w * s;
        wsum_[dst & kMask] += w;
    }

    double step = m.period;
    if (robot) step = sr / 110.0;            // constant 110 Hz pitch
    else if (m.voiced) step = m.period / pitch;
    synth += step;
}

void PsolaShifter::process(const float* in, float* out, int n) {
    // Work in small chunks so any callback size is safe for the ring buffers.
    while (n > 0) {
        const int chunk = std::min(n, 128);
        for (int i = 0; i < chunk; ++i) in_[(written + i) & kMask] = in[i];
        written += chunk;
        if (written >= nextAnalysis) {
            analyse();
            nextAnalysis = written + hop;
        }
        while (lastMark + (voiced ? period + period / 8 : unvoicedPeriod) + maxPeriod / 4 <= written) addMark();
        const double horizon = static_cast<double>(outPos + chunk) + maxPeriod / 0.75;
        while (synth < horizon && synth - delay < static_cast<double>(written)) addGrain();
        for (int i = 0; i < chunk; ++i) {
            const int64_t j = outPos & kMask;
            out[i] = acc_[j] / std::max(1.f, wsum_[j]);
            acc_[j] = 0;
            wsum_[j] = 0;
            ++outPos;
        }
        in += chunk;
        out += chunk;
        n -= chunk;
    }
}

}  // namespace vc
