package com.capji.voicechanger.inject

import android.os.Looper
import com.capji.voicechanger.NativeEngine
import kotlin.math.PI
import kotlin.math.sin

/**
 * Test entry point, run with app_process from `adb shell` (same user as
 * Shizuku). Injects a 440 Hz tone so another app can check that it hears it.
 */
object Probe {
    @JvmStatic
    fun main(args: Array<String>) {
        Looper.prepareMainLooper()
        val context = ShellEnvironment.context()
        val original = NativeEngine.presetParams(0)

        // First check that the real microphone path opens as the shell user.
        val mic = MicInjector(context)
        println("PROBE mic start: '${mic.start(original)}'")
        Thread.sleep(1500)
        mic.stop()

        var phase = 0.0
        val result = MicInjector(context).start(original) { buffer ->
            for (i in buffer.indices) {
                buffer[i] = (0.5 * sin(phase)).toFloat()
                phase += 2 * PI * 440 / MicInjector.RATE
            }
        }
        println("PROBE tone start: '$result'")
        if (result.isEmpty()) println("PROBE READY")
        Thread.sleep((args.firstOrNull()?.toLong() ?: 60) * 1000)
        kotlin.system.exitProcess(0)
    }
}
