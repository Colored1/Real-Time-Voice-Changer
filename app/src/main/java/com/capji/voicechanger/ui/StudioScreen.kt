package com.capji.voicechanger.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.capji.voicechanger.Param
import com.capji.voicechanger.UiState
import com.capji.voicechanger.VoiceController
import com.capji.voicechanger.VoicePreset
import java.io.File
import java.util.Locale

private val Accent = Color(0xFF7C4DFF)
private val Cyan = Color(0xFF00E5FF)
private val PanelColor = Color(0xFF151A26)

private enum class Ask { NONE, MIC, OVERLAY, FEEDBACK, SAVE }

private fun granted(context: Context, permission: String) =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

@Composable
fun StudioScreen() {
    val state by VoiceController.state.collectAsState()
    val direction = if (state.arabic) LayoutDirection.Rtl else LayoutDirection.Ltr
    val colors = darkColorScheme(
        primary = Accent, secondary = Cyan, background = Color(0xFF0B0E16), surface = PanelColor,
    )
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(LocalLayoutDirection provides direction) {
            Surface(Modifier.fillMaxSize(), color = colors.background) { Studio(state) }
        }
    }
}

@Composable
private fun Studio(state: UiState) {
    val context = LocalContext.current
    fun t(ar: String, en: String) = if (state.arabic) ar else en
    var ask by remember { mutableStateOf(Ask.NONE) }
    var widgetWanted by remember { mutableStateOf(false) }

    val permissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        if (granted(context, Manifest.permission.RECORD_AUDIO)) {
            VoiceController.requestStart(widgetWanted)
        }
        widgetWanted = false
    }

    fun startEngine(widget: Boolean) {
        widgetWanted = widget
        if (granted(context, Manifest.permission.RECORD_AUDIO)) VoiceController.requestStart(widget)
        else ask = Ask.MIC
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("CAPJI Voice", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text(t("استوديو تغيير الصوت المباشر", "Real-time voice studio"), color = Color.Gray)
            }
            OutlinedButton(onClick = { VoiceController.toggleLanguage() }) {
                Text(if (state.arabic) "English" else "العربية")
            }
        }

        MeterCard(state)

        Button(
            onClick = { if (state.running) VoiceController.requestStop() else startEngine(false) },
            modifier = Modifier.fillMaxWidth().height(56.dp),
            colors = ButtonDefaults.buttonColors(containerColor = if (state.running) Color(0xFFE53958) else Accent),
        ) {
            Text(if (state.running) t("■  إيقاف", "■  Stop") else t("▶  تشغيل", "▶  Start"), fontSize = 18.sp)
        }
        if (state.error) {
            Text(
                t("تعذّر تشغيل الميكروفون. أغلق أي تطبيق يستخدمه ثم حاول مرة أخرى.",
                    "Could not open the microphone. Close other apps using it and retry."),
                color = Color(0xFFFF8A80),
            )
        }

        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t("السماع الفوري 🎧", "Live monitor 🎧"), fontWeight = FontWeight.Bold)
                    Text(
                        when {
                            !state.headset -> t("وصّل سماعة لتجنب الصفير المرتد", "Plug in headphones to avoid feedback")
                            state.bluetooth -> t("سماعة البلوتوث تضيف تأخيراً. السلكية أسرع.", "Bluetooth adds delay. Wired is faster.")
                            else -> t("السماعة متصلة", "Headphones connected")
                        },
                        fontSize = 12.sp, color = Color.Gray,
                    )
                }
                Switch(checked = state.monitor, onCheckedChange = { on ->
                    if (on && !state.headset) ask = Ask.FEEDBACK else VoiceController.setMonitor(on)
                })
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { if (state.recording) VoiceController.stopRecording() else VoiceController.startRecording() },
                enabled = state.running, modifier = Modifier.weight(1f),
            ) { Text(if (state.recording) t("⏹ إنهاء التسجيل", "⏹ Stop rec") else t("⏺ تسجيل", "⏺ Record")) }
            OutlinedButton(
                onClick = {
                    if (Settings.canDrawOverlays(context)) startEngine(true) else ask = Ask.OVERLAY
                },
                modifier = Modifier.weight(1f),
            ) { Text(if (state.widgetVisible) t("إخفاء الزر العائم", "Hide bubble") else t("🫧 الزر العائم", "🫧 Floating button")) }
        }

        Text(t("الأصوات", "Voices"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
        state.presets.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { PresetCard(it, state, Modifier.weight(1f)) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        Panel {
            Text(t("مخصّص يدوي", "Custom tuner"), fontWeight = FontWeight.Bold)
            Tuner(t("طبقة الصوت (Pitch)", "Pitch"), state, Param.PITCH, -12f..12f) { "%+.1f".format(Locale.US, it) }
            Tuner(t("الرنين (Formant)", "Formant"), state, Param.FORMANT, 0.75f..1.4f) { "%.2f×".format(Locale.US, it) }
            Tuner(t("بوابة الضوضاء", "Noise gate"), state, Param.GATE, -80f..-20f) {
                if (it <= -79.5f) t("مغلقة", "off") else "%.0f dB".format(Locale.US, it)
            }
            Tuner(t("الصدى (Reverb)", "Reverb"), state, Param.REVERB, 0f..0.6f) { "%.0f%%".format(Locale.US, it * 100 / 0.6f) }
            Button(onClick = { ask = Ask.SAVE }) { Text(t("💾 حفظ كصوت جديد", "💾 Save as preset")) }
        }

        if (state.recordings.isNotEmpty()) Recordings(state)

        Text(
            t(
                "ملاحظة: أندرويد لا يسمح لأي تطبيق بتمرير صوته إلى ميكروفون الألعاب أو المكالمات. " +
                    "لاستخدام صوتك المغيَّر في تطبيق آخر سجّل المقطع وشاركه.",
                "Note: Android does not let an app feed its audio into another app's microphone " +
                    "(games, calls). To use your new voice elsewhere, record a clip and share it.",
            ),
            fontSize = 12.sp, color = Color.Gray,
        )
    }

    when (ask) {
        Ask.MIC -> Confirm(
            t("إذن الميكروفون", "Microphone permission"),
            t("يحتاج التطبيق الميكروفون ليغيّر صوتك. الصوت يُعالَج داخل هاتفك فقط.",
                "The app needs the microphone to change your voice. Audio never leaves your phone."),
            t("متابعة", "Continue"), t("إلغاء", "Cancel"), { ask = Ask.NONE },
        ) {
            val wanted = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) wanted += Manifest.permission.POST_NOTIFICATIONS
            permissions.launch(wanted.toTypedArray())
        }
        Ask.OVERLAY -> Confirm(
            t("إذن النافذة العائمة", "Display over other apps"),
            t("لإظهار الزر العائم فوق التطبيقات، فعّل «الظهور فوق التطبيقات» ثم ارجع واضغط الزر مرة أخرى.",
                "To show the floating button, allow 'Display over other apps', come back and tap again."),
            t("فتح الإعدادات", "Open settings"), t("إلغاء", "Cancel"), { ask = Ask.NONE },
        ) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")),
            )
        }
        Ask.FEEDBACK -> Confirm(
            t("⚠️ لا توجد سماعة", "⚠️ No headphones"),
            t("تشغيل السماع من مكبّر الهاتف يسبب صفيراً مزعجاً. الأفضل توصيل سماعة أولاً.",
                "Monitoring through the speaker causes a loud howl. Connect headphones first."),
            t("تشغيل رغم ذلك", "Enable anyway"), t("إلغاء", "Cancel"), { ask = Ask.NONE },
        ) { VoiceController.setMonitor(true) }
        Ask.SAVE -> SaveDialog(state.arabic) { ask = Ask.NONE }
        Ask.NONE -> Unit
    }
}

