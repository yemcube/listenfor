package com.littyl.listenfor

import kotlin.math.*

internal const val TONAL_CUT = .84
internal const val KNOCK_CUT = .87
private const val FFT = 512
private const val STEP = 320
private const val SPAN = 36
private val hann = DoubleArray(FFT) { .5 - .5 * cos(2 * PI * it / (FFT - 1)) }
private val bands = intArrayOf(2, 5, 9, 16, 28, 48, 80, 128, 224)
private val octaveEdges = intArrayOf(4, 16, 32, 64, 128, 224)
private val bitReverse = IntArray(FFT) { Integer.reverse(it) ushr 23 }
private val reTwiddle = DoubleArray(FFT / 2) { cos(-2 * PI * it / FFT) }
private val imTwiddle = DoubleArray(FFT / 2) { sin(-2 * PI * it / FFT) }

internal data class Spectrum(
    val rms: Double,
    val first: Int,
    val concentration: Double,
    val resonance: DoubleArray,
    val octave: IntArray,
    val alternate: IntArray,
)

internal fun spectrum(x: FloatArray, offset: Int): Spectrum {
    val re = DoubleArray(FFT)
    val im = DoubleArray(FFT)
    var energy = 0.0
    for (i in 0 until FFT) {
        val v = x[offset + i].toDouble()
        energy += v * v
        re[bitReverse[i]] = v * hann[i]
    }
    var width = 2
    while (width <= FFT) {
        val half = width / 2
        for (base in 0 until FFT step width) for (j in 0 until half) {
            val a = base + j
            val b = a + half
            val k = j * FFT / width
            val r = re[b] * reTwiddle[k] - im[b] * imTwiddle[k]
            val t = re[b] * imTwiddle[k] + im[b] * reTwiddle[k]
            re[b] = re[a] - r
            im[b] = im[a] - t
            re[a] += r
            im[a] += t
        }
        width *= 2
    }
    for (i in 0..224) re[i] = re[i] * re[i] + im[i] * im[i]
    val shape = DoubleArray(8) { b -> (bands[b] until bands[b + 1]).sumOf { re[it] } }
    val total = shape.sum().coerceAtLeast(1e-18)
    for (i in shape.indices) shape[i] = sqrt(shape[i] / total)
    val octave = IntArray(5)
    val alternate = IntArray(5)
    var first = 0
    for (band in octave.indices) {
        var top = 0
        var runnerUp = 0
        var sum = 0.0
        for (i in octaveEdges[band] until octaveEdges[band + 1]) {
            sum += re[i]
            if (re[i] <= re[i - 1] || re[i] < re[i + 1]) continue
            if (top == 0 || re[i] > re[top]) {
                runnerUp = top
                top = i
            } else if (runnerUp == 0 || re[i] > re[runnerUp]) runnerUp = i
        }
        if (top != 0 && (first == 0 || re[top] > re[first])) first = top
        fun code(i: Int, bandFraction: Double, totalFraction: Double): Int {
            if (i == 0 || re[i] <= bandFraction * sum || re[i] <= totalFraction * total) return 0
            val left = ln(max(re[i - 1], 1e-24))
            val mid = ln(max(re[i], 1e-24))
            val right = ln(max(re[i + 1], 1e-24))
            val delta =
                (.5 * (left - right) / min(left - 2 * mid + right, -1e-12)).coerceIn(-.5, .5)
            return floor(8 * (i + delta) + .5).toInt()
        }
        octave[band] = code(top, .12, .001)
        alternate[band] = code(runnerUp, .06, .0003)
    }
    return Spectrum(sqrt(energy / FFT), first, re[first] / total, shape, octave, alternate)
}

internal data class Anchor(val offset: Int, val frame: Spectrum) {
    val harmonic: Boolean =
        frame.octave
            .filter { it > 0 }
            .let { codes ->
                val base = codes.minOrNull() ?: 1
                codes.count {
                    abs(it - base * round(it.toDouble() / base)) <= max(3.0, .012 * it)
                } >= 3
            }
}

