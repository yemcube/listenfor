// For the m7-knock shape (lone impacts): same as Harness.kt, with severity() as DoorListening now calls it.
// Runs the app's own detector classes (listenfor.v51.*) over WAV files on the JVM, with the same
// glue as DoorListening.feed in 0.7.0. Compiled against a checkout's sources by app_runner.py.
//
// stdin: one JSON-free, tab-separated job per line:
//   id <TAB> wav <TAB> take1,take2,take3 (or -) <TAB> bellEnd,bellEnd,... (or -)
// stdout: id <TAB> end_sample <TAB> heads_up|alert <TAB> knock|doorbell
// args: config file written by app_runner.py (thresholds and the semantic head).

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import listenfor.v51.*

private class Config(file: File) {
    val values = HashMap<String, Double>()
    val models = HashMap<String, String>()
    val layers = ArrayList<Layer>()

    init {
        file.bufferedReader().use { input ->
            while (true) {
                val line = input.readLine() ?: break
                val part = line.split(" ")
                when (part[0]) {
                    "value" -> values[part[1]] = part[2].toDouble()
                    "model" -> models[part[1]] = part[2]
                    "layer" -> {
                        val rows = part[1].toInt()
                        val kernel =
                            Array(rows) {
                                input.readLine().split(" ").map(String::toDouble).toDoubleArray()
                            }
                        val bias = input.readLine().split(" ").map(String::toDouble).toDoubleArray()
                        layers.add(Layer(kernel, bias))
                    }
                }
            }
        }
    }
}

private fun wav(path: String): DoubleArray {
    val b = File(path).readBytes()
    var at = 12
    while (String(b, at, 4) != "data") {
        val size =
            (0 until 4).sumOf { (b[at + 4 + it].toInt() and 255) shl (8 * it) }
        at += 8 + size
    }
    at += 8
    return DoubleArray((b.size - at) / 2) {
        val lo = b[at + 2 * it].toInt() and 255
        val hi = b[at + 2 * it + 1].toInt()
        ((hi shl 8) or lo) / 32768.0
    }
}

private class Taught(val profile: Profile, val soft: Double)

/** DoorProfiles.refresh for the one sound "Knock": generic, or trained from three takes. */
private fun profile(config: Config, takes: List<String>): Taught {
    val kind = if (takes.size < 3) "generic" else "knock"
    val hard = config.values.getValue("cut.$kind")
    val model = config.models.getValue(kind)
    val p =
        if (kind == "generic") Profile(kind, model, hard, null)
        else Trainer.train(takes.map(::wav), "knock", model, hard)
    return Taught(p, config.values["soft.$kind"] ?: hard)
}

private fun run(config: Config, taught: Taught, pcm: DoubleArray, bells: Set<Long>): List<String> {
    val detector = Detector(mapOf("Knock" to taught.profile), config.layers)
    val visit = DoorEvents(config.values.getValue("window").toInt())
    val out = ArrayList<String>()
    var samples = 0L
    var at = 0
    val whole = pcm.size / 800 * 800
    while (at < whole) {
        val audio = pcm.copyOfRange(at, at + 800)
        at += 800
        val old = samples
        samples += 800
        val first = ((old - 512).floorDiv(160L) + 1).coerceAtLeast(0L)
        val output = detector.push(audio)
        val scores = output.getValue("Knock").scores
        val singles = output.getValue("Knock").singles
        val pairs = taught.profile.model == "wave-head"
        val ends =
            sortedSetOf<Long>().apply {
                addAll(bells.filter { it > old && it <= samples })
                for (i in scores.indices) add(512 + (first + i) * 160)
            }
        for (end in ends) {
            val idx = ((end - 512) / 160 - first).toInt()
            val score = scores.getOrNull(idx)?.toFloat() ?: 0f
            val hard = taught.profile.threshold.coerceIn(.0000001, 1.000001)
            val soft = taught.soft.coerceIn(.0000001, hard)
            // names are [Knock, Doorbell]; the first of two equal severities wins.
            val single = singles.getOrNull(idx)?.toFloat() ?: 0f
            var strongest =
                severity(score.toDouble(), single.toDouble(), soft, hard, pairs, true)
            var winner = if (strongest > 0) "knock" else ""
            if (end in bells && 2 > strongest) {
                strongest = 2
                winner = "doorbell"
            }
            val tier = if (winner.isNotEmpty()) visit.cross(end, strongest == 2) else null
            if (tier != null)
                out.add("$end\t${if (tier == Tier.Alert) "alert" else "heads_up"}\t$winner")
        }
    }
    return out
}

fun main(args: Array<String>) {
    val config = Config(File(args[0]))
    val jobs = generateSequence(::readLine).filter { it.isNotBlank() }.map { it.split("\t") }.toList()
    val trained = ConcurrentHashMap<String, Taught>()
    val pool = Executors.newFixedThreadPool(args.getOrNull(1)?.toInt() ?: 4)
    val results =
        jobs.map { (id, path, takes, bells) ->
            pool.submit<List<String>> {
                val taught =
                    trained.computeIfAbsent(takes) {
                        profile(config, if (it == "-") emptyList() else it.split(","))
                    }
                val ends =
                    if (bells == "-") emptySet()
                    else bells.split(",").map(String::toLong).toSet()
                run(config, taught, wav(path), ends).map { "$id\t$it" }
            }
        }
    for (r in results) for (line in r.get()) println(line)
    pool.shutdown()
}
