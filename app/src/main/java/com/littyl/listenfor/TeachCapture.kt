package com.littyl.listenfor

import java.io.File
import kotlin.math.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

internal data class FoundSound(
    val start: Int,
    val end: Int,
    val quality: SampleQuality,
    val bars: FloatArray,
)

internal fun locateSound(
    pcm: ShortArray,
    knock: Boolean,
    group: ((Int, Int) -> Unit)? = null,
): FoundSound {
    val cell = 320
    val bars =
        FloatArray(96) { i ->
            val from = i * pcm.size / 96
            val to = (i + 1) * pcm.size / 96
            sqrt((from until to).sumOf { pcm[it].toDouble().pow(2) } / max(1, to - from)).toFloat()
        }
    val peakBar = bars.maxOrNull()?.coerceAtLeast(1f) ?: 1f
    for (i in bars.indices) bars[i] = sqrt(bars[i] / peakBar)
    val x = FloatArray(pcm.size) { pcm[it] / 32768f }
    val frames = Array(max(0, 1 + Math.floorDiv(x.size - 512, cell))) { spectrum(x, it * cell) }
    if (frames.isEmpty()) return FoundSound(0, pcm.size, SampleQuality.Quiet, bars)
    val floor = frames.map { it.rms }.sorted()[frames.size / 5]
    val ambientTone = frames.map { it.concentration }.sorted()[frames.size / 2]
    val peak = frames.maxOf { it.rms }
    var best = 0.0
    var first = 0
    var last = 0
    var start = 0
    var end = -100
    var weight = 0.0
    fun consider() {
        if (weight > 0 && group != null)
            group(max(0, (start - 5) * cell), min(pcm.size, (end + 9) * cell + 512))
        if (weight > best) {
            best = weight
            first = start
            last = end
        }
    }
    frames.forEachIndexed { i, f ->
        val newTone =
            !knock &&
                i >= 2 &&
                f.concentration > max(.13, 1.8 * ambientTone) &&
                abs(f.first - frames[i - 1].first) <= 1 &&
                abs(f.first - frames[i - 2].first) <= 1
        val active =
            f.rms > max(.0008, .045 * peak) && (f.rms > 1.9 * floor || (newTone && f.rms > floor))
        if (active) {
            if (i - end > 20 || i - start >= 240) {
                consider()
                start = i
                weight = 0.0
            }
            weight += sqrt(f.rms) * (if (knock) 1.0 else 1 + 4 * f.concentration)
            end = i
        }
    }
    consider()
    val from = max(0, (first - 5) * cell)
    val to = min(pcm.size, (last + 9) * cell + 512)
    val quality =
        when {
            peak < .0016 || pcm.size < RATE / 3 -> SampleQuality.Quiet
            best == 0.0 -> SampleQuality.Noise
            else -> {
                if (recognizableExample(pcm.copyOfRange(from, to), knock)) SampleQuality.Good
                else SampleQuality.Noise
            }
        }
    return FoundSound(from, to, quality, bars)
}

internal fun recognizableExample(pcm: ShortArray, knock: Boolean): Boolean {
    val padded = DoubleArray(3200 + pcm.size + 1600)
    for (i in pcm.indices) padded[i + 3200] = pcm[i] / 32768.0
    return listenfor.v51.Signatures.extract(padded).any { it.hit == knock } &&
        (knock ||
            listenfor.v51.Landmarks.teach(DoubleArray(pcm.size) { pcm[it] / 32768.0 })
                .sections
                .any { it.size >= 3 })
}

internal class PrivateRecorder(private val app: ListenFor) {
    @Volatile private var finishRequested = false
    val level = MutableStateFlow(0f)

    fun finish() {
        finishRequested = true
    }

    suspend fun capture(file: File, alone: Boolean, knock: Boolean): Pair<FoundSound, Int> =
        withContext(Dispatchers.IO) {
            finishRequested = false
            val limit = RATE * (if (alone) 60 else 8)
            val samples = ShortArray(limit)
            var size = 0
            var lastActive = -1
            var floor = .0008
            app.microphone.read({}) { packet ->
                val n = min(limit - size, packet.size)
                packet.copyInto(samples, size, 0, n)
                size += n
                val rms = rms(packet)
                level.value = meterLevel(packet)
                if (rms > max(.0018, 3 * floor)) lastActive = size
                floor += (rms - floor) * (if (rms > floor) .008 else .15)
                !finishRequested &&
                    size < limit &&
                    (alone || lastActive < 0 || size - lastActive < RATE)
            }
            val all = samples.copyOf(size)
            val found = locateSound(all, knock)
            saveWav(file, all.copyOfRange(found.start, found.end))
            found to size
        }
}
