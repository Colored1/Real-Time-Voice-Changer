#pragma once
#include <atomic>
#include <vector>
#include "Filters.h"
#include "Params.h"
#include "PsolaShifter.h"

namespace vc {

// Mic -> Gate -> Pitch/Formant -> EQ -> Compressor -> FX -> Limiter
//
// Thread safety: setParams() may be called from any thread while process()
// runs on the audio thread (lock free hot swap). Changes are smoothed.
class VoiceChain {
public:
    VoiceChain();
    void prepare(float sampleRate);          // not thread safe, call while stopped
    void setParams(const Params& p);         // any thread
    void process(float* buffer, int frames);  // audio thread, in place
    int latencySamples() const { return latency_.load(); }
    float detectedF0() const { return f0_.load(); }

private:
    static constexpr int kBlock = 64;
    void updateBlock();

    std::atomic<float> target_[kParamCount];
    Params current_{};
    float sr_ = 48000, wet_ = 0, wetStep_ = 0, ringPhase_ = 0;
    bool shift_ = false;

    NoiseGate gate_;
    Biquad hpf_, low_, mid_, presence_, high_, lpf_;
    PsolaShifter shifter_;
    Compressor comp_;
    Reverb reverb_;
    Limiter limiter_;
    std::atomic<int> latency_{0};
    std::atomic<float> f0_{0};
};

}  // namespace vc
