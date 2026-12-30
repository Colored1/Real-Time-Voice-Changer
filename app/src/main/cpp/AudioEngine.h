#pragma once
#include <oboe/Oboe.h>
#include <atomic>
#include <memory>
#include <mutex>
#include <vector>
#include "VoiceChain.h"

namespace vc {

// Full duplex Oboe engine: the output callback pulls the microphone,
// runs the DSP chain and plays the result.
class AudioEngine : public oboe::AudioStreamDataCallback, public oboe::AudioStreamErrorCallback {
public:
    static constexpr int kWaveBins = 96;

    bool start();
    void stop();
    bool restartIfNeeded();
    void setParams(const Params& p) { chain_.setParams(p); }
    void setMonitor(bool on) { monitor_ = on; }
    void setRecording(bool on);
    int readRecording(float* dst, int max);
    void waveform(float* dst) const;
    float latencyMs();
    int sampleRate() const { return sampleRate_; }
    float detectedF0() const { return chain_.detectedF0(); }

    oboe::DataCallbackResult onAudioReady(oboe::AudioStream* s, void* data, int32_t frames) override;
    void onErrorAfterClose(oboe::AudioStream* s, oboe::Result error) override;

private:
    bool openLocked();
    void closeLocked();

    std::mutex lock_;
    std::shared_ptr<oboe::AudioStream> in_, out_;
    VoiceChain chain_;
    std::vector<float> mono_ = std::vector<float>(kMaxFrames);
    static constexpr int kMaxFrames = 8192;
    static constexpr int kRecSize = 1 << 19;  // ~10 s at 48 kHz

    std::vector<float> rec_ = std::vector<float>(kRecSize);
    std::atomic<uint32_t> recWrite_{0}, recRead_{0};
    std::atomic<bool> recording_{false}, monitor_{false}, wanted_{false}, broken_{false};
    std::atomic<int> sampleRate_{48000};
    std::atomic<float> wave_[kWaveBins] = {};
    std::atomic<int> waveHead_{0};
    float wavePeak_ = 0;
    int waveCount_ = 0, warmup_ = 0;
};

}  // namespace vc
