package com.capji.voicechanger.inject;

interface IInjectService {
    // Reserved transaction code that Shizuku calls to stop the process.
    void destroy() = 16777114;
    // Returns an empty string on success, otherwise the reason.
    String start(in float[] params) = 1;
    void stop() = 2;
    void setParams(in float[] params) = 3;
    // [latencyMs, f0, waveform...]
    float[] meter() = 4;
}