@Composable
private fun MeterCard(state: UiState) {
    val meter by VoiceController.meter.collectAsState()
    Panel {
        Canvas(Modifier.fillMaxWidth().height(96.dp)) {
            val step = size.width / meter.wave.size
            meter.wave.forEachIndexed { i, v ->
                val h = (v.coerceIn(0f, 1f) * size.height).coerceAtLeast(3f)
                val x = i * step + step / 2
                drawLine(
                    if (i % 2 == 0) Accent else Cyan,
                    Offset(x, (size.height - h) / 2), Offset(x, (size.height + h) / 2),
                    strokeWidth = step * 0.6f, cap = StrokeCap.Round,
                )
            }
        }
        val latency = if (state.running) "%.0f ms".format(Locale.US, meter.latencyMs) else "— ms"
        val pitch = if (meter.f0 > 0f) "%.0f Hz".format(Locale.US, meter.f0) else "—"
        Row {
            Text("Latency: $latency", Modifier.weight(1f), color = Cyan, fontSize = 13.sp)
            Text("F0: $pitch", color = Color.Gray, fontSize = 13.sp)
        }
    }
}

@Composable
private fun Panel(content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = PanelColor), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            content()
        }
    }
}

@Composable
private fun PresetCard(preset: VoicePreset, state: UiState, modifier: Modifier) {
    val selected = preset.id == state.selectedId
    Card(
        modifier = modifier.clickable { VoiceController.select(preset.id) },
        colors = CardDefaults.cardColors(containerColor = if (selected) Accent else PanelColor),
        border = if (selected) BorderStroke(2.dp, Cyan) else null,
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(preset.emoji, fontSize = 28.sp)
            Text(preset.name(state.arabic), textAlign = TextAlign.Center, color = Color.White)
            if (preset.custom) {
                Text(
                    if (state.arabic) "حذف" else "Delete",
                    Modifier.clickable { VoiceController.deleteCustom(preset.id) }.padding(4.dp),
                    color = Color(0xFFFF8A80), fontSize = 12.sp,
                )
            }
        }
    }
}

