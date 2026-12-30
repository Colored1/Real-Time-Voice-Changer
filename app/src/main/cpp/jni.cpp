#include <jni.h>
#include <algorithm>
#include <cmath>
#include <vector>
#include "AudioEngine.h"
#include "Presets.h"

using namespace vc;

static AudioEngine& engine() {
    static AudioEngine e;
    return e;
}

static VoiceChain& injectChain() {
    static VoiceChain c;
    return c;
}

static Params toParams(JNIEnv* env, jfloatArray a) {
    Params p = kPresets[0];
    const int n = std::min<int>(env->GetArrayLength(a), kParamCount);
    env->GetFloatArrayRegion(a, 0, n, p.data());
    return p;
}

static jfloatArray toArray(JNIEnv* env, const float* data, int n) {
    jfloatArray a = env->NewFloatArray(n);
    env->SetFloatArrayRegion(a, 0, n, data);
    return a;
}

#define JNI(ret, name) extern "C" JNIEXPORT ret JNICALL Java_com_capji_voicechanger_NativeEngine_##name

JNI(jboolean, start)(JNIEnv*, jobject) { return engine().start(); }
JNI(void, stop)(JNIEnv*, jobject) { engine().stop(); }
JNI(jboolean, restartIfNeeded)(JNIEnv*, jobject) { return engine().restartIfNeeded(); }
JNI(void, setParams)(JNIEnv* env, jobject, jfloatArray a) { engine().setParams(toParams(env, a)); }
JNI(void, setMonitor)(JNIEnv*, jobject, jboolean on) { engine().setMonitor(on); }
JNI(void, setRecording)(JNIEnv*, jobject, jboolean on) { engine().setRecording(on); }
JNI(jfloat, latencyMs)(JNIEnv*, jobject) { return engine().latencyMs(); }
JNI(jfloat, detectedF0)(JNIEnv*, jobject) { return engine().detectedF0(); }
JNI(jint, sampleRate)(JNIEnv*, jobject) { return engine().sampleRate(); }

JNI(jint, readRecording)(JNIEnv* env, jobject, jfloatArray dst) {
    std::vector<float> tmp(env->GetArrayLength(dst));
    const int n = engine().readRecording(tmp.data(), static_cast<int>(tmp.size()));
    env->SetFloatArrayRegion(dst, 0, n, tmp.data());
    return n;
}

JNI(jfloatArray, waveform)(JNIEnv* env, jobject) {
    float w[AudioEngine::kWaveBins];
    engine().waveform(w);
    return toArray(env, w, AudioEngine::kWaveBins);
}

JNI(jint, presetCount)(JNIEnv*, jobject) { return kPresetCount; }

JNI(jfloatArray, presetParams)(JNIEnv* env, jobject, jint index) {
    const int i = std::clamp<int>(index, 0, kPresetCount - 1);
    return toArray(env, kPresets[i].data(), kParamCount);
}

// Test hook: runs a loud tone through the chain while swapping every preset.
JNI(jfloat, offlineHotSwapPeak)(JNIEnv*, jobject) {
    VoiceChain chain;
    float buf[192], peak = 0;
    for (int block = 0; block < 1500; ++block) {
        if (block % 25 == 0) chain.setParams(kPresets[(block / 25) % kPresetCount]);
        for (int i = 0; i < 192; ++i) buf[i] = 2.f * std::sin(2 * kPi * 180 * (block * 192 + i) / 48000.f);
        chain.process(buf, 192);
        for (float v : buf) {
            if (!std::isfinite(v)) return INFINITY;
            peak = std::max(peak, std::fabs(v));
        }
    }
    return peak;
}

JNI(void, chainPrepare)(JNIEnv*, jobject, jfloat rate) { injectChain().prepare(rate); }
JNI(void, chainSetParams)(JNIEnv* env, jobject, jfloatArray a) { injectChain().setParams(toParams(env, a)); }
JNI(jint, chainLatencySamples)(JNIEnv*, jobject) { return injectChain().latencySamples(); }
JNI(jfloat, chainF0)(JNIEnv*, jobject) { return injectChain().detectedF0(); }

JNI(void, chainProcess)(JNIEnv* env, jobject, jfloatArray samples) {
    float* data = env->GetFloatArrayElements(samples, nullptr);
    injectChain().process(data, env->GetArrayLength(samples));
    env->ReleaseFloatArrayElements(samples, data, 0);
}
