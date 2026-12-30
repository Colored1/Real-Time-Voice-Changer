package com.capji.voicechanger

import android.Manifest
import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max

/**
 * Plays the role of a game: records the microphone while the probe process
 * (scripts/inject-test.sh) injects a 440 Hz tone, and checks that we hear it.
 */
@RunWith(AndroidJUnit4::class)
class InjectionTest {
    @get:Rule
    val mic: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    @Test
    fun otherAppsHearTheInjectedVoice() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("injection") == "1")
        ActivityScenario.launch(MainActivity::class.java).use {
            for (source in listOf(MediaRecorder.AudioSource.MIC, MediaRecorder.AudioSource.VOICE_COMMUNICATION)) {
                val share = toneShare(source)
                assertTrue("source $source: share of 440 Hz = $share", share > 0.6)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun toneShare(source: Int): Double {
        val rate = 48000
        val minimum = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val record = AudioRecord(
            source, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(minimum, rate),
        )
        record.startRecording()
        val block = ShortArray(4800)
        var best = 0.0
        repeat(40) {
            var filled = 0
            while (filled < block.size) {
                val n = record.read(block, filled, block.size - filled)
                if (n <= 0) break
                filled += n
            }
            // Goertzel: fraction of the block energy at 440 Hz.
            val k = 2 * cos(2 * PI * 440 / rate)
            var s1 = 0.0
            var s2 = 0.0
            var energy = 0.0
            for (v in block) {
                val x = v / 32768.0
                val s0 = x + k * s1 - s2
                s2 = s1
                s1 = s0
                energy += x * x
            }
            if (energy > 1.0) best = max(best, (s1 * s1 + s2 * s2 - k * s1 * s2) / (energy * block.size / 2))
        }
        record.stop()
        record.release()
        return best
    }
}
