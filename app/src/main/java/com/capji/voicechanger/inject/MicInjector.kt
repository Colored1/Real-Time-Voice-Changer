package com.capji.voicechanger.inject

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.os.HandlerThread
import android.os.Process
import com.capji.voicechanger.NativeEngine
import java.lang.reflect.InvocationTargetException
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.max

/**
 * Replaces what other apps hear on the microphone.
 *
 * A (hidden) Android AudioPolicy "loopback" mix is registered for the capture
 * presets games and call apps use. Recorders with those presets then receive
 * the audio we write into the policy's AudioTrack instead of the real mic.
 * We record the real mic with VOICE_RECOGNITION, which is deliberately not in
 * the list, so we never capture our own output.
 */
@SuppressLint("PrivateApi", "MissingPermission", "WrongConstant")
class MicInjector(private val context: Context) {
    private var policy: Any? = null
    private var policyThread: HandlerThread? = null
    private var track: AudioTrack? = null
    private var record: AudioRecord? = null
    private var worker: Thread? = null
    @Volatile private var running = false
    @Volatile private var pending: FloatArray? = null

    private val wave = FloatArray(WAVE_BINS)
    @Volatile private var waveHead = 0
    @Volatile private var f0 = 0f
    @Volatile private var latencyMs = 0f

    /** [testSource] replaces the microphone in automated tests. */
    @Synchronized
    fun start(params: FloatArray, testSource: ((FloatArray) -> Unit)? = null): String {
        if (running) return ""
        if (Build.VERSION.SDK_INT < 29) return "Android 10 or newer is required"
        return try {
            NativeEngine.chainPrepare(RATE.toFloat())
            NativeEngine.chainSetParams(params)
            val output = registerPolicy()
            track = output
            record = if (testSource == null) openMic() else null
            output.play()
            record?.startRecording()
            record?.let {
                check(it.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "the microphone did not start" }
            }
            running = true
            worker = thread(name = "mic-injector") { loop(output, record, testSource) }
            ""
        } catch (t: Throwable) {
            release()
            val cause = if (t is InvocationTargetException) t.cause ?: t else t
            "${cause.javaClass.simpleName}: ${cause.message}"
        }
    }

    @Synchronized
    fun stop() {
        running = false
        worker?.join(1000)
        worker = null
        release()
    }

    fun setParams(params: FloatArray) {
        pending = params.copyOf()
    }

    fun meter(): FloatArray {
        val head = waveHead
        return FloatArray(2 + WAVE_BINS) {
            when (it) {
                0 -> latencyMs
                1 -> f0
                else -> wave[(head + it - 2) % WAVE_BINS]
            }
        }
    }

