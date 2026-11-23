package io.embodit.muyufish.platform

import io.embodit.muyufish.domain.TakePicker
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin

/**
 * One fish = one pitch (QA #2 q2-1), checked on the WHOLE sound (v0.1.3, QA #3 q3-1: the v0.1.2 test read only the
 * strongest peak of the first 150 ms and missed two small-fish takes whose body rang 3–5 semitones low). For every
 * shipped take of all three fish (hard and soft renders), from the energy spectrum of the full clip:
 *  - its peak (300–4000 Hz) is within ±1 semitone of the fish's pitch;
 *  - at least 50 % of its energy (≥ 100 Hz) lies within ±1 semitone of the fish's pitch;
 *  - its spectral centroid lies within ±2.5 semitones of the fish's pitch;
 * and across fish: small > mid > large, the pitch bands (with the ±5 % play jitter) and the centroid bands do not overlap.
 */
class PitchBandTest {
    private val raw = File("src/main/res/raw")
    private val sr = 48000
    private val n = 1 shl 17
    private val pitch = mapOf("small" to 1850.0, "mid" to 1150.0, "large" to 700.0)

    private fun read(name: String): DoubleArray {
        val b = File(raw, "$name.wav").readBytes()
        var p = 12
        while (p + 8 <= b.size) {
            val id = String(b, p, 4)
            val len = ByteBuffer.wrap(b, p + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (id == "data") {
                val bb = ByteBuffer.wrap(b, p + 8, len).order(ByteOrder.LITTLE_ENDIAN)
                return DoubleArray(len / 2) { bb.short / 32768.0 }
            }
            p += 8 + len
        }
        error("no data in $name")
    }

    /** Energy spectrum of the whole clip (zero-padded radix-2 FFT, n = 131072): |X[k]|², bin k = k × sr / n Hz. */
    private fun power(x: DoubleArray): DoubleArray {
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        for (i in 0 until minOf(x.size, n)) re[i] = x[i]
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { val t = re[i]; re[i] = re[j]; re[j] = t }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang)
            val wi = sin(ang)
            var i = 0
            while (i < n) {
                var cr = 1.0
                var ci = 0.0
                for (k in 0 until len / 2) {
                    val ar = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                    val ai = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k + len / 2] = re[i + k] - ar
                    im[i + k + len / 2] = im[i + k] - ai
                    re[i + k] += ar
                    im[i + k] += ai
                    val nr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = nr
                }
                i += len
            }
            len = len shl 1
        }
        return DoubleArray(n / 2) { re[it] * re[it] + im[it] * im[it] }
    }

    private fun hz(k: Int) = k.toDouble() * sr / n

    private fun bin(f: Double) = (f * n / sr).toInt()

    private fun semis(a: Double, b: Double) = 12 * ln(a / b) / ln(2.0)

    private class Take(val name: String, val peak: Double, val atPitch: Double, val centroid: Double)

    private fun analyse(name: String, f0: Double): Take {
        val s = power(read(name))
        val lo = bin(100.0)
        var total = 0.0
        var moment = 0.0
        for (k in lo until s.size) { total += s[k]; moment += s[k] * hz(k) }
        var band = 0.0
        for (k in bin(f0 * Math.pow(2.0, -1 / 12.0))..bin(f0 * Math.pow(2.0, 1 / 12.0))) band += s[k]
        var pk = bin(300.0)
        for (k in bin(300.0)..bin(4000.0)) if (s[k] > s[pk]) pk = k
        return Take(name, hz(pk), band / total, moment / total)
    }

    @Test fun eachFishIsOnePitchInItsWholeSoundAndTheFishDoNotOverlap() {
        val pitchBand = HashMap<String, Pair<Double, Double>>()
        val centroidBand = HashMap<String, Pair<Double, Double>>()
        for ((size, f0) in pitch) {
            val takes = (0 until SoundBank.takes(size)).flatMap { t -> listOf(true, false).map { hard -> analyse(SoundBank.name(size, t, hard), f0) } }
            for (t in takes) {
                println("PITCH ${t.name}: peak ${"%.0f".format(t.peak)} Hz (${"%+.2f".format(semis(t.peak, f0))} st), energy at pitch ${"%.2f".format(t.atPitch)}, centroid ${"%.0f".format(t.centroid)} Hz")
                assertTrue("${t.name} peak ${t.peak} Hz is ${semis(t.peak, f0)} st off $f0", kotlin.math.abs(semis(t.peak, f0)) <= 1.0)
                assertTrue("${t.name} only ${"%.2f".format(t.atPitch)} of its energy within ±1 st of $f0 Hz", t.atPitch >= 0.5)
                assertTrue("${t.name} centroid ${t.centroid} Hz is ${semis(t.centroid, f0)} st off $f0", kotlin.math.abs(semis(t.centroid, f0)) <= 2.5)
            }
            pitchBand[size] = takes.minOf { it.peak } * (1 - TakePicker.PITCH) to takes.maxOf { it.peak } * (1 + TakePicker.PITCH)
            centroidBand[size] = takes.minOf { it.centroid } to takes.maxOf { it.centroid }
        }
        for (bands in listOf(pitchBand, centroidBand)) {
            assertTrue("small ${bands["small"]} above mid ${bands["mid"]}", bands["small"]!!.first > bands["mid"]!!.second)
            assertTrue("mid ${bands["mid"]} above large ${bands["large"]}", bands["mid"]!!.first > bands["large"]!!.second)
        }
    }
}
