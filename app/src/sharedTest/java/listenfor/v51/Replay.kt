package listenfor.v51

import java.io.DataInputStream
import kotlin.math.*

/** Heads-up and full lines of the tier gold: low enough for a lone first impact, then a pair. */
private val TIER_LINES = .6 to .65

/** Independent JVM replay from normalized PCM; no Python-generated event features are supplied. */
internal fun verifyPcm(stream: java.io.InputStream, tierGold: List<String>) {
    DataInputStream(java.util.zip.GZIPInputStream(stream).buffered()).use { input ->
        fun vec() = DoubleArray(input.readInt()) { input.readDouble() }
        fun matrix() = List(input.readInt()) { vec() }
        var modelError = 0.0
        fun compare(rows: List<DoubleArray>, expected: List<DoubleArray>) {
            check(rows.size == expected.size) { "Template count mismatch" }
            for ((a, b) in rows.zip(expected)) {
                check(a.size == b.size)
                for (i in a.indices) modelError = max(modelError, abs(a[i] - b[i]))
            }
        }
        val layers = List(input.readInt()) { Layer(matrix().toTypedArray(), vec()) }
        val profiles = linkedMapOf<String, Profile>()
        var maxTrain = 0.0
        repeat(input.readInt()) {
            val key = input.readUTF()
            val kind = input.readUTF()
            val model = input.readUTF()
            val cut = input.readDouble()
            if (kind == "generic") profiles[key] = Profile(kind, model, cut, null)
            else {
                val takes = matrix()
                val start = System.nanoTime()
                val p = Trainer.train(takes, kind, model, cut)
                maxTrain = max(maxTrain, (System.nanoTime() - start) / 1e6)
                profiles[key] = p
                compare(p.references!!.wave, matrix())
                compare(p.references.shape, matrix())
                check(p.landmarks.size == input.readInt())
                for (print in p.landmarks) {
                    check(print.sections.size == input.readInt())
                    for (section in print.sections) {
                        val rows =
                            section.map { a ->
                                val f = a.frame
                                doubleArrayOf(
                                    a.offset.toDouble(),
                                    f.rms,
                                    f.main.toDouble(),
                                    if (f.harmonic) 1.0 else 0.0,
                                    f.concentration,
                                ) +
                                    f.bands +
                                    f.primary.map { it.toDouble() }.toDoubleArray() +
                                    f.alternate.map { it.toDouble() }.toDoubleArray()
                            }
                        compare(rows, matrix())
                    }
                }
            }
        }
        check(modelError < 1e-7) { "Trainer difference $modelError" }
        val pcm = vec()
        val accel = vec()
        val touch = vec().map { it >= 1 }.toBooleanArray()
        val warm = vec().toList()
        var scoreError = 0.0
        for (mode in listOf("sensors", "stationary", "adaptive")) {
            val sensors = mode != "stationary"
            val rooms =
                if (mode == "adaptive")
                    profiles.mapValues { RoomThreshold(it.value.threshold, warm, 480000 - 16000) }
                else emptyMap()
            val detector = Detector(profiles, layers, rooms)
            val scores = profiles.mapValues { mutableListOf<Double>() }
            val alerts = profiles.mapValues { mutableListOf<Long>() }
            val singles = profiles.mapValues { mutableListOf<Double>() }
            val lone = profiles.mapValues { mutableListOf<Long>() }
            val blocks = intArrayOf(160, 1120, 7840, 2560, 16320)
            var block = 0
            var start = 0
            while (start < pcm.size) {
                val end = min(pcm.size, start + blocks[block++ % blocks.size])
                val output =
                    detector.push(
                        pcm.copyOfRange(start, end),
                        if (sensors) accel.copyOfRange(start / 160, (end + 159) / 160) else null,
                        if (sensors) touch.copyOfRange(start / 160, (end + 159) / 160) else null,
                    )
                for ((key, v) in output) {
                    scores.getValue(key).addAll(v.scores.toList())
                    alerts.getValue(key).addAll(v.alerts)
                    singles.getValue(key).addAll(v.singles.toList())
                    lone.getValue(key).addAll(v.lone)
                }
                start = end
            }
            for (key in profiles.keys) {
                val expected = vec()
                val observed = scores.getValue(key)
                check(observed.size == expected.size)
                for (i in expected.indices) scoreError =
                    max(scoreError, abs(expected[i] - observed[i]))
                if (mode == "sensors" && key == "front") {
                    val state = DoorEvents(60)
                    val tiers =
                        observed.mapIndexedNotNull { i, score ->
                            val end = 512 + i * 160L
                            val (soft, hard) = TIER_LINES
                            val level =
                                severity(score, singles.getValue(key)[i], soft, hard, true, true)
                            val tier = if (level > 0) state.cross(end, level == 2) else null
                            when (tier) {
                                Tier.Alert -> "$end,alert"
                                Tier.HeadsUp -> "$end,heads-up"
                                null -> null
                            }
                        }
                    check(tiers == tierGold) { "PCM tiers $tiers differ from $tierGold" }
                }
                val ends = List(input.readInt()) { input.readInt().toLong() }
                check(alerts[key] == ends) { "$key alerts differ: ${alerts[key]} vs $ends" }
                val own = vec()
                check(singles.getValue(key).size == own.size)
                for (i in own.indices) scoreError =
                    max(scoreError, abs(own[i] - singles.getValue(key)[i]))
                val alone = List(input.readInt()) { input.readInt().toLong() }
                check(lone[key] == alone) { "$key lone alerts differ: ${lone[key]} vs $alone" }
            }
        }
        check(scoreError <= 1e-7) { "Score difference $scoreError" }
        var roomError = 0.0
        repeat(input.readInt()) {
            val h = vec().toList()
            val room = RoomThreshold(input.readDouble(), h)
            roomError = max(roomError, abs(input.readDouble() - room.cut))
            check(input.readUTF() == room.status)
        }
        check(roomError < 1e-12 && input.read() == -1)
        println(
            "trainer_max_abs=$modelError scores_max_abs=$scoreError room_max_abs=$roomError max_train_ms=$maxTrain"
        )
    }
}

internal fun verifyTiers(stream: java.io.InputStream) {
    val policy = DoorEvents(60)
    stream.bufferedReader().useLines { lines ->
        lines.drop(1).forEach {
            val (end, route, score, soft, hard) = it.split(',')
            val decision =
                if (score.toDouble() >= soft.toDouble())
                    policy.cross(end.toLong(), score.toDouble() >= hard.toDouble(), route == "bell")
                else null
            val label =
                when (decision) {
                    Tier.Alert -> "alert"
                    Tier.HeadsUp -> "heads-up"
                    null -> "-"
                }
            check(label == it.substringAfterLast(',')) { "$route at $end produced $label" }
        }
    }
}
