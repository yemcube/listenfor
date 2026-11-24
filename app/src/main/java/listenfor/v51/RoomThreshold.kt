package listenfor.v51

import java.util.ArrayDeque
import kotlin.math.*

/** Per route and profile. Serialize completed maxima, partial exposure and peak, never PCM. */
class RoomThreshold(
    val global: Double,
    history: List<Double> = emptyList(),
    partialSamples: Int = 0,
    partialPeak: Double = 0.0,
) {
    private val maxima = ArrayDeque<Double>(history.takeLast(2880))
    var cut = global
        private set

    var status = "warmup"
        private set

    var samples = partialSamples
        private set

    var peak = partialPeak
        private set

    init {
        require(samples in 0 until 480000 && peak in 0.0..1.0 && history.all { it in 0.0..1.0 })
        fit()
    }

    fun history(): List<Double> = maxima.toList()

    fun addBlock(score: Double) {
        require(score.isFinite() && score in 0.0..1.0)
        if (maxima.size == 2880) maxima.removeFirst()
        maxima.addLast(score)
        fit()
    }

    /** The maximum belongs to this span of eligible background; split at each block boundary. */
    fun addSpan(durationSamples: Int, maximum: Double) {
        require(
            durationSamples in 1..(480000 - samples) && maximum.isFinite() && maximum in 0.0..1.0
        )
        samples += durationSamples
        peak = max(peak, maximum)
        if (samples == 480000) {
            addBlock(peak)
            samples = 0
            peak = 0.0
        }
    }

    private fun fit() {
        cut = global
        if (maxima.size < 120) {
            status = "warmup"
            return
        }
        val x = maxima.sorted()
        val u = x[ceil(.9 * x.size).toInt() - 1]
        val e = x.filter { it > u }.map { it - u }
        if (e.size < 12) {
            status = "tied-tail"
            return
        }
        val mean = e.average()
        val variance = e.sumOf { (it - mean) * (it - mean) } / e.size
        if (variance < 1e-14 || mean <= 0) {
            status = "flat-tail"
            return
        }
        val shape = (.5 * (1 - mean * mean / variance)).coerceIn(-.45, .25)
        val scale = mean * (1 - shape)
        val ratio = (e.size.toDouble() / x.size) / -expm1(-.2 / 120)
        if (ratio <= 1) {
            status = "sparse-tail"
            return
        }
        val delta =
            if (abs(shape) < 1e-8) scale * ln(ratio) else scale * expm1(shape * ln(ratio)) / shape
        cut = (u + delta).coerceIn(1e-7, 1.000001)
        status = "gpd"
    }
}
