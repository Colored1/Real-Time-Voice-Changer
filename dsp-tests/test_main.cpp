// Host tests for the DSP core (no Android needed).
#include <atomic>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <random>
#include <thread>
#include <vector>
#include "Presets.h"
#include "VoiceChain.h"

using namespace vc;
static int failures = 0;
#define CHECK(cond, ...) do { if (!(cond)) { ++failures; std::printf("FAIL %s:%d ", __FILE__, __LINE__); std::printf(__VA_ARGS__); std::printf("\n"); } } while (0)

constexpr float kSr = 48000.f;

// Vowel-like test voice: harmonics of f0 shaped by three formants.
static std::vector<float> vowel(float f0, float seconds, float amp) {
    const int n = static_cast<int>(seconds * kSr);
    std::vector<float> v(n, 0.f);
    const float formants[3] = {700, 1200, 2600};
    for (int h = 1; h * f0 < 5000; ++h) {
        const float f = h * f0;
        float g = 0.02f;
        for (float fc : formants) g += 1.f / (1.f + std::pow((f - fc) / 120.f, 2.f));
        for (int i = 0; i < n; ++i) v[i] += g * std::sin(2 * kPi * f * i / kSr + h * 0.7f);
    }
    float peak = 0;
    for (float s : v) peak = std::max(peak, std::fabs(s));
    for (float& s : v) s *= amp / peak;
    return v;
}

static float measureF0(const std::vector<float>& x, size_t from) {
    const int w = 4096;
    double best = -1;
    std::vector<double> score(1201, 0);
    for (int tau = 60; tau <= 1200; ++tau) {
        double c = 0, e1 = 1e-12, e2 = 1e-12;
        for (int i = 0; i < w; ++i) {
            const float a = x[from + i], b = x[from + i + tau];
            c += a * b; e1 += a * a; e2 += b * b;
        }
        score[tau] = c / std::sqrt(e1 * e2);
        best = std::max(best, score[tau]);
    }
    for (int tau = 61; tau < 1200; ++tau)
        if (score[tau] > 0.85 * best && score[tau] >= score[tau - 1] && score[tau] >= score[tau + 1])
            return kSr / tau;
    return 0;
}

static float centroid(const std::vector<float>& x, size_t from) {
    double num = 0, den = 0;
    const int n = 4096;
    for (int k = 1; k < 450; ++k) {  // up to ~5 kHz
        double re = 0, im = 0;
        for (int i = 0; i < n; ++i) {
            const double w = 0.5 - 0.5 * std::cos(2 * kPi * i / n);
            re += w * x[from + i] * std::cos(2 * kPi * k * i / n);
            im += w * x[from + i] * std::sin(2 * kPi * k * i / n);
        }
        const double p = re * re + im * im;
        num += p * k * kSr / n;
        den += p;
    }
    return static_cast<float>(num / den);
}

static void run(VoiceChain& c, std::vector<float>& x, int block = 192) {
    for (size_t i = 0; i < x.size(); i += block)
        c.process(x.data() + i, static_cast<int>(std::min<size_t>(block, x.size() - i)));
}

static float peakOf(const std::vector<float>& x) {
    float p = 0;
    for (float s : x) { CHECK(std::isfinite(s), "non finite sample"); p = std::max(p, std::fabs(s)); }
    return p;
}

static void testNoClippingAllPresets() {
    for (int p = 0; p < kPresetCount; ++p) {
        VoiceChain c;
        c.setParams(kPresets[p]);
        c.prepare(kSr);
        auto x = vowel(140, 1.5f, 3.0f);  // +9.5 dB over full scale
        run(c, x);
        const float pk = peakOf(x);
        CHECK(pk <= Limiter::kCeiling + 1e-6f, "preset %d peak %f", p, pk);
        CHECK(pk > 0.1f, "preset %d is silent (%f)", p, pk);
    }
}

static void testExtremeInput() {
    VoiceChain c;
    Params p{};
    for (int i = 0; i < kParamCount; ++i) p[i] = kRanges[i].max;
    c.setParams(p);
    c.prepare(kSr);
    std::vector<float> x(48000);
    std::mt19937 rng(1);
    std::uniform_real_distribution<float> d(-50.f, 50.f);
    for (auto& s : x) s = d(rng);
    x[100] = NAN; x[200] = INFINITY; x[300] = -INFINITY;
    run(c, x, 1024);
    CHECK(peakOf(x) <= Limiter::kCeiling + 1e-6f, "extreme input clipped");
    for (int i = 0; i < kParamCount; ++i) p[i] = NAN;
    c.setParams(p);
    auto y = vowel(200, 0.3f, 0.5f);
    run(c, y, 7);
    peakOf(y);
}

