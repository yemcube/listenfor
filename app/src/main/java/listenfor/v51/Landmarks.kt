package listenfor.v51

import kotlin.math.*
import listenfor.v5.TrainingFeatures

/** The v4 tonal section matcher used as one input to v5.1. Generic G is unused for tones. */
internal object Landmarks {
    data class Frame(
        val rms: Double,
        val main: Int,
        val concentration: Double,
        val bands: DoubleArray,
        val primary: IntArray,
        val alternate: IntArray,
        val harmonic: Boolean,
    ) : java.io.Serializable

    data class Anchor(val offset: Int, val frame: Frame) : java.io.Serializable

    data class Print(val sections: List<List<Anchor>>) : java.io.Serializable

    private val broad = intArrayOf(2, 5, 9, 16, 28, 48, 80, 128, 224)
    private val octaves = intArrayOf(4, 16, 32, 64, 128, 224)

    /** Frame buffers. Each frame depends only on its own 512 samples. */
    class Framer {
        private val re = DoubleArray(512)
        private val im = DoubleArray(512)
        private val p = DoubleArray(257)

        fun frame(x: DoubleArray, start: Int): Frame {
            TrainingFeatures.spectrum(x, start, re, im, p)
            val bands = DoubleArray(8) { j -> (broad[j] until broad[j + 1]).sumOf { p[it] } }
            val sum = bands.sum().coerceAtLeast(1e-18)
            for (j in bands.indices) bands[j] = sqrt(bands[j] / sum)
            val primary = IntArray(5)
            val alt = IntArray(5)
            var strongest = 0
            for (j in 0..4) {
                val range = octaves[j] until octaves[j + 1]
                val total = range.sumOf { p[it] }
                val peaks =
                    range
                        .filter { p[it] > p[it - 1] && p[it] >= p[it + 1] }
                        .sortedByDescending { p[it] }
                fun code(k: Int?, part: Double, relative: Double): Int {
                    if (k == null || p[k] <= part * total || p[k] <= relative * sum) return 0
                    val a = ln(max(1e-24, p[k - 1]))
                    val b = ln(max(1e-24, p[k]))
                    val c = ln(max(1e-24, p[k + 1]))
                    val d = (.5 * (a - c) / min(-1e-12, a - 2 * b + c)).coerceIn(-.5, .5)
                    return floor(8 * (k + d) + .5).toInt()
                }
                val first = peaks.firstOrNull()
                if (first != null && (strongest == 0 || p[first] > p[strongest])) strongest = first
                primary[j] = code(first, .12, .001)
                alt[j] = code(peaks.getOrNull(1), .06, .0003)
            }
            val base = primary.filter { it > 0 }.minOrNull() ?: 1000000
            val harmonic =
                primary.count {
                    it > 0 && abs(it - base * round(it.toDouble() / base)) <= max(3.0, .012 * it)
                } >= 3
            val energy = (start until start + 512).sumOf { x[it] * x[it] }
            return Frame(
                sqrt(energy / 512),
                strongest,
                p[strongest] / sum,
                bands,
                primary,
                alt,
                harmonic,
            )
        }
    }

    fun frames(x: DoubleArray): List<Frame> {
        val framer = Framer()
        val result = mutableListOf<Frame>()
        var start = 0
        while (start + 512 <= x.size) {
            result.add(framer.frame(x, start))
            start += 320
        }
        return result
    }

    fun teach(x: DoubleArray): Print {
        val f = frames(x.copyOf(max(x.size, 512 + 320 * 35)))
        val energy =
            DoubleArray(f.size - 35) { i -> (i until i + 36).sumOf { f[it].rms * f[it].rms } }
        fun section(s: Int): List<Anchor> {
            val maxRms = (s until s + 36).maxOf { f[it].rms }
            if (maxRms < .00018) return emptyList()
            return (0 until 36 step 6)
                .map { j ->
                    val i = (j until j + 6).maxBy { f[s + it].rms * f[s + it].concentration }
                    Anchor(i, f[s + i])
                }
                .filter { it.frame.rms >= .07 * maxRms && it.frame.concentration >= .055 }
        }
        val best = energy.indices.maxBy { energy[it] }
        if (energy.size > 32) {
            val s = (0 until energy.size - 32).maxBy { min(energy[it], energy[it + 32]) }
            if (min(energy[s], energy[s + 32]) >= .14 * energy[best]) {
                val a = section(s)
                val b = section(s + 32)
                if (a.size >= 3 && b.size >= 3) return Print(listOf(a, b))
            }
        }
        return Print(listOf(section(best)))
    }

    fun section(anchors: List<Anchor>, frames: List<Frame>, window: Int): Double {
        if (anchors.size < 3) return 0.0
        var peak = 0.0
        for (offset in 0..12) {
            val start = window + offset
            var votes = 0.0
            var links = 0
            var previous = false
            for (ref in anchors) {
                val a = ref.frame
                var best = 0.0
                var matched = false
                for (k in
                    max(start, start + ref.offset - 1)..min(window + 47, start + ref.offset + 1)) {
                    val b = frames[k]
                    if (b.rms < .00018 || b.concentration < .035) continue
                    var exact = 0
                    var eligible = 0
                    var foreground = false
                    val primary = abs(a.main - b.main) <= 1
                    for (j in 0..4) {
                        val code = a.primary[j]
                        if (code <= 0) continue
                        eligible++
                        val tol = max(if (primary) 2.0 else 4.0, min(12.0, .007 * code))
                        if (min(abs(code - b.primary[j]), abs(code - b.alternate[j])) <= tol)
                            exact++
                        if (abs(b.main - code / 8.0) <= .85) foreground = true
                    }
                    if (exact == 0) continue
                    matched = true
                    val pure =
                        eligible == 1 &&
                            primary &&
                            b.concentration >= max(.12, .4 * a.concentration)
                    var score =
                        .56 * min(1.0, exact.toDouble() / min(eligible, 3)) +
                            (if (exact >= 2 || pure) .19 else 0.0) +
                            (if (foreground) .25 else 0.0)
                    if (a.harmonic) {
                        score *=
                            ((Signatures.dot(a.bands, b.bands) - .55) / .38).coerceIn(0.0, 1.0) *
                                (if (primary) 1.0 else .82)
                    }
                    best = max(best, score)
                }
                votes += min(1.0, best)
                if (previous && matched) links++
                previous = matched
            }
            peak = max(peak, .35 * links / (anchors.size - 1) + .65 * votes / anchors.size)
        }
        return peak
    }
}
