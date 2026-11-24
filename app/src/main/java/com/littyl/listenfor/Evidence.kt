package com.littyl.listenfor

import kotlin.math.*

/** Reusable radix-2 FFT workspace. Both gates use unnormalized, one-sided power. */
private class Spectrum(val size: Int, length: Int) {
    val hann = DoubleArray(length) { .5 - .5 * cos(2 * PI * it / (length - 1)) }
    val real = DoubleArray(size)
    val imag = DoubleArray(size)
    val cosine = DoubleArray(size / 2) { cos(-2 * PI * it / size) }
    val sine = DoubleArray(size / 2) { sin(-2 * PI * it / size) }
    val reversed =
        IntArray(size) { Integer.reverse(it) ushr (32 - Integer.numberOfTrailingZeros(size)) }

    fun power(x: FloatArray, offset: Int): DoubleArray {
        for (i in real.indices) {
            real[reversed[i]] = if (i < hann.size) x[offset + i] * hann[i] else 0.0
        }
        imag.fill(0.0)
        var span = 2
        while (span <= size) {
            val half = span / 2
            for (base in 0 until size step span) {
                for (j in 0 until half) {
                    val a = base + j
                    val b = a + half
                    val k = j * (size / span)
                    val r = real[b] * cosine[k] - imag[b] * sine[k]
                    val z = real[b] * sine[k] + imag[b] * cosine[k]
                    real[b] = real[a] - r
                    imag[b] = imag[a] - z
                    real[a] += r
                    imag[a] += z
                }
            }
            span *= 2
        }
        for (i in 0..size / 2) real[i] = real[i] * real[i] + imag[i] * imag[i]
        return real
    }
}

internal data class Evidence(
    val rises: List<Int>,
    val tonal: Boolean,
    val pair: Float,
    val bellStart: Int = 0,
    val bellEnd: Int = 0,
)

internal class EvidenceGates {
    private val bell = Spectrum(512, 400)
    private val impact = Spectrum(256, 256)
    private val edges = intArrayOf(1, 3, 5, 8, 12, 18, 27, 40, 61, 90, 129)

    private fun median(data: DoubleArray, start: Int, count: Int): Double {
        val sorted = data.copyOfRange(start, start + count).apply { sort() }
        return (sorted[count / 2 - 1] + sorted[count / 2]) / 2
    }

    fun evaluate(x: FloatArray): Evidence {
        val span = tonal(x)
        return Evidence(rises(x), span != null, weight(x), span?.first ?: 0, span?.last ?: 0)
    }

    private fun rises(x: FloatArray): List<Int> {
        val rms =
            DoubleArray(97) { p ->
                sqrt((0 until 160).sumOf { x[p * 160 + it].toDouble().pow(2) } / 160 + 1e-12)
            }
        val floor = rms.max() * .09
        var lastCandidate = -20
        var lastPeak = -20
        val group = mutableListOf<Int>()
        var found = emptyList<Int>()
        fun finishGroup() {
            if (group.size in 2..5 && group.last() >= 48) found = group.toList()
        }
        for (p in 5 until rms.size) {
            if (rms[p] <= 1.65 * median(rms, p - 5, 4) || rms[p] < floor) continue
            if (p - lastCandidate > 1 && p - lastPeak >= 8) {
                if (p - lastPeak !in 10..70) {
                    finishGroup()
                    group.clear()
                }
                group.add(p)
                lastPeak = p
            }
            lastCandidate = p
        }
        finishGroup()
        return found
    }