@Composable
private fun Tuner(
    label: String, state: UiState, index: Int, range: ClosedFloatingPointRange<Float>,
    show: (Float) -> String,
) {
    val value = state.params.getOrNull(index) ?: return
    Row {
        Text(label, Modifier.weight(1f))
        Text(show(value), color = Cyan)
    }
    Slider(value = value, onValueChange = { VoiceController.setParam(index, it) }, valueRange = range)
}

@Composable
private fun Recordings(state: UiState) {
    val context = LocalContext.current
    var playing by remember { mutableStateOf<File?>(null) }
    val player = remember { MediaPlayer() }
    DisposableEffect(Unit) { onDispose { player.release() } }

    fun toggle(file: File) {
        player.reset()
        if (playing == file) {
            playing = null
            return
        }
        playing = runCatching {
            player.setDataSource(file.absolutePath)
            player.setOnCompletionListener { playing = null }
            player.prepare()
            player.start()
            file
        }.getOrNull()
    }

    Panel {
        Text(if (state.arabic) "التسجيلات" else "Recordings", fontWeight = FontWeight.Bold)
        state.recordings.forEach { file ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(file.nameWithoutExtension, Modifier.weight(1f), fontSize = 12.sp)
                TextButton(onClick = { toggle(file) }) { Text(if (playing == file) "⏹" else "▶") }
                TextButton(onClick = { share(context, file) }) { Text("📤") }
                TextButton(onClick = {
                    if (playing == file) toggle(file)
                    VoiceController.deleteRecording(file)
                }) { Text("🗑") }
            }
        }
        Spacer(Modifier.width(1.dp))
    }
}

private fun share(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("audio/wav")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, null))
}

@Composable
private fun Confirm(
    title: String, text: String, yes: String, no: String, close: () -> Unit, action: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { close(); action() }) { Text(yes) } },
        dismissButton = { TextButton(onClick = close) { Text(no) } },
    )
}

@Composable
private fun SaveDialog(arabic: Boolean, close: () -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (arabic) "اسم الصوت الجديد" else "Preset name") },
        text = { OutlinedTextField(value = name, onValueChange = { name = it.take(24) }, singleLine = true) },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                VoiceController.saveCustom(name.trim())
                close()
            }) { Text(if (arabic) "حفظ" else "Save") }
        },
        dismissButton = { TextButton(onClick = close) { Text(if (arabic) "إلغاء" else "Cancel") } },
    )
}
