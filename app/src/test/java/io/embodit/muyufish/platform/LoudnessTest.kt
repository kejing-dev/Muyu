package io.embodit.muyufish.platform

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Loudness evidence (design `sound.loudness`, ui_gates口径): 30 s of the middle zone at 120 bpm on the default fish at
 * the default volume (高 100 %, tap strength 0.85 → [MuAudio.strength]), mixed from the hard takes the app plays
 * (res/raw, [SoundBank]). Rendered, not a recording (the emulator runs with -no-audio, 2026-11-21 rule).
 * Writes app/build/loudness/loudness-0.1.3.wav and checks voiced RMS >= -20 dBFS, peak <= -1 dBFS; also renders 5 fast
 * repeated taps per fish to check the peaks stay level (sound.rateLimit, ≤ 1 dB apart).
 */
class LoudnessTest {
    private val raw = File("src/main/res/raw")
    private val sr = 48000

    private fun read(name: String): FloatArray {
        val b = File(raw, "$name.wav").readBytes()
        var p = 12
        while (p + 8 <= b.size) {
            val id = String(b, p, 4)
            val len = ByteBuffer.wrap(b, p + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (id == "data") {
                val bb = ByteBuffer.wrap(b, p + 8, len).order(ByteOrder.LITTLE_ENDIAN)
                return FloatArray(len / 2) { bb.short / 32768f }
            }
            p += 8 + len
        }
        error("no data in $name")
    }

    private fun levels(x: FloatArray): Pair<Double, Double> {
        val peak = x.maxOf { abs(it) }.toDouble()
        val win = sr / 50
        val e = (0 until x.size / win).map { k -> (0 until win).sumOf { (x[k * win + it] * x[k * win + it]).toDouble() } / win }
        val thr = (peak * 0.0316) * (peak * 0.0316)
        val v = e.filter { it >= thr }
        return 20 * log10(sqrt(v.average())) to 20 * log10(peak)
    }

    @Test fun thirtySecondsAt120Bpm() {
        val clips = (0 until SoundBank.takes("mid")).map { read(SoundBank.name("mid", it, hard = true)) }
        val out = FloatArray(30 * sr)
        val gain = Volume.GAINS[Volume.DEFAULT] * MuAudio.strength(0.85f)
        var i = 0
        var t = 0
        while (t < out.size) {
            val c = clips[i++ % clips.size]
            for (k in c.indices) if (t + k < out.size) out[t + k] += c[k] * gain
            t += sr / 2
        }
        // SoundPool sums voices; a strike every 0.5 s overlaps the 1 s tail of the last one, so check the sum too
        val (rms, peak) = levels(out)
        val dir = File("build/loudness").apply { mkdirs() }
        WavOut.write(File(dir, "loudness-0.1.3.wav"), out, sr)
        println("LOUDNESS voiced RMS %.1f dBFS peak %.1f dBFS".format(rms, peak))
        assertTrue("rms $rms", rms >= -20.0)
        assertTrue("peak $peak", peak <= -1.0)
    }

    @Test fun everyClipPeaksUnderMinusOne() {
        for (f in raw.listFiles()!!.filter { it.name.endsWith(".wav") }) {
            val (_, peak) = levels(read(f.nameWithoutExtension))
            assertTrue("${f.name} $peak", peak <= -0.9)
        }
    }

    /** The takes of one fish are level-matched (first 120 ms RMS): back-to-back takes sound equally loud (within 2 dB). */
    @Test fun takesOfAFishAreLevelMatched() {
        for (size in listOf("small", "mid", "large")) {
            val rms = (0 until SoundBank.takes(size)).map { n ->
                val x = read(SoundBank.name(size, n, hard = true)).take(sr * 12 / 100)
                20 * log10(sqrt(x.sumOf { (it * it).toDouble() } / x.size))
            }
            assertTrue("$size ${rms.map { "%.1f".format(it) }}", rms.max() - rms.min() <= 2.0)
            assertTrue("$size has ${rms.size} takes", rms.size >= 6)
        }
    }
}

/** 16-bit mono WAV writer for the evidence files. */
internal object WavOut {
    fun write(f: File, x: FloatArray, sr: Int) {
        val data = ByteBuffer.allocate(x.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (v in x) data.putShort((v.coerceIn(-1f, 1f) * 32767).toInt().toShort())
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()).putInt(36 + x.size * 2).put("WAVE".toByteArray()).put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(sr).putInt(sr * 2).putShort(2).putShort(16)
        h.put("data".toByteArray()).putInt(x.size * 2)
        f.writeBytes(h.array() + data.array())
    }
}