internal class SoundPrint(
    val knock: Boolean,
    val anchors: List<Anchor>,
    val tail: SoundPrint? = null,
) {
    // Probe the index with observed peaks and their actual time separation. Adjacent
    // coarse frequency cells cover pitch interpolation jitter. The matcher also
    // checks the finer per-band tolerances before it gives an anchor a vote.
    val landmarks =
        anchors.zipWithNext { a, b ->
            buildSet {
                for (u in a.frame.octave.filter { it > 0 }) for (v in
                    b.frame.octave.filter { it > 0 }) {
                    val delta = b.offset - a.offset
                    for (i in max(0, u - 12) / 16..(u + 12) / 16) for (j in
                        max(0, v - 12) / 16..(v + 12) / 16) for (dt in delta - 2..delta + 2) add(
                        landmark(i, j, dt)
                    )
                }
            }
        }
}

private fun landmark(low: Int, high: Int, delta: Int) = (low shl 17) or (high shl 6) or (delta + 2)

internal fun soundPrint(pcm: ShortArray, knock: Boolean): SoundPrint {
    val input =
        FloatArray(maxOf(pcm.size, FFT + (SPAN - 1) * STEP)) {
            if (it < pcm.size) pcm[it] / 32768f else 0f
        }
    val frames = Array(1 + (input.size - FFT) / STEP) { spectrum(input, it * STEP) }
    val energy =
        DoubleArray(frames.size - SPAN + 1) { s ->
            (s until s + SPAN).sumOf { frames[it].rms.pow(2) }
        }
    val best = energy.indices.maxBy { energy[it] }
    fun section(start: Int) = makePrint(frames.copyOfRange(start, start + SPAN), knock)
    if (!knock && energy.size > 32) {
        val start = (0 until energy.size - 32).maxBy { min(energy[it], energy[it + 32]) }
        if (min(energy[start], energy[start + 32]) >= .14 * energy[best]) {
            val first = section(start)
            val tail = section(start + 32)
            if (first.anchors.size >= 3 && tail.anchors.size >= 3)
                return SoundPrint(false, first.anchors, tail)
        }
    }
    return section(best)
}

private fun makePrint(f: Array<Spectrum>, knock: Boolean): SoundPrint {
    val peak = f.maxOf { it.rms }
    if (peak < .00018) return SoundPrint(knock, emptyList())
    val chosen = mutableListOf<Int>()
    if (knock) {
        for (i in f.indices.sortedByDescending { f[it].rms }) {
            if (chosen.size == 4 || f[i].rms < .14 * peak) break
            if (
                chosen.all { abs(i - it) >= 5 } &&
                    f[i].rms >= 1.4 * (maxOf(0, i - 3)..i).minOf { f[it].rms }
            )
                chosen.add(i)
        }
        chosen.sort()
    } else {
        for (block in 0 until SPAN step 6) {
            val i = (block until block + 6).maxBy { f[it].rms * f[it].concentration }
            if (f[i].rms >= .07 * peak && f[i].concentration >= .055) chosen.add(i)
        }
    }
    return SoundPrint(knock, chosen.map { Anchor(it, f[it]) })
}

