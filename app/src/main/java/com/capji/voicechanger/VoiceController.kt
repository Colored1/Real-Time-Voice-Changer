package com.capji.voicechanger

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.capji.voicechanger.inject.GameMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

data class UiState(
    val arabic: Boolean = true,
    val presets: List<VoicePreset> = emptyList(),
    val selectedId: String = "builtin0",
    val params: List<Float> = emptyList(),
    val running: Boolean = false,
    val monitor: Boolean = false,
    val recording: Boolean = false,
    val headset: Boolean = false,
    val bluetooth: Boolean = false,
    val widgetVisible: Boolean = false,
    val recordings: List<File> = emptyList(),
    val error: Boolean = false,
    val game: Boolean = false,
    val gameStarting: Boolean = false,
    val gameError: String? = null,
)

data class Meter(
    val wave: FloatArray = FloatArray(96),
    val latencyMs: Float = 0f,
    val f0: Float = 0f,
)

/** App wide state shared by the screen, the service and the floating button. */
object VoiceController {
    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    private var ready = false

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()
    private val _meter = MutableStateFlow(Meter())
    val meter: StateFlow<Meter> = _meter.asStateFlow()

    private val main = Handler(Looper.getMainLooper())
    private var recorder: Thread? = null
    @Volatile private var keepRecording = false

    fun init(context: Context) {
        if (ready) return
        ready = true
        app = context.applicationContext
        prefs = app.getSharedPreferences("voice", Context.MODE_PRIVATE)

        val builtins = BUILTIN_NAMES.take(NativeEngine.presetCount()).mapIndexed { i, (ar, en, emoji) ->
            VoicePreset("builtin$i", ar, en, emoji, NativeEngine.presetParams(i).toList())
        }
        val presets = builtins + CustomPresetCodec.decode(prefs.getString("custom", null))
        val selected = presets.find { it.id == prefs.getString("selected", null) } ?: presets[1]
        val arabic = prefs.getBoolean("arabic", Locale.getDefault().language == "ar")
        _state.value = UiState(
            arabic = arabic, presets = presets, selectedId = selected.id,
            params = selected.params, recordings = listRecordings(),
        )
        NativeEngine.setParams(selected.params.toFloatArray())
        watchHeadset()
    }

    fun toggleLanguage() {
        _state.update { it.copy(arabic = !it.arabic) }
        prefs.edit().putBoolean("arabic", _state.value.arabic).apply()
    }

    fun select(id: String) {
        val preset = _state.value.presets.find { it.id == id } ?: return
        applyParams(preset.params)
        _state.update { it.copy(selectedId = id, params = preset.params) }
        prefs.edit().putString("selected", id).apply()
    }

    fun setParam(index: Int, value: Float) {
        val params = _state.value.params.toMutableList()
        params[index] = value
        applyParams(params)
        _state.update { it.copy(params = params) }
    }

    private fun applyParams(params: List<Float>) {
        val values = params.toFloatArray()
        NativeEngine.setParams(values)
        runCatching { GameMode.service?.setParams(values) }
    }

    fun saveCustom(name: String) {
        val preset = VoicePreset(
            "custom${System.currentTimeMillis()}", name, name, "⭐", _state.value.params, custom = true,
        )
        _state.update { it.copy(presets = it.presets + preset) }
        persistCustom()
        select(preset.id)
    }

    fun deleteCustom(id: String) {
        _state.update { s -> s.copy(presets = s.presets.filterNot { it.id == id && it.custom }) }
        persistCustom()
        if (_state.value.selectedId == id) select("builtin0")
    }

    private fun persistCustom() {
        prefs.edit().putString("custom", CustomPresetCodec.encode(_state.value.presets.filter { it.custom })).apply()
    }

    // ---- engine, only called through VoiceService ----

    fun requestStart(widget: Boolean = false) = send(if (widget) VoiceService.ACTION_WIDGET else VoiceService.ACTION_START)

    fun requestStop() = send(VoiceService.ACTION_STOP)

    fun requestGame() = send(VoiceService.ACTION_GAME)

    // ---- game mode (other apps hear the changed voice) ----

    fun startInjection() {
        if (_state.value.game || _state.value.gameStarting) return
        // Our own preview engine must release the microphone first.
        if (_state.value.running) stopEngine()
        _state.update { it.copy(gameStarting = true, gameError = null) }
        GameMode.start(
            app, _state.value.params.toFloatArray(),
            onResult = { error -> main.post { injectionStarted(error) } },
            onLost = { main.post { injectionLost() } },
        )
        main.postDelayed(startTimeout, 15_000)
    }

    private val startTimeout = Runnable {
        if (_state.value.gameStarting) injectionStarted("Shizuku did not answer")
    }

