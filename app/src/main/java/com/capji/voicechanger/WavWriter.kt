package com.capji.voicechanger

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 16-bit mono WAV file written incrementally. */
class WavWriter(val file: File, private val sampleRate: Int) : Closeable {
    private val out = RandomAccessFile(file, "rw")
    private var dataBytes = 0

    init {
        out.setLength(0)
        writeHeader()
    }

    fun write(samples: FloatArray, count: Int) {
        val buffer = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until count) buffer.putShort((samples[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort())
        out.write(buffer.array())
        dataBytes += count * 2
    }

    override fun close() {
        out.seek(0)
        writeHeader()
        out.close()
    }

    private fun writeHeader() {
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()).putInt(36 + dataBytes).put("WAVE".toByteArray())
        h.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
        h.putInt(sampleRate).putInt(sampleRate * 2).putShort(2).putShort(16)
        h.put("data".toByteArray()).putInt(dataBytes)
        out.write(h.array())
    }
}
