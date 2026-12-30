#pragma once
#include <vector>
#include <cstdint>

namespace vc {

// Time-domain PSOLA with independent pitch and formant control.
//  * pitch  : changes the spacing between glottal-period grains
//  * formant: resamples each grain, moving the spectral envelope
// No FFT, so there is no "phasiness", and the delay is a fixed ~35 ms.
class PsolaShifter {
public:
    void prepare(float sampleRate);
    void set(float pitchRatio, float formantRatio, bool robot);
    void process(const float* in, float* out, int n);
    int latency() const { return delay; }
    float detectedF0() const { return voiced ? sr / static_cast<float>(period) : 0.f; }

private:
    struct Mark { int64_t pos; int period; bool voiced; };
    static constexpr int kRing = 1 << 14;
    static constexpr int kMask = kRing - 1;
    static constexpr int kMarks = 128;
    static constexpr int kDecim = 4;

    void analyse();
    void addMark();
    void addGrain();
    float input(int64_t i) const { return i < 0 ? 0.f : in_[i & kMask]; }

    float sr = 48000;
    int minPeriod = 96, maxPeriod = 600, unvoicedPeriod = 240, hop = 256, delay = 1700;
    float pitch = 1, formant = 1;
    bool robot = false, voiced = false;
    int period = 240;

    std::vector<float> in_, acc_, wsum_, dec_, diff_;
    Mark marks[kMarks] = {};
    int markCount = 0;
    int64_t written = 0, outPos = 0, lastMark = 0, nextAnalysis = 0;
    double synth = 0;
};

}  // namespace vc
