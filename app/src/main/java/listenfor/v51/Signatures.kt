package listenfor.v51

import kotlin.math.*
import listenfor.v5.TrainingFeatures

/** Causal 16 kHz extractor. The capture adapter supplies exclusive-end aligned PCM. */
internal object Signatures {
    const val BINS = 128

    data class Event(val hop: Long, val hit: Boolean, val vector: DoubleArray, val power: Double)

    data class Templates(val wave: List<DoubleArray>, val shape: List<DoubleArray>) : java.io.Serializable

    fun extract(x: DoubleArray): List<Event> = State().push(x)

    class State {
        private val re = DoubleArray(512)
        private val im = DoubleArray(512)
        private val spectrum = DoubleArray(257)
        private val floor = DoubleArray(BINS)
        private val ring = Array(24) { DoubleArray(BINS) }
        private val energy = DoubleArray(24)
        private val rise = DoubleArray(24)
        private val sections = intArrayOf(0, 8, 24, 64, 128)
        private val delays = intArrayOf(-4, -2, 0, 2, 4, 7)
        // Unconsumed samples, kept in one buffer so a packet allocates nothing here.
        private var x = DoubleArray(2048)
        private var held = 0
        private var last = -100L
        var frames = 0L
            private set

        private fun slot(hop: Long) = (hop % 24).toInt()

        fun push(pcm: DoubleArray): List<Event> {
            val n = held + pcm.size
            if (x.size < n) x = x.copyOf(n)
            pcm.copyInto(x, held)
            val events = mutableListOf<Event>()
            var offset = 0
            while (offset + 512 <= n) {
                val h = frames
                TrainingFeatures.spectrum(x, offset, re, im, spectrum)
                val i = slot(h)
                var sum = 0.0
                var contrast = 0.0
                for (group in 0 until 4) {
                    var current = 0.0
                    var background = 0.0
                    for (j in sections[group] until sections[group + 1]) {
                        val p = spectrum[j + 2]
                        if (h == 0L) floor[j] = p
                        floor[j] += .025 * (p - floor[j])
                        ring[i][j] = max(0.0, p - .8 * floor[j])
                        current += p
                        background += floor[j]
                    }
                    sum += current
                    contrast = max(contrast, ln((1e-13 + current) / (1e-13 + background)))
                }
                energy[i] = ln(1e-15 + sum)
                rise[i] = contrast
                if (h >= 15)
                    for (hit in listOf(true, false)) {
                        val c = h - if (hit) 7 else 2
                        if (hit) {
                            if (
                                c - last < 8 ||
                                    rise[slot(c)] < .55 ||
                                    rise[slot(c)] < rise[slot(c - 1)] ||
                                    rise[slot(c)] <= rise[slot(c + 1)] ||
                                    energy[slot(c)] -
                                        min(energy[slot(c - 3)], energy[slot(c - 4)]) < .32
                            )
                                continue
                            last = c
                        } else if (h % 4 != 0L || rise[slot(c)] < .08) continue
                        val q =
                            DoubleArray(BINS) { j ->
                                ring[slot(c)][j] + ring[slot(c + 1)][j] + ring[slot(c + 2)][j]
                            }
                        val total = q.sum()
                        if (total <= 1e-15 || (!hit && q.max() < .08 * total)) continue
                        val v = DoubleArray(2 * BINS + 6)
                        for (j in q.indices) {
                            val lo = max(0, j - 4)
                            val hi = min(BINS, j + 5)
                            var local = 0.0
                            for (k in lo until hi) local += q[k]
                            v[j] = (q[j] / total).pow(.35)
                            v[BINS + j] =
                                (max(0.0, q[j] - .72 * local / (hi - lo)) / total).pow(.45)
                        }
                        for (start in listOf(0, BINS)) {
                            var ss = 0.0
                            for (j in start until start + BINS) ss += v[j] * v[j]
                            val scale = max(1e-10, sqrt(ss))
                            for (j in start until start + BINS) v[j] /= scale
                        }
                        for ((j, d) in delays.withIndex()) {
                            val pos = if (hit) c + d else min(h, c + d)
                            v[2 * BINS + j] =
                                ((energy[slot(pos)] - energy[slot(c)]) / 6).coerceIn(-1.0, 1.0)
                        }
                        events.add(Event(h, hit, v, total))
                    }
                frames++
                offset += 160
            }
            held = n - offset
            x.copyInto(x, 0, offset, n)
            return events
        }
    }

