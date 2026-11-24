package com.littyl.listenfor

import android.content.Context
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*
import org.json.JSONObject
import org.tensorflow.lite.Interpreter

internal const val RATE = 16_000
internal const val WINDOW = 15_600
internal const val HOP = 3_840
internal const val COOLDOWN = 32_000

internal data class Detection(
    val name: String,
    val first: Long,
    val last: Long,
    val count: Int,
    val confidence: Float,
    val fire: Boolean,
)

internal data class Decision(
    val end: Long,
    val semantic: FloatArray,
    val evidence: Evidence,
    val heard: List<Detection>,
    val scores: FloatArray,
    val thresholds: FloatArray,
    val sensitivity: Int,
)

internal interface Detector : Closeable {
    fun feed(pcm: ShortArray, length: Int, decide: (Decision) -> Unit)
}

/** Each instance owns one uninterrupted stream. The interpreter stays on the capture worker. */
internal class ModelDetector(context: Context, private val sensitivity: () -> Int) : Detector {
    private fun floats(n: Int) = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder())

    private val model =
        context.assets.open("detector/context.tflite").use {
            val bytes = it.readBytes()
            ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply {
                put(bytes)
                rewind()
            }
        }
    private val net = Interpreter(model, Interpreter.Options().setNumThreads(1).setUseXNNPACK(true))
    private val thresholds =
        context.assets.open("detector/settings.json").bufferedReader().use {
            val settings = JSONObject(it.readText())
            listOf("Low", "Balanced", "High").map { name ->
                val row = settings.getJSONArray(name)
                FloatArray(2) { row.getDouble(it).toFloat() }
            }
        }
    private val window = FloatArray(WINDOW)
    private val waveform = floats(WINDOW)
    private val background = floats(1024)
    private val contextScores = floats(3)
    private val singleScores = floats(3)
    private val embedding = floats(1024)
    private val outputs = mapOf<Int, Any>(0 to contextScores, 1 to embedding, 2 to singleScores)
    private val embeddings = Array(5) { FloatArray(1024) }
    private val knockHistory = FloatArray(5)
    private val previous = FloatArray(2)
    private val lastFire = LongArray(2) { -COOLDOWN.toLong() }
    private val gates = EvidenceGates()
    private var filled = 0
    private var end = 0L
    private var first = true

    override fun feed(pcm: ShortArray, length: Int, decide: (Decision) -> Unit) {
        var pos = 0
        while (pos < length) {
            val n = min(length - pos, WINDOW - filled)
            for (i in 0 until n) window[filled + i] = pcm[pos + i] / 32768f
            pos += n
            filled += n
            end += n
            if (filled == WINDOW) {
                decide(score())
                window.copyInto(window, 0, HOP)
                filled -= HOP
            }
        }
    }

    private fun invoke() {
        contextScores.clear()
        embedding.clear()
        singleScores.clear()
        net.runForMultipleInputsOutputs(arrayOf(waveform, background), outputs)
        embedding.rewind()
    }

    private fun score(): Decision {
        val gain = min(256f, .65f / max(1e-8f, window.maxOf { abs(it) }))
        for (i in window.indices) waveform.putFloat(i * 4, window[i] * gain)
        if (first) {
            invoke()
            for (row in embeddings) embedding.asFloatBuffer().get(row)
        }
        for (i in 0 until 1024) {
            background.putFloat(
                i * 4,
                (embeddings[0][i] + embeddings[1][i] + embeddings[2][i]) / 3f,
            )
        }
        invoke()
        val oldest = embeddings[0]
        embeddings.copyInto(embeddings, 0, 1)
        embedding.asFloatBuffer().get(oldest)
        embeddings[4] = oldest
        val semantic =
            floatArrayOf(
                contextScores.getFloat(0).pow(.67f) * singleScores.getFloat(0).pow(.33f),
                singleScores.getFloat(4),
            )
        val scores =
            FloatArray(2) { if (first) semantic[it] else .8f * semantic[it] + .2f * previous[it] }
        semantic.copyInto(previous)
        val evidence = gates.evaluate(window)
        if (first) knockHistory.fill(scores[0])
        val prior = min(knockHistory[0], knockHistory[2])
        knockHistory.copyInto(knockHistory, 0, 1)
        knockHistory[4] = scores[0]
        scores[0] *= (1f - prior) * evidence.pair
        first = false
        val level = sensitivity().coerceIn(0, 2)
        val threshold = thresholds[level]
        val heard = buildList {
            for (k in 0..1) {
                val knock = k == 0
                if (
                    scores[k] < threshold[k] ||
                        (if (knock) evidence.rises.isEmpty() else !evidence.tonal)
                )
                    continue
                val fire = end - lastFire[k] >= COOLDOWN
                if (fire) lastFire[k] = end
                add(
                    Detection(
                        if (knock) "Knock" else "Doorbell",
                        end - WINDOW +
                            (if (knock) evidence.rises.first() * 160 else evidence.bellStart),
                        end - WINDOW +
                            (if (knock) evidence.rises.last() * 160 else evidence.bellEnd),
                        if (knock) evidence.rises.size else 1,
                        scores[k],
                        fire,
                    )
                )
            }
        }
        return Decision(end, semantic, evidence, heard, scores, threshold, level)
    }

    override fun close() = net.close()
}
