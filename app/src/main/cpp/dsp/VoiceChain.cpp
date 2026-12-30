#include "VoiceChain.h"

namespace vc {

VoiceChain::VoiceChain() {
    for (int i = 0; i < kParamCount; ++i) target_[i].store(kRanges[i].def);
    prepare(48000.f);
}

void VoiceChain::prepare(float sampleRate) {
    sr_ = sampleRate;
    for (int i = 0; i < kParamCount; ++i) current_[i] = target_[i].load();
    gate_ = NoiseGate();
    gate_.prepare(sr_);
    hpf_ = low_ = mid_ = presence_ = high_ = lpf_ = Biquad();
    shifter_.prepare(sr_);
    comp_ = Compressor();
    comp_.prepare(sr_);
    reverb_.prepare(sr_);
    limiter_.prepare(sr_);
    wetStep_ = 1.f / (0.04f * sr_);  // 40 ms crossfade
    updateBlock();
    wet_ = shift_ ? 1.f : 0.f;
}

void VoiceChain::setParams(const Params& p) {
    for (int i = 0; i < kParamCount; ++i) target_[i].store(clampParam(i, p[i]), std::memory_order_relaxed);
}

void VoiceChain::updateBlock() {
    for (int i = 0; i < kParamCount; ++i) {
        const float t = target_[i].load(std::memory_order_relaxed);
        current_[i] += 0.12f * (t - current_[i]);
        if (std::fabs(t - current_[i]) < 1e-3f) current_[i] = t;
    }
    const Params& c = current_;
    gate_.set(c[kGateDb], c[kNoiseReduction]);
    hpf_.highPass(sr_, c[kHighPassHz]);
    low_.lowShelf(sr_, 200.f, c[kLowShelfDb]);
    mid_.peak(sr_, 500.f, 1.0f, c[kMidDb]);
    presence_.peak(sr_, 3000.f, 0.9f, c[kPresenceDb]);
    high_.highShelf(sr_, 7000.f, c[kHighShelfDb]);
    lpf_.lowPass(sr_, c[kLowPassHz]);
    comp_.set(c[kCompThresholdDb], c[kCompRatio], c[kMakeupDb]);
    reverb_.set(c[kReverbMix], c[kReverbSize]);

    const bool robot = target_[kRobot].load() > 0.5f;
    shift_ = robot || std::fabs(target_[kPitchSemitones].load()) > 0.05f ||
             std::fabs(target_[kFormantRatio].load() - 1.f) > 0.005f;
    shifter_.set(std::pow(2.f, c[kPitchSemitones] / 12.f), c[kFormantRatio], robot);
    latency_.store(limiter_.latency() + (shift_ ? shifter_.latency() : 0));
}

void VoiceChain::process(float* buffer, int frames) {
    float dry[kBlock], shifted[kBlock];
    while (frames > 0) {
        const int n = std::min(frames, kBlock);
        updateBlock();
        for (int i = 0; i < n; ++i) {
            const float x = std::isfinite(buffer[i]) ? std::clamp(buffer[i], -8.f, 8.f) : 0.f;
            dry[i] = gate_.process(hpf_.process(x));
        }
        // The shifter always runs so switching voices is click free.
        shifter_.process(dry, shifted, n);
        f0_.store(shifter_.detectedF0(), std::memory_order_relaxed);
        for (int i = 0; i < n; ++i) {
            wet_ = shift_ ? std::min(1.f, wet_ + wetStep_) : std::max(0.f, wet_ - wetStep_);
            float y = dry[i] + wet_ * (shifted[i] - dry[i]);

            const float drive = current_[kDrive];
            if (drive > 0.001f) {
                const float g = 1.f + 8.f * drive;
                y = y + drive * (std::tanh(g * y) / std::tanh(g) - y);
            }
            const float robot = current_[kRobot];
            if (robot > 0.001f) {
                ringPhase_ += 2 * kPi * 55.f / sr_;
                if (ringPhase_ > 2 * kPi) ringPhase_ -= 2 * kPi;
                y *= 1.f - robot * 0.35f * (1.f - std::sin(ringPhase_));
            }
            y = low_.process(y);
            y = mid_.process(y);
            y = presence_.process(y);
            y = high_.process(y);
            y = lpf_.process(y);
            y = comp_.process(y);
            y = reverb_.process(y);
            buffer[i] = limiter_.process(y);
        }
        buffer += n;
        frames -= n;
    }
}

}  // namespace vc