static void testPitchAccuracy() {
    for (float f0 : {110.f, 160.f, 230.f}) {
        for (float semis : {-5.f, 0.f, 4.f, 7.f}) {
            VoiceChain c;
            Params p = kPresets[0];
            p[kPitchSemitones] = semis;
            c.setParams(p);
            c.prepare(kSr);
            auto x = vowel(f0, 1.0f, 0.4f);
            run(c, x);
            const float want = f0 * std::pow(2.f, semis / 12.f);
            const float got = measureF0(x, 24000);
            std::printf("  pitch in=%.0f semis=%+.0f want=%.1f got=%.1f\n", f0, semis, want, got);
            CHECK(std::fabs(got - want) / want < 0.03f, "pitch f0=%.0f semis=%.0f got %.1f", f0, semis, got);
        }
    }
}

static void testFormantMovesEnvelope() {
    float c3[3];
    const float ratios[3] = {0.82f, 1.0f, 1.3f};
    for (int k = 0; k < 3; ++k) {
        VoiceChain c;
        Params p = kPresets[0];
        p[kFormantRatio] = ratios[k];
        c.setParams(p);
        c.prepare(kSr);
        auto x = vowel(130, 1.0f, 0.4f);
        run(c, x);
        c3[k] = centroid(x, 24000);
        const float f0 = measureF0(x, 24000);
        CHECK(std::fabs(f0 - 130) < 5, "formant %.2f changed pitch to %.1f", ratios[k], f0);
    }
    std::printf("  centroid: %.0f < %.0f < %.0f\n", c3[0], c3[1], c3[2]);
    CHECK(c3[0] < c3[1] * 0.95f && c3[2] > c3[1] * 1.08f, "formant shift not effective");
}

static void testGateSilencesNoise() {
    VoiceChain c;
    c.setParams(kPresets[6]);
    c.prepare(kSr);
    std::vector<float> x(96000);
    std::mt19937 rng(2);
    std::normal_distribution<float> d(0.f, 0.001f);
    for (auto& s : x) s = d(rng);
    run(c, x);
    double e = 0;
    for (size_t i = 48000; i < x.size(); ++i) e += x[i] * x[i];
    const double rms = std::sqrt(e / 48000);
    CHECK(rms < 0.0003, "noise floor not reduced: %f", rms);
}

static void testHotSwapWhileRunning() {
    VoiceChain c;
    c.prepare(kSr);
    std::atomic<bool> done{false};
    std::thread ui([&] {
        std::mt19937 rng(3);
        while (!done) {
            c.setParams(kPresets[rng() % kPresetCount]);
            std::this_thread::sleep_for(std::chrono::microseconds(300));
        }
    });
    std::mt19937 rng(4);
    auto x = vowel(170, 6.f, 1.5f);
    size_t i = 0;
    while (i < x.size()) {
        const size_t n = std::min<size_t>(1 + rng() % 700, x.size() - i);
        c.process(x.data() + i, static_cast<int>(n));
        i += n;
    }
    done = true;
    ui.join();
    CHECK(peakOf(x) <= Limiter::kCeiling + 1e-6f, "hot swap clipped");
}

static void testCpuAndLatency() {
    VoiceChain c;
    c.setParams(kPresets[1]);
    c.prepare(kSr);
    auto x = vowel(200, 5.f, 0.5f);
    const auto t0 = std::chrono::steady_clock::now();
    run(c, x);
    const double secs = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
    const float ms = 1000.f * c.latencySamples() / kSr;
    std::printf("  dsp load %.1f%% of real time, algorithmic latency %.1f ms\n", 100 * secs / 5.0, ms);
    CHECK(ms < 40, "latency %f", ms);
}

int main() {
    testNoClippingAllPresets();
    testExtremeInput();
    testPitchAccuracy();
    testFormantMovesEnvelope();
    testGateSilencesNoise();
    testHotSwapWhileRunning();
    testCpuAndLatency();
    std::printf(failures ? "%d FAILURES\n" : "ALL DSP TESTS PASSED\n", failures);
    return failures ? EXIT_FAILURE : EXIT_SUCCESS;
}
