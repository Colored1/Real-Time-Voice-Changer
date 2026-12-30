#include "AudioEngine.h"
#include <android/log.h>

#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "VoiceEngine", __VA_ARGS__)

namespace vc {

bool AudioEngine::start() {
    std::lock_guard<std::mutex> g(lock_);
    wanted_ = true;
    if (out_ && !broken_) return true;
    closeLocked();
    if (!openLocked()) {
        closeLocked();
        wanted_ = false;
        return false;
    }
    return true;
}

void AudioEngine::stop() {
    std::lock_guard<std::mutex> g(lock_);
    wanted_ = false;
    recording_ = false;
    closeLocked();
}

bool AudioEngine::restartIfNeeded() {
    std::lock_guard<std::mutex> g(lock_);
    if (!wanted_ || !broken_) return true;
    closeLocked();
    return openLocked();
}

bool AudioEngine::openLocked() {
    broken_ = false;
    oboe::AudioStreamBuilder out;
    out.setDirection(oboe::Direction::Output)
        ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
        ->setSharingMode(oboe::SharingMode::Exclusive)
        ->setFormat(oboe::AudioFormat::Float)
        ->setFormatConversionAllowed(true)
        ->setChannelCount(oboe::ChannelCount::Mono)
        ->setChannelConversionAllowed(true)
        ->setUsage(oboe::Usage::Game)
        ->setDataCallback(this)
        ->setErrorCallback(this);
    oboe::Result r = out.openStream(out_);
    if (r != oboe::Result::OK) {
        LOGE("open output: %s", oboe::convertToText(r));
        return false;
    }
    sampleRate_ = out_->getSampleRate();

    oboe::AudioStreamBuilder in;
    in.setDirection(oboe::Direction::Input)
        ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
        ->setSharingMode(oboe::SharingMode::Exclusive)
        ->setFormat(oboe::AudioFormat::Float)
        ->setFormatConversionAllowed(true)
        ->setChannelCount(oboe::ChannelCount::Mono)
        ->setChannelConversionAllowed(true)
        ->setSampleRate(sampleRate_)
        ->setSampleRateConversionQuality(oboe::SampleRateConversionQuality::Medium)
        ->setInputPreset(oboe::InputPreset::VoiceRecognition);
    r = in.openStream(in_);
    if (r != oboe::Result::OK) {
        LOGE("open input: %s", oboe::convertToText(r));
        return false;
    }

    chain_.prepare(static_cast<float>(sampleRate_.load()));
    out_->setBufferSizeInFrames(out_->getFramesPerBurst() * 2);
    warmup_ = 16;
    if (in_->requestStart() != oboe::Result::OK) return false;
    return out_->requestStart() == oboe::Result::OK;
}

void AudioEngine::closeLocked() {
    // Output first: its callback reads from the input stream.
    if (out_) {
        out_->stop();
        out_->close();
        out_.reset();
    }
    if (in_) {
        in_->stop();
        in_->close();
        in_.reset();
    }
}

oboe::DataCallbackResult AudioEngine::onAudioReady(oboe::AudioStream* s, void* data, int32_t frames) {
    auto* out = static_cast<float*>(data);
    const int channels = s->getChannelCount();
    for (int done = 0; done < frames;) {
        const int n = std::min(frames - done, kMaxFrames);
        if (warmup_ > 0) {
            --warmup_;
            while (true) {
                auto r = in_->read(mono_.data(), kMaxFrames, 0);
                if (!r || r.value() == 0) break;
            }
            std::fill(out + done * channels, out + (done + n) * channels, 0.f);
            done += n;
            continue;
        }
        // Drop backlog so the microphone never lags behind.
        auto avail = in_->getAvailableFrames();
        if (avail) {
            int extra = avail.value() - n - 2 * in_->getFramesPerBurst();
            while (extra > 0) {
                auto r = in_->read(mono_.data(), std::min(extra, kMaxFrames), 0);
                if (!r || r.value() == 0) break;
                extra -= r.value();
            }
        }
        auto r = in_->read(mono_.data(), n, 0);
        const int got = r ? r.value() : 0;
        if (!r) broken_ = true;
        std::fill(mono_.begin() + got, mono_.begin() + n, 0.f);
        chain_.process(mono_.data(), n);

        const bool rec = recording_;
        const bool mon = monitor_;
        uint32_t w = recWrite_.load(std::memory_order_relaxed);
        for (int i = 0; i < n; ++i) {
            const float v = mono_[i];
            if (rec && w - recRead_.load(std::memory_order_acquire) < kRecSize) rec_[w++ % kRecSize] = v;
            wavePeak_ = std::max(wavePeak_, std::fabs(v));
            if (++waveCount_ >= 512) {
                const int h = waveHead_.load(std::memory_order_relaxed);
                wave_[h].store(wavePeak_, std::memory_order_relaxed);
                waveHead_.store((h + 1) % kWaveBins, std::memory_order_relaxed);
                wavePeak_ = 0;
                waveCount_ = 0;
            }
            for (int c = 0; c < channels; ++c) out[(done + i) * channels + c] = mon ? v : 0.f;
        }
        recWrite_.store(w, std::memory_order_release);
        done += n;
    }
    return oboe::DataCallbackResult::Continue;
}

void AudioEngine::onErrorAfterClose(oboe::AudioStream*, oboe::Result error) {
    // e.g. headphones plugged or unplugged. The app thread reopens the streams.
    LOGE("stream error: %s", oboe::convertToText(error));
    broken_ = true;
}

void AudioEngine::setRecording(bool on) {
    if (on) recRead_.store(recWrite_.load());
    recording_ = on;
}

int AudioEngine::readRecording(float* dst, int max) {
    uint32_t r = recRead_.load(std::memory_order_relaxed);
    const uint32_t w = recWrite_.load(std::memory_order_acquire);
    int n = 0;
    while (n < max && r != w) dst[n++] = rec_[r++ % kRecSize];
    recRead_.store(r, std::memory_order_release);
    return n;
}

void AudioEngine::waveform(float* dst) const {
    const int h = waveHead_.load(std::memory_order_relaxed);
    for (int i = 0; i < kWaveBins; ++i) dst[i] = wave_[(h + i) % kWaveBins].load(std::memory_order_relaxed);
}

float AudioEngine::latencyMs() {
    std::lock_guard<std::mutex> g(lock_);
    if (!out_ || !in_) return 0;
    auto stream = [](oboe::AudioStream& s) -> float {
        auto r = s.calculateLatencyMillis();
        if (r && r.value() > 0 && r.value() < 1000) return static_cast<float>(r.value());
        return 1000.f * s.getFramesPerBurst() * 2 / s.getSampleRate();
    };
    return stream(*in_) + stream(*out_) + 1000.f * chain_.latencySamples() / sampleRate_;
}

}  // namespace vc
