#pragma once
#include "Params.h"

namespace vc {

// Built-in voices. This table is the single source of truth: the app reads it
// through JNI and the host tests run exactly the same values.
// Order: pitch, formant, gate, nr, hpf, low, mid, presence, high, lpf,
//        compThr, ratio, makeup, revMix, revSize, robot, drive
inline constexpr int kPresetCount = 10;

inline constexpr Params kPresets[kPresetCount] = {
    // 0 original
    {0.f, 1.00f, -80.f, 0.0f, 20.f, 0.f, 0.f, 0.f, 0.f, 20000.f, 0.f, 1.f, 0.f, 0.f, 0.5f, 0.f, 0.f},
    // 1 soft female
    {4.5f, 1.13f, -55.f, 0.35f, 110.f, -2.f, -1.5f, 1.5f, 1.5f, 15000.f, -18.f, 2.f, 2.f, 0.04f, 0.3f, 0.f, 0.f},
    // 2 young girl
    {6.0f, 1.19f, -55.f, 0.35f, 160.f, -4.f, -2.f, 2.f, 2.f, 16000.f, -18.f, 2.f, 2.f, 0.f, 0.5f, 0.f, 0.f},
    // 3 young male
    {-1.0f, 0.97f, -55.f, 0.3f, 70.f, 3.f, 1.f, 0.5f, -1.f, 16000.f, -18.f, 2.2f, 2.f, 0.f, 0.5f, 0.f, 0.f},
    // 4 deep bass male
    {-4.5f, 0.85f, -52.f, 0.35f, 45.f, 5.f, -1.5f, 1.5f, -2.f, 14000.f, -22.f, 3.5f, 5.f, 0.03f, 0.3f, 0.f, 0.f},
    // 5 kid
    {7.5f, 1.28f, -55.f, 0.35f, 180.f, -4.f, 0.f, -1.f, -2.f, 11000.f, -18.f, 2.2f, 2.f, 0.f, 0.5f, 0.f, 0.f},
    // 6 studio broadcast (pitch and formant untouched)
    {0.f, 1.00f, -48.f, 0.7f, 80.f, 2.f, -3.f, 3.f, 2.5f, 18000.f, -20.f, 3.f, 5.f, 0.f, 0.5f, 0.f, 0.f},
    // 7 robot
    {0.f, 1.00f, -50.f, 0.4f, 120.f, 0.f, 1.f, 3.f, 1.f, 9000.f, -18.f, 3.f, 3.f, 0.08f, 0.2f, 1.f, 0.15f},
    // 8 hall echo
    {0.f, 1.00f, -55.f, 0.3f, 90.f, 0.f, -1.f, 1.f, 0.f, 16000.f, -16.f, 2.f, 1.f, 0.38f, 0.85f, 0.f, 0.f},
    // 9 radio
    {0.f, 1.00f, -48.f, 0.4f, 400.f, -6.f, 3.f, 5.f, -8.f, 3200.f, -22.f, 5.f, 6.f, 0.f, 0.5f, 0.f, 0.55f},
};

}  // namespace vc
