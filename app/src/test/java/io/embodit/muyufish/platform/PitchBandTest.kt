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
 * v0.1.2 (QA #2 q2-1「每只木鱼听着是同一件乐器；清 / 润 / 沉分得开」): analyses every shipped take (hard and soft) the
 * way the ear hears a struck block — its dominant mode in the first 150 ms, 300–4000 Hz — and checks that
 *  - all takes of one fish sit within ±1 semitone of that fish's median pitch;
 *  - the three fish are ordered small > mid > large and their bands do not overlap even with the ±5 % play jitter.
 */
class PitchBandTest {
    private val raw = File("src/main/res/raw")
    private val sr = 48000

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

    /** Dominant frequency (Hz) of the first 150 ms: a coarse 5 Hz scan, then a 0.5 Hz refine around the peak (Hann-windowed DFT). */
    private fun dominant(x: DoubleArray): Double {
        val n = minOf(x.size, sr * 15 / 100)
        val w = DoubleArray(n) { x[it] * (0.5 - 0.5 * cos(2 * PI * it / (n - 1))) }
        fun power(f: Double): Double {
            var re = 0.0
            var im = 0.0
            val k = 2 * PI * f / sr
            for (i in 0 until n) {
                re += w[i] * cos(k * i)
                im -= w[i] * sin(k * i)
            }
            return re * re + im * im
        }
        var best = 300.0
        var bp = -1.0
        var f = 300.0
        while (f <= 4000.0) {
            val p = power(f)
            if (p > bp) { bp = p; best = f }
            f += 5.0
        }
        var g = best - 5.0
        val hi = best + 5.0
        while (g <= hi) {
            val p = power(g)
            if (p > bp) { bp = p; best = g }
            g += 0.5
        }
        return best
    }

    private fun semis(a: Double, b: Double) = 12 * ln(a / b) / ln(2.0)

    @Test fun eachFishIsOnePitchAndTheFishDoNotOverlap() {
        val bands = HashMap<String, Pair<Double, Double>>()
        for (size in listOf("small", "mid", "large")) {
            val f = (0 until SoundBank.takes(size)).flatMap { n -> listOf(true, false).map { hard -> dominant(read(SoundBank.name(size, n, hard))) } }
            val median = f.sorted()[f.size / 2]
            val spread = f.map { semis(it, median) }
            println("PITCH $size median ${"%.1f".format(median)} Hz, takes ${f.map { "%.0f".format(it) }}, spread ${"%.2f".format(spread.min())}…${"%.2f".format(spread.max())} st")
            assertTrue("$size spread ${spread.map { "%.2f".format(it) }} st", spread.all { it in -1.0..1.0 })
            // the band a listener hears: every take × the ±5 % jitter
            bands[size] = f.min() * (1 - TakePicker.PITCH) to f.max() * (1 + TakePicker.PITCH)
        }
        val (sLo, _) = bands["small"]!!
        val (mLo, mHi) = bands["mid"]!!
        val (_, lHi) = bands["large"]!!
        assertTrue("small $sLo above mid $mHi", sLo > mHi)
        assertTrue("mid $mLo above large $lHi", mLo > lHi)
    }
}