    private fun injectionStarted(error: String) {
        if (!_state.value.gameStarting) return
        main.removeCallbacks(startTimeout)
        if (error.isEmpty()) {
            _state.update { it.copy(gameStarting = false, game = true) }
            applyParams(_state.value.params)
            main.post(poll)
        } else {
            GameMode.stop()
            _state.update { it.copy(gameStarting = false, gameError = error) }
            requestStop()
        }
    }

    private fun injectionLost() {
        if (!_state.value.game) return
        _state.update { it.copy(game = false, gameError = "Shizuku stopped") }
        requestStop()
    }

    private fun stopEngine() {
        stopRecording()
        main.removeCallbacks(poll)
        NativeEngine.stop()
        _meter.value = Meter()
        _state.update { it.copy(running = false) }
    }

    private fun send(action: String) {
        ContextCompat.startForegroundService(app, Intent(app, VoiceService::class.java).setAction(action))
    }

    fun onServiceStart(): Boolean {
        if (_state.value.running) return true
        NativeEngine.setParams(_state.value.params.toFloatArray())
        // Hear yourself automatically only when it is safe (headphones).
        setMonitor(_state.value.headset)
        val ok = NativeEngine.start()
        _state.update { it.copy(running = ok, error = !ok) }
        if (ok) main.post(poll)
        return ok
    }

    fun onServiceStop() {
        main.removeCallbacks(startTimeout)
        if (_state.value.game || _state.value.gameStarting) GameMode.stop()
        stopEngine()
        _state.update { it.copy(game = false, gameStarting = false, widgetVisible = false) }
    }

    fun setWidgetVisible(visible: Boolean) = _state.update { it.copy(widgetVisible = visible) }

    fun setMonitor(on: Boolean) {
        NativeEngine.setMonitor(on)
        _state.update { it.copy(monitor = on) }
    }

    private var ticks = 0
    private var latency = 0f
    private val poll = object : Runnable {
        override fun run() {
            if (_state.value.game) {
                val m = runCatching { GameMode.service?.meter() }.getOrNull()
                if (m != null && m.size > 2) _meter.value = Meter(m.copyOfRange(2, m.size), m[0], m[1])
                main.postDelayed(this, 80)
                return
            }
            if (!_state.value.running) return
            if (ticks++ % 20 == 0) {
                NativeEngine.restartIfNeeded()
                latency = NativeEngine.latencyMs()
            }
            _meter.value = Meter(NativeEngine.waveform(), latency, NativeEngine.detectedF0())
            main.postDelayed(this, 40)
        }
    }

    // ---- recording ----

    private fun recordingsDir() = File(app.filesDir, "recordings").apply { mkdirs() }

    private fun listRecordings(): List<File> =
        recordingsDir().listFiles()?.filter { it.extension == "wav" }?.sortedByDescending { it.lastModified() }
            ?: emptyList()

    fun startRecording() {
        if (!_state.value.running || _state.value.recording) return
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val writer = WavWriter(File(recordingsDir(), "voice_$stamp.wav"), NativeEngine.sampleRate())
        keepRecording = true
        NativeEngine.setRecording(true)
        recorder = thread(name = "wav-writer") {
            val buffer = FloatArray(8192)
            writer.use {
                while (true) {
                    val last = !keepRecording
                    var n = NativeEngine.readRecording(buffer)
                    while (n > 0) {
                        it.write(buffer, n)
                        n = NativeEngine.readRecording(buffer)
                    }
                    if (last) break
                    Thread.sleep(50)
                }
            }
        }
        _state.update { it.copy(recording = true) }
    }

    fun stopRecording() {
        if (!_state.value.recording) return
        NativeEngine.setRecording(false) // stop filling the buffer, then drain it
        keepRecording = false
        recorder?.join(1000)
        recorder = null
        _state.update { it.copy(recording = false, recordings = listRecordings()) }
    }

    fun deleteRecording(file: File) {
        file.delete()
        _state.update { it.copy(recordings = listRecordings()) }
    }

    // ---- headset detection ----

    private fun watchHeadset() {
        val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val bluetoothTypes = mutableSetOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
        if (Build.VERSION.SDK_INT >= 31) bluetoothTypes += AudioDeviceInfo.TYPE_BLE_HEADSET
        val wiredTypes = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
        )
        fun refresh() {
            val types = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }
            val bluetooth = types.any { it in bluetoothTypes }
            val headset = bluetooth || types.any { it in wiredTypes }
            val unplugged = _state.value.headset && !headset
            _state.update { it.copy(headset = headset, bluetooth = bluetooth) }
            if (unplugged) setMonitor(false) // prevent feedback howl
        }
        audio.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = refresh()
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = refresh()
        }, main)
        refresh()
    }
}
