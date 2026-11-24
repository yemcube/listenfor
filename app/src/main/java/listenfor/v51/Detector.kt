package listenfor.v51

import java.util.ArrayDeque
import kotlin.math.*

/** Row-major dense layer parameters from v5_1-signature-head.json. */
internal data class Layer(val kernel: Array<DoubleArray>, val bias: DoubleArray)

internal data class Profile(
    val kind: String,
    val model: String,
    val threshold: Double,
    val references: Signatures.Templates?,
    val landmarks: List<Landmarks.Print> = emptyList(),
) : java.io.Serializable

internal data class Output(val scores: DoubleArray, val alerts: List<Long>)

internal object Trainer {
    fun train(takes: List<DoubleArray>, kind: String, model: String, cut: Double): Profile {
        require(takes.size >= 3 && (kind == "knock" || kind == "tonal"))
        val refs = Signatures.teach(takes, kind == "knock")
        val tonal = if (kind == "tonal") takes.take(12).map(Landmarks::teach) else emptyList()
        return Profile(kind, model, cut, refs, tonal)
    }
}

internal class Detector(
    private val profiles: Map<String, Profile>,
    private val layers: List<Layer>,
    private val rooms: Map<String, RoomThreshold> = emptyMap(),
) {
    private val front = Signatures.State()
    private var origin = 0L
    private var samples = 0L
    private var raw = DoubleArray(0)
    private var motion = BooleanArray(0)

    private data class Hit(val hop: Long, val value: Double, val vector: DoubleArray)

    private data class Point(val end: Long, val value: Double)

    private val bursts = profiles.mapValues { ArrayDeque<Hit>() }
    private val support = profiles.mapValues { listOf(ArrayDeque<Point>(), ArrayDeque<Point>()) }
    private val last = profiles.mapValues { -32000L }.toMutableMap()

    private fun semantic(x: DoubleArray): Double {
        var input = x
        for ((index, layer) in layers.withIndex()) {
            val next = layer.bias.copyOf()
            for (i in input.indices) for (j in next.indices) next[j] +=
                input[i] * layer.kernel[i][j]
            if (index < layers.lastIndex) for (j in next.indices) next[j] = max(0.0, next[j])
            input = next
        }
        return 1 / (1 + exp(-input.single().coerceIn(-30.0, 30.0)))
    }

    private fun landmarkScores(
        profile: Profile,
        f: List<Landmarks.Frame>,
        start: Int,
        old: Long,
    ): Map<Long, Double> {
        if (f.isEmpty()) return emptyMap()
        val out = mutableMapOf<Long, Double>()
        for (h in 0..(f.size - 48) / 8) {
            val end = origin + start + 15712 + h * 2560L
            if (end <= old) continue
            var best = 0.0
            for (p in profile.landmarks) {
                val a = p.sections.first()
                val s =
                    if (p.sections.size == 1) Landmarks.section(a, f, h * 8)
                    else if (h >= 4)
                        sqrt(
                            Landmarks.section(a, f, (h - 4) * 8) *
                                Landmarks.section(p.sections[1], f, h * 8)
                        )
                    else 0.0
                best = max(best, s)
            }
            if (best > 0.0) out[end] = best.toFloat().toDouble()
        }
        return out
    }

    private fun fused(key: String, a: Map<Long, Double>, b: Map<Long, Double>): Map<Long, Double> {
        val result = mutableMapOf<Long, Double>()
        val memory = support.getValue(key)
        for (end in (a.keys + b.keys).toSortedSet()) {
            for ((index, src) in listOf(a, b).withIndex()) {
                val queue = memory[index]
                while (queue.isNotEmpty() && queue.first.end < end - 3840) queue.removeFirst()
                src[end]?.let { queue.addLast(Point(end, it)) }
            }
            val left = memory[0].maxOfOrNull { it.value } ?: 0.0
            val right = memory[1].maxOfOrNull { it.value } ?: 0.0
            result[end] = sqrt(left * right).toFloat().toDouble()
        }
        return result
    }

    fun push(
        pcm: DoubleArray,
        accel: DoubleArray? = null,
        touched: BooleanArray? = null,
        background: Boolean = true,
    ): Map<String, Output> {
        require(samples % 160 == 0L)
        val cells = (pcm.size + 159) / 160
        require(accel == null || accel.size == cells)
        require(touched == null || touched.size == cells)
        val old = samples
        val first = front.frames
        val buffer = raw + pcm
        val movement =
            motion +
                BooleanArray(cells) { (accel?.get(it) ?: 0.0) >= 1.5 || touched?.get(it) == true }
        val events = front.push(pcm)
        val audio = Signatures.baseband(buffer)
        samples += pcm.size
        val outputs = mutableMapOf<String, Output>()
        val landmarkStart = max(0, ((old - origin - 15712).toInt().floorDiv(2560) - 4) * 2560)
        val landmarkFrames = if (profiles.values.any { it.kind == "tonal" } && samples >= 15712 &&
            (samples - 15712).floorDiv(2560L) > (old - 15712).floorDiv(2560L))
            Landmarks.frames(buffer.copyOfRange(landmarkStart, buffer.size)) else emptyList()
        val generic = events.filter { it.hit }.associate { it.hop to semantic(it.vector) }
        for ((key, profile) in profiles) {
            val knock = profile.kind != "tonal"
            val values = mutableMapOf<Long, Double>()
            val history = bursts.getValue(key)
            for (e in events) {
                if (e.hit != knock) continue
                val end = 512 + 160L * e.hop
                val cell = ((end - 1) / 160 - origin / 160).toInt()
                if (knock && (max(0, cell - 18) until cell).any { movement[it] }) {
                    history.clear()
                    continue
                }
                var personal = 0.0
                profile.references?.let { refs ->
                    val local = e.copy(hop = e.hop - origin / 160)
                    val corr = Signatures.coherence(Signatures.atom(audio, local), refs.wave)
                    val shape = Signatures.shape(e.vector, refs.shape)
                    personal = corr.pow(.6) * shape.pow(.4)
                }
                val score =
                    when (profile.model) {
                        "landmark-wave",
                        "wave-shape" -> personal
                        "patch-head" -> generic.getValue(e.hop)
                        "wave-head" -> {
                            val value = personal * (.5 + .5 * generic.getValue(e.hop))
                            while (history.isNotEmpty() && e.hop - history.first.hop > 150) history
                                .removeFirst()
                            var best = 0.0
                            for (prior in history) if (e.hop - prior.hop >= 8) {
                                val sim = Signatures.dot(e.vector, prior.vector, 128, 256)
                                best = max(best, min(value, prior.value) * (.78 + .22 * sim))
                            }
                            history.addLast(Hit(e.hop, value, e.vector))
                            best
                        }
                        else -> error("Unsupported v5.1 route")
                    }
                if (score > 0.0) values[end] = score.toFloat().toDouble()
            }
            val complete =
                if (knock) values else fused(key, values, landmarkScores(profile, landmarkFrames, landmarkStart, old))
            val scores = DoubleArray((front.frames - first).toInt())
            val alerts = mutableListOf<Long>()
            for ((end, value) in complete) {
                scores[((end - 512) / 160 - first).toInt()] = value
            }
            val room = rooms[key]
            var start = old
            val cursor = complete.entries.iterator()
            var point = if (cursor.hasNext()) cursor.next() else null
            while (start < samples) {
                val stop =
                    if (room != null && background) min(samples, start + 480000 - room.samples)
                    else samples
                val cut = room?.cut ?: profile.threshold
                var peak = 0.0
                while (point != null && point.key <= stop) {
                    val end = point.key
                    peak = max(peak, point.value)
                    if (point.value >= cut && end - last.getValue(key) >= 32000) {
                        alerts.add(end)
                        last[key] = end
                    }
                    point = if (cursor.hasNext()) cursor.next() else null
                }
                if (room != null && background) room.addSpan((stop - start).toInt(), peak)
                start = stop
            }
            outputs[key] = Output(scores, alerts)
        }
        val keep = max(0L, (samples / 2560 - 16) * 2560)
        raw = buffer.copyOfRange((keep - origin).toInt(), buffer.size)
        motion = movement.copyOfRange(((keep - origin) / 160).toInt(), movement.size)
        origin = keep
        return outputs
    }
}
