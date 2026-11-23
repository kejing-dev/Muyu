package io.embodit.muyufish.domain.audio

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 16-bit PCM mono wav (JVM renders and the debug recorder). */
object WavWriter {
    fun writeMono16(file: File, x: FloatArray, sampleRate: Int, count: Int = x.size) {
        val data = ByteBuffer.allocate(44 + count * 2).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + count * 2).put("WAVE".toByteArray())
        data.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(sampleRate).putInt(sampleRate * 2).putShort(2).putShort(16)
        data.put("data".toByteArray()).putInt(count * 2)
        for (i in 0 until count) data.putShort((x[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort())
        file.parentFile?.mkdirs()
        file.writeBytes(data.array())
    }
}
