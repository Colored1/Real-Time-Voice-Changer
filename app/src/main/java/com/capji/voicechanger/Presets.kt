package com.capji.voicechanger

import org.json.JSONArray
import org.json.JSONObject

/** Parameter indices, same order as dsp/Params.h. */
object Param {
    const val PITCH = 0
    const val FORMANT = 1
    const val GATE = 2
    const val REVERB = 13
    const val COUNT = 17
}

data class VoicePreset(
    val id: String,
    val nameAr: String,
    val nameEn: String,
    val emoji: String,
    val params: List<Float>,
    val custom: Boolean = false,
) {
    fun name(arabic: Boolean) = if (arabic) nameAr else nameEn
}

/** Names for the built-in voices, same order as dsp/Presets.h. */
val BUILTIN_NAMES = listOf(
    Triple("صوتي الأصلي", "Original", "🎙️"),
    Triple("بنت ناعم", "Soft Female", "🌸"),
    Triple("بنت شابة", "Young Girl", "👧"),
    Triple("شاب", "Young Male", "🧑"),
    Triple("رجل عميق", "Deep Bass Male", "🦁"),
    Triple("طفل", "Kid", "🧒"),
    Triple("ستوديو بودكاست", "Studio Broadcast", "🎧"),
    Triple("روبوت", "Robot", "🤖"),
    Triple("صدى قاعة", "Hall Echo", "🏛️"),
    Triple("راديو", "Radio", "📻"),
)

/** Text form of the user's saved voices. */
object CustomPresetCodec {
    fun encode(presets: List<VoicePreset>): String {
        val array = JSONArray()
        presets.forEach { p ->
            val values = JSONArray()
            p.params.forEach { values.put(it.toDouble()) }
            array.put(JSONObject().put("id", p.id).put("name", p.nameEn).put("params", values))
        }
        return array.toString()
    }

    /** Broken or outdated entries are skipped instead of crashing the app. */
    fun decode(text: String?): List<VoicePreset> {
        if (text.isNullOrBlank()) return emptyList()
        val array = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            runCatching {
                val o = array.getJSONObject(i)
                val values = o.getJSONArray("params")
                require(values.length() == Param.COUNT)
                val name = o.getString("name")
                VoicePreset(
                    o.getString("id"), name, name, "⭐",
                    List(Param.COUNT) { values.getDouble(it).toFloat() }, custom = true,
                )
            }.getOrNull()
        }
    }
}