    fun baseband(x: DoubleArray): DoubleArray {
        var previous = 0.0
        return DoubleArray(x.size / 4) { i ->
            val j = 4 * i
            val a = .125 * (x[j] + x[j + 3]) + .375 * (x[j + 1] + x[j + 2])
            val value = a - previous + .12 * a
            previous = a
            value
        }
    }

    /** Element [i] of baseband(x), without building the rest of it. */
    fun basebandAt(x: DoubleArray, i: Int): Double {
        val j = 4 * i
        val a = .125 * (x[j] + x[j + 3]) + .375 * (x[j + 1] + x[j + 2])
        val previous =
            if (i == 0) 0.0 else .125 * (x[j - 4] + x[j - 1]) + .375 * (x[j - 3] + x[j - 2])
        return a - previous + .12 * a
    }

    fun atom(a: DoubleArray, e: Event): DoubleArray = atom(e, a.size) { a[it] }

    /** The same atom read from the first [length] raw samples of [x]. */
    fun atom(x: DoubleArray, length: Int, e: Event): DoubleArray =
        atom(e, length / 4) { basebandAt(x, it) }

    private inline fun atom(e: Event, size: Int, at: (Int) -> Double): DoubleArray {
        val width = if (e.hit) 192 else 384
        val start =
            if (e.hit) {
                val c = ((e.hop - 7) * 40).toInt()
                var best = c
                var peak = abs(at(c))
                for (i in c + 1 until c + 160) {
                    val value = abs(at(i))
                    if (value > peak) {
                        best = i
                        peak = value
                    }
                }
                best - 24
            } else (e.hop * 40 + 128 - width - 24).toInt()
        return DoubleArray(width + 24) {
            val i = start + it
            if (i in 0 until size) at(i) else 0.0
        }
    }

    fun normalized(x: DoubleArray): DoubleArray {
        val mean = x.average()
        val norm = max(1e-12, sqrt(x.sumOf { (it - mean) * (it - mean) }))
        return DoubleArray(x.size) { (x[it] - mean) / norm }
    }

    fun teach(takes: List<DoubleArray>, knock: Boolean): Templates {
        require(takes.size >= 3)
        val waves = mutableListOf<DoubleArray>()
        val shapes = mutableListOf<DoubleArray>()
        for (x in takes.take(12)) {
            var previous = 0.0
            val low =
                DoubleArray(x.size) { i -> (.2 * x[i] + .8 * previous).also { previous = it } }
            for (audio in listOf(x, low)) {
                val y = DoubleArray(3200 + audio.size + 1600)
                audio.copyInto(y, 3200)
                val a = baseband(y)
                val sorted = extract(y).filter { it.hit == knock }.sortedByDescending { it.power }
                val kept = mutableListOf<Event>()
                for (e in sorted) {
                    if (e.power < .03 * sorted.first().power) break
                    if (kept.all { abs(it.hop - e.hop) >= 8 }) kept.add(e)
                    if (kept.size == 6) break
                }
                for (e in kept) {
                    val row = atom(a, e)
                    waves.add(normalized(row.copyOfRange(12, row.size - 12)))
                    shapes.add(e.vector)
                }
            }
        }
        require(waves.isNotEmpty())
        return Templates(waves, shapes)
    }

    fun dot(a: DoubleArray, b: DoubleArray, lo: Int = 0, hi: Int = a.size): Double {
        var s = 0.0
        for (i in lo until hi) s += a[i] * b[i]
        return s
    }

    fun shape(v: DoubleArray, refs: List<DoubleArray>): Double {
        var best = 0.0
        for (r in refs) {
            val spectrum = .32 * dot(v, r, 0, BINS) + .68 * dot(v, r, BINS, 2 * BINS)
            var error = 0.0
            for (i in 2 * BINS until v.size) error += abs(v[i] - r[i])
            best = max(best, spectrum * exp(-.38 * error / 6))
        }
        return best.coerceIn(0.0, 1.0)
    }

    /** Every alignment of an atom, normalized. One event's windows serve every profile. */
    fun windows(row: DoubleArray): List<DoubleArray> =
        List(25) { j -> normalized(row.copyOfRange(j, j + row.size - 24)) }

    fun coherence(windows: List<DoubleArray>, refs: List<DoubleArray>): Double {
        var best = 0.0
        for (q in windows) for (r in refs) best = max(best, abs(dot(q, r)))
        return best.coerceIn(0.0, 1.0)
    }
}