    private fun tonal(x: FloatArray): IntRange? {
        val frames = 1 + (x.size - 400) / 160
        val total = DoubleArray(frames)
        val band = DoubleArray(frames)
        val peak = DoubleArray(frames)
        for (p in 0 until frames) {
            val power = bell.power(x, p * 160)
            for (k in 0..256) {
                total[p] += power[k]
                if (k in 8..112) {
                    band[p] += power[k]
                    peak[p] = max(peak[p], power[k])
                }
            }
        }
        val floor = .02 * (total.max() + 1e-14)
        val tonal =
            BooleanArray(frames) { peak[it] > .17 * (total[it] + 1e-14) && band[it] > floor }
        val groups =
            (32..frames - 15).filter { start -> (start until start + 15).count { tonal[it] } >= 11 }
        if (groups.isEmpty()) return null
        val first = (groups.first() until groups.first() + 15).first { tonal[it] }
        val last = (groups.last() until groups.last() + 15).last { tonal[it] }
        return first * 160..last * 160 + 400
    }

    private data class Shape(
        val spectrum: DoubleArray,
        val bass: Double,
        val attack: Double,
        val decay: Double,
        val pulse: DoubleArray,
    )

    private fun weight(x: FloatArray): Float {
        val frames = 1 + (x.size - 256) / 80
        val bands = Array(frames) { DoubleArray(10) }
        val env = DoubleArray(frames)
        for (p in 0 until frames) {
            val power = impact.power(x, p * 80)
            for (b in 0 until 10) for (k in edges[b] until edges[b + 1]) bands[p][b] += power[k]
            env[p] = sqrt((0..5).sumOf { bands[p][it] } + 1e-12)
        }
        val floor = .065 * env.max()
        val candidates =
            (12 until frames - 10)
                .filter { p ->
                    env[p] > floor &&
                        (p - 3..p + 3).all { env[p] >= env[it] } &&
                        env[p] > 2 * median(env, p - 12, 8)
                }
                .sortedByDescending { env[it] }
        val kept = mutableListOf<Int>()
        for (p in candidates) {
            if (kept.all { abs(it - p) >= 14 }) kept.add(p)
            if (kept.size == 10) break
        }
        kept.sort()
        fun shape(p: Int): Shape {
            val diff =
                DoubleArray(10) { k ->
                    max(
                        0.0,
                        (p - 1..p + 3).sumOf { bands[it][k] } / 5 -
                            (p - 12..p - 6).sumOf { bands[it][k] } / 7,
                    )
                }
            val total = diff.sum() + 1e-12
            val pulse =
                DoubleArray(128) { n ->
                    (0..4).sumOf { x[80 * p - 32 + 5 * n + it].toDouble() } / 5
                }
            val mean = pulse.average()
            for (i in pulse.indices) pulse[i] -= mean
            return Shape(
                DoubleArray(10) { sqrt(diff[it] / total) },
                (0..4).sumOf { diff[it] } / total,
                env[p] / (median(env, p - 12, 8) + 1e-6),
                env[p] / ((p + 5..p + 9).sumOf { env[it] } / 5 + 1e-6),
                pulse,
            )
        }

        var best = -1.0
        var weight = 0f
        for ((i, j) in kept.zipWithNext()) {
            if (j - i !in 20..140 || j < 76) continue
            val a = shape(i)
            val b = shape(j)
            val sim = (0..9).sumOf { a.spectrum[it] * b.spectrum[it] }.coerceIn(0.0, 1.0)
            val balance = min(env[i], env[j]) / max(env[i], env[j])
            val attack = (log2(max(1.0, min(a.attack, b.attack))) / 5).coerceAtMost(1.0)
            val decay = (log2(max(1.0, min(a.decay, b.decay))) / 4).coerceAtMost(1.0)
            val norm = sqrt(a.pulse.sumOf { it * it } * b.pulse.sumOf { it * it }) + 1e-12
            val corr =
                (-32..32).maxOf { lag ->
                    abs(
                        (max(0, -lag) until min(128, 128 - lag)).sumOf {
                            a.pulse[it] * b.pulse[it + lag]
                        }
                    )
                } / norm
            val quality =
                (.1 + corr) *
                    sim.pow(4) *
                    sqrt(min(a.bass, b.bass) * balance) *
                    (.1 + attack) *
                    (.2 + decay)
            if (quality > best) {
                best = quality
                weight = sim.toFloat().pow(16) * min(1.0, corr).toFloat()
            }
        }
        return weight
    }
}