    private fun loop(output: AudioTrack, input: AudioRecord?, testSource: ((FloatArray) -> Unit)?) {
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
        val pcm = ShortArray(CHUNK)
        val samples = FloatArray(CHUNK)
        while (running) {
            pending?.let { NativeEngine.chainSetParams(it); pending = null }
            if (input != null) {
                val read = input.read(pcm, 0, CHUNK)
                if (read < 0) break
                for (i in 0 until CHUNK) samples[i] = if (i < read) pcm[i] / 32768f else 0f
            } else {
                testSource?.invoke(samples)
            }
            NativeEngine.chainProcess(samples)
            var peak = 0f
            for (i in 0 until CHUNK) {
                peak = max(peak, abs(samples[i]))
                pcm[i] = (samples[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            }
            wave[waveHead] = peak
            waveHead = (waveHead + 1) % WAVE_BINS
            f0 = NativeEngine.chainF0()
            latencyMs = 1000f * (NativeEngine.chainLatencySamples() + CHUNK * 3) / RATE
            // The test source has no clock of its own, so it lets the write block.
            val mode = if (input == null) AudioTrack.WRITE_BLOCKING else AudioTrack.WRITE_NON_BLOCKING
            if (output.write(pcm, 0, CHUNK, mode) < 0) break
        }
        running = false
    }

    private fun openMic(): AudioRecord {
        val minimum = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val builder = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build(),
            )
            .setBufferSizeInBytes(max(minimum, CHUNK * 8))
        if (Build.VERSION.SDK_INT >= 31) builder.setContext(context)
        return builder.build()
    }

    private fun registerPolicy(): AudioTrack {
        val ruleClass = Class.forName("android.media.audiopolicy.AudioMixingRule")
        val ruleBuilderClass = Class.forName("android.media.audiopolicy.AudioMixingRule\$Builder")
        val mixClass = Class.forName("android.media.audiopolicy.AudioMix")
        val mixBuilderClass = Class.forName("android.media.audiopolicy.AudioMix\$Builder")
        val policyClass = Class.forName("android.media.audiopolicy.AudioPolicy")
        val policyBuilderClass = Class.forName("android.media.audiopolicy.AudioPolicy\$Builder")
        val int = Int::class.javaPrimitiveType

        val matchPreset = ruleClass.getField("RULE_MATCH_ATTRIBUTE_CAPTURE_PRESET").getInt(null)
        val ruleBuilder = ruleBuilderClass.getConstructor().newInstance()
        val addRule = ruleBuilderClass.getMethod("addMixRule", int, Any::class.java)
        var added = 0
        for (preset in TARGET_PRESETS) {
            runCatching {
                val attributes = AudioAttributes.Builder()
                AudioAttributes.Builder::class.java.getMethod("setCapturePreset", int).invoke(attributes, preset)
                addRule.invoke(ruleBuilder, matchPreset, attributes.build())
                added++
            }
        }
        check(added > 0) { "no capture preset accepted" }
        val rule = ruleBuilderClass.getMethod("build").invoke(ruleBuilder)

        val format = AudioFormat.Builder()
            .setSampleRate(RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()
        val mixBuilder = mixBuilderClass.getConstructor(ruleClass).newInstance(rule)
        mixBuilderClass.getMethod("setFormat", AudioFormat::class.java).invoke(mixBuilder, format)
        val loopBack = mixClass.getField("ROUTE_FLAG_LOOP_BACK").getInt(null)
        mixBuilderClass.getMethod("setRouteFlags", int).invoke(mixBuilder, loopBack)
        val mix = mixBuilderClass.getMethod("build").invoke(mixBuilder)

        val looper = HandlerThread("audio-policy").also { it.start() }
        policyThread = looper
        val policyBuilder = policyBuilderClass.getConstructor(Context::class.java).newInstance(context)
        policyBuilderClass.getMethod("setLooper", android.os.Looper::class.java).invoke(policyBuilder, looper.looper)
        policyBuilderClass.getMethod("addMix", mixClass).invoke(policyBuilder, mix)
        val built = policyBuilderClass.getMethod("build").invoke(policyBuilder)

        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val result = AudioManager::class.java.getMethod("registerAudioPolicy", policyClass).invoke(audio, built) as Int
        check(result == 0) { "this phone does not allow microphone injection (code $result)" }
        policy = built
        val source = policyClass.getMethod("createAudioTrackSource", mixClass).invoke(built, mix) as AudioTrack?
            ?: error("no injection track")
        if (source.state == AudioTrack.STATE_INITIALIZED) return source
        // Android 16 rejects that track because it is created under the wrong
        // package name. Rebuild it with the same routing attributes as the shell.
        check(Build.VERSION.SDK_INT >= 34) { "the injection track could not be created" }
        // getAudioAttributes() throws on a failed track, so read the field.
        val attributes = listOf("mConfiguredAudioAttributes", "mAttributes").firstNotNullOfOrNull { name ->
            runCatching {
                AudioTrack::class.java.getDeclaredField(name).apply { isAccessible = true }.get(source) as AudioAttributes?
            }.getOrNull()
        }
        source.release()
        checkNotNull(attributes) { "cannot read the injection routing" }
        val minimum = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val own = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build(),
            )
            .setBufferSizeInBytes(max(minimum, CHUNK * 8))
            .setContext(context)
            .build()
        check(own.state == AudioTrack.STATE_INITIALIZED) { "the injection track could not be created" }
        return own
    }

    private fun release() {
        runCatching { record?.release() }
        record = null
        runCatching { track?.release() }
        track = null
        policy?.let { registered ->
            runCatching {
                val policyClass = Class.forName("android.media.audiopolicy.AudioPolicy")
                val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                AudioManager::class.java.getMethod("unregisterAudioPolicy", policyClass).invoke(audio, registered)
            }
        }
        policy = null
        policyThread?.quitSafely()
        policyThread = null
    }

    companion object {
        const val RATE = 48000
        private const val CHUNK = 480 // 10 ms
        private const val WAVE_BINS = 96
        // DEFAULT/MIC, CAMCORDER, VOICE_COMMUNICATION, UNPROCESSED, VOICE_PERFORMANCE
        private val TARGET_PRESETS = intArrayOf(1, 5, 7, 9, 10)
    }
}
