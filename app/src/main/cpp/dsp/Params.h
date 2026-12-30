#pragma once
#include <array>

namespace vc {

// Index of every DSP parameter. The Kotlin side (Param.kt) uses the same order.
enum ParamId {
    kPitchSemitones = 0,  // -12 .. +12
    kFormantRatio,        // 0.75 .. 1.40
    kGateDb,              // -80 (off) .. -20
    kNoiseReduction,      // 0 .. 1
    kHighPassHz,          // 20 .. 600
    kLowShelfDb,          // 200 Hz
    kMidDb,               // 500 Hz peak (boxiness / body)
    kPresenceDb,          // 3 kHz peak
    kHighShelfDb,         // 7 kHz
    kLowPassHz,           // 2000 .. 20000
    kCompThresholdDb,     // -40 .. 0
    kCompRatio,           // 1 .. 8
    kMakeupDb,            // 0 .. 12
    kReverbMix,           // 0 .. 0.6
    kReverbSize,          // 0 .. 1
    kRobot,               // 0 or 1: fixed monotone pitch
    kDrive,               // 0 .. 1: radio style saturation
    kParamCount
};

using Params = std::array<float, kParamCount>;

struct ParamRange { float min, max, def; };

inline constexpr ParamRange kRanges[kParamCount] = {
    {-12.f, 12.f, 0.f}, {0.75f, 1.40f, 1.f}, {-80.f, -20.f, -60.f}, {0.f, 1.f, 0.3f},
    {20.f, 600.f, 60.f}, {-12.f, 12.f, 0.f}, {-12.f, 12.f, 0.f}, {-12.f, 12.f, 0.f},
    {-12.f, 12.f, 0.f}, {2000.f, 20000.f, 20000.f}, {-40.f, 0.f, -12.f}, {1.f, 8.f, 2.f},
    {0.f, 12.f, 0.f}, {0.f, 0.6f, 0.f}, {0.f, 1.f, 0.5f}, {0.f, 1.f, 0.f}, {0.f, 1.f, 0.f},
};

inline float clampParam(int id, float v) {
    const ParamRange& r = kRanges[id];
    if (!(v == v)) return r.def;  // NaN
    return v < r.min ? r.min : (v > r.max ? r.max : v);
}

}  // namespace vc
