package com.littyl.listenfor

import android.content.Context
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min
import kotlin.math.sqrt
import org.json.JSONObject
import org.tensorflow.lite.Interpreter

internal const val RATE = 16_000
internal const val WINDOW = 15_712
internal const val HOP = 2_560
internal const val COOLDOWN = 32_000
internal const val MODEL_FILE = "listener-v2.tflite"
internal const val MODEL_VERSION = "CONTRACT v5.2 / v2 generic doorbell"

internal data class Detection(
    val name: String,
    val confidence: Float,
    val fire: Boolean,
    val headsUp: Boolean = false,
    /** One impact on its own, not a matching pair. */
    val lone: Boolean = false,
)

internal data class Decision(
    val end: Long,
    val raw: FloatArray,
    val heard: List<Detection>,
    val scores: FloatArray,
    val thresholds: DoubleArray,
    val sensitivity: Int,
    val labels: List<String> = detectableSounds,
    val softThresholds: DoubleArray = thresholds,
)

internal interface Detector : Closeable {
    fun feed(pcm: ShortArray, length: Int, decide: (Decision) -> Unit)
}

internal class AlertState {
    private var quiet = 10
    private var lastAlert = -COOLDOWN.toLong()

    fun update(end: Long, score: Float, threshold: Double): Boolean {
        if (score < .4 * threshold) {
            quiet = min(quiet + 1, 10)
        } else if (quiet >= 3 && score >= threshold && end - lastAlert >= COOLDOWN) {
            lastAlert = end
            quiet = 0
            return true
        } else if (quiet < 3) {
            quiet = 0
        }
        return false
    }
}

/** The v2 settings select temporal group verification for both classes. */
private class TemporalScore {
    private val past = FloatArray(12)

    fun update(physical: Float, mobile: Float, verifier: Float): Float {
        val group = Math.cbrt((physical * mobile * verifier).toDouble()).toFloat()
        val recent = sqrt(group * maxOf(past[10], past[11]))
        val background = maxOf(past[0], past[1], past[2], past[3], past[4])
        past.copyInto(past, 0, 1)
        past[11] = group
        return recent * (1f - .85f * background)
    }
}

/** Each instance owns one uninterrupted stream. The interpreter stays on the capture worker. */
internal class ModelDetector(
    context: Context,
    private val profiles: () -> List<PersonalSound> = { emptyList() },
    private val offset: (String) -> Float = { 0f },
    private val sensitivity: () -> Int,
) : Detector {
    private val thresholds =
        context.assets.open("detector/settings-v2.json").bufferedReader().use {
            val settings = JSONObject(it.readText())
            val modes = settings.getJSONArray("modes")
            require(modes.length() == 2 && (0..1).all { k -> modes.getString(k) == "temporal" })
            sensitivityNames.map { name ->
                val row = settings.getJSONArray(name)
                DoubleArray(2) { k -> row.getDouble(k) }
            }
        }
    private val model =
        context.assets.open("detector/$MODEL_FILE").use {
            val bytes = it.readBytes()
            ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply {
                put(bytes)
                rewind()
            }
        }
    private val net = Interpreter(model, Interpreter.Options().setNumThreads(1).setUseXNNPACK(true))
    private val personal = PersonalDetector()
    private val window = FloatArray(WINDOW)
    private val outputs = arrayOf(FloatArray(10))
    private val history = Array(2) { TemporalScore() }
    private val alerts = Array(2) { AlertState() }
    private var filled = 0
    private var end = 0L

    override fun feed(pcm: ShortArray, length: Int, decide: (Decision) -> Unit) {
        require(length in 0..pcm.size)
        var pos = 0
        while (pos < length) {
            val n = min(length - pos, WINDOW - filled)
            for (i in 0 until n) window[filled + i] = pcm[pos + i] / 32768f
            pos += n
            filled += n
            end += n
            if (filled == WINDOW) {
                decide(personal.extend(score(), window, profiles(), offset))
                window.copyInto(window, 0, HOP)
                filled -= HOP
            }
        }
    }

    private fun score(): Decision {
        net.run(window, outputs)
        val raw = outputs[0].copyOf()
        val tonal = raw[3] * min(1f, 1.5f * raw[2])
        val scores =
            floatArrayOf(
                history[0].update(raw[1], raw[4], raw[7]),
                history[1].update(tonal, raw[5], raw[8]),
            )
        val level = sensitivity().coerceIn(0, 2)
        val threshold =
            DoubleArray(2) {
                (thresholds[level][it] + offset(detectableSounds[it])).coerceIn(.01, 1.0)
            }
        val heard = buildList {
            for (k in scores.indices) {
                val fire = alerts[k].update(end, scores[k], threshold[k])
                if (scores[k] >= threshold[k])
                    add(Detection(if (k == 0) "Knock" else "Doorbell", scores[k], fire))
            }
        }
        return Decision(end, raw, heard, scores, threshold, level)
    }

    override fun close() = net.close()
}
