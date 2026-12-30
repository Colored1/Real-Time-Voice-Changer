package com.capji.voicechanger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class LogicTest {
    @Test
    fun customPresetsSurviveSaveAndLoad() {
        val preset = VoicePreset("c1", "صوتي \"الجديد\"", "صوتي \"الجديد\"", "⭐", List(Param.COUNT) { it * 0.5f }, true)
        assertEquals(listOf(preset), CustomPresetCodec.decode(CustomPresetCodec.encode(listOf(preset))))
    }

    @Test
    fun brokenDataIsIgnored() {
        assertTrue(CustomPresetCodec.decode("not json").isEmpty())
        assertTrue(CustomPresetCodec.decode("""[{"id":"x","name":"y","params":[1]}]""").isEmpty())
        assertTrue(CustomPresetCodec.decode(null).isEmpty())
    }

    @Test
    fun wavHeaderAndClamping() {
        val file = File.createTempFile("voice", ".wav")
        WavWriter(file, 48000).use { it.write(floatArrayOf(0f, 2f, -2f, 0.5f), 4) }
        val b = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(52, b.capacity())
        assertEquals(44, b.getInt(4))
        assertEquals(48000, b.getInt(24))
        assertEquals(8, b.getInt(40))
        assertEquals(32767.toShort(), b.getShort(46))
        assertEquals((-32767).toShort(), b.getShort(48))
        file.delete()
    }
}