internal fun printScore(print: SoundPrint, f: Array<Spectrum>, generic: Double): Double {
    val anchors = print.anchors
    val knock = print.knock
    if (anchors.size < (if (knock) 2 else 3) || (knock && generic < .30)) return 0.0
    var highest = 0.0
    for (s in 0..f.size - SPAN) {
        var votes = 0.0
        var links = 0
        var previous = -1
        var previousTime = 0
        for ((j, a) in anchors.withIndex()) {
            var best = 0.0
            var matched = -1
            var matchedTime = 0
            val radius = if (knock) 2 else 1
            for (k in maxOf(s, s + a.offset - radius)..minOf(f.lastIndex, s + a.offset + radius)) {
                val b = f[k]
                if (b.rms < .00018) continue
                if (knock) {
                    if (k < 2 || b.rms < 1.5 * min(f[k - 1].rms, f[k - 2].rms)) continue
                    val sim = b.resonance.indices.sumOf { a.frame.resonance[it] * b.resonance[it] }
                    best = max(best, (sim - .72) / .28)
                } else if (b.concentration >= .035) {
                    var exact = 0
                    var eligible = 0
                    val primary = abs(a.frame.first - b.first) <= 1
                    var foreground = false
                    for (band in b.octave.indices) {
                        val ref = a.frame.octave[band]
                        if (ref == 0) continue
                        eligible++
                        if (abs(b.first - ref / 8.0) <= .85) foreground = true
                        val tolerance = max(if (primary) 2.0 else 4.0, min(12.0, .007 * ref))
                        if (
                            min(abs(ref - b.octave[band]), abs(ref - b.alternate[band])) <=
                                tolerance
                        ) {
                            exact++
                            matched =
                                if (abs(ref - b.octave[band]) <= tolerance) b.octave[band]
                                else b.alternate[band]
                            matchedTime = k
                        }
                    }
                    if (exact > 0) {
                        val coverage = min(1.0, exact.toDouble() / min(eligible, 3))
                        val pure =
                            eligible == 1 &&
                                primary &&
                                b.concentration >= max(.12, .4 * a.frame.concentration)
                        var spectral =
                            .56 * coverage +
                                (if (exact >= 2 || pure) .19 else 0.0) +
                                (if (foreground) .25 else 0.0)
                        if (a.harmonic) {
                            val shape =
                                b.resonance.indices.sumOf {
                                    b.resonance[it] * a.frame.resonance[it]
                                }
                            spectral *=
                                ((shape - .55) / .38).coerceIn(0.0, 1.0) *
                                    (if (primary) 1.0 else .82)
                        }
                        best = max(best, spectral)
                    }
                }
            }
            votes += best.coerceIn(0.0, 1.0)
            if (
                j > 0 &&
                    previous >= 0 &&
                    matched >= 0 &&
                    landmark(previous / 16, matched / 16, matchedTime - previousTime) in
                        print.landmarks[j - 1]
            )
                links++
            previous = matched
            previousTime = matchedTime
        }
        val score =
            if (knock) .8 * votes / anchors.size + .2 * min(1.0, generic / .65)
            else .35 * links / (anchors.size - 1) + .65 * votes / anchors.size
        highest = max(highest, score)
    }
    return highest
}

internal data class PersonalSound(
    val name: String,
    val enrolled: List<SoundPrint>,
    val wrong: List<SoundPrint>,
) {
    val threshold = if (enrolled.first().knock) KNOCK_CUT else TONAL_CUT
}

internal class PersonalDetector {
    private var previous: Array<Spectrum>? = null
    private val featuresByHop = ArrayDeque<Array<Spectrum>>()
    private val states = mutableMapOf<PersonalSound, AlertState>()

    fun extend(
        frame: Decision,
        pcm: FloatArray,
        profiles: List<PersonalSound>,
        offset: (String) -> Float = { 0f },
    ): Decision {
        states.keys.retainAll(profiles.toSet())
        if (profiles.isEmpty()) {
            featuresByHop.clear()
            previous = null
            return frame
        }
        val old = previous
        val features =
            Array(48) { i -> if (old != null && i < 40) old[i + 8] else spectrum(pcm, i * STEP) }
        previous = features
        val delayed = if (featuresByHop.size == 4) featuresByHop.removeFirst() else null
        featuresByHop.addLast(features)
        val cuts = profiles.map { (it.threshold + offset(it.name)).coerceIn(.01, 1.0) }
        val extra =
            profiles.mapIndexed { index, profile ->
                fun best(items: List<SoundPrint>) =
                    items.maxOfOrNull { print ->
                        val tail = print.tail
                        if (tail == null) printScore(print, features, frame.scores[0].toDouble())
                        else if (delayed == null) 0.0
                        else sqrt(printScore(print, delayed, 0.0) * printScore(tail, features, 0.0))
                    } ?: 0.0
                val score =
                    max(0.0, best(profile.enrolled) - max(0.0, best(profile.wrong) - .60)).toFloat()
                val fire =
                    states.getOrPut(profile) { AlertState() }.update(frame.end, score, cuts[index])
                Detection(profile.name, score, fire)
            }
        return frame.copy(
            heard = frame.heard + extra.filterIndexed { i, hit -> hit.confidence >= cuts[i] },
            scores = frame.scores + extra.map { it.confidence }.toFloatArray(),
            thresholds = frame.thresholds + cuts.toDoubleArray(),
            labels = frame.labels + extra.map { it.name },
        )
    }
}
