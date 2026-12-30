package com.capji.voicechanger

/** JNI bridge to the C++ Oboe engine. */
object NativeEngine {
    init {
        System.loadLibrary("voicechanger")
    }

    external fun start(): Boolean
    external fun stop()
    external fun restartIfNeeded(): Boolean
    external fun setParams(params: FloatArray)
    external fun setMonitor(on: Boolean)
    external fun setRecording(on: Boolean)
    external fun latencyMs(): Float
    external fun detectedF0(): Float
    external fun sampleRate(): Int
    external fun readRecording(dst: FloatArray): Int
    external fun waveform(): FloatArray
    external fun presetCount(): Int
    external fun presetParams(index: Int): FloatArray
    external fun offlineHotSwapPeak(): Float
}
