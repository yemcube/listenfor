package com.littyl.listenfor

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import listenfor.v51.DoorEvents
import listenfor.v51.Tier
import listenfor.v51.severity
import org.json.*

/** Re-score the recorded 16 kHz input on its original continuous capture clock. */
internal fun scoreSpot(app: ListenFor, dir: File, apply: Boolean): JSONObject {
    app.doors.refresh()
    val manifest = dir.manifest()
    val ids = manifest.getJSONArray("sounds_selected")
    val selected = (0 until ids.length()).map(ids::getString)
    val bank = app.doors.current.filterKeys { app.profiles.soundId(it) in selected }
    val detector = listenfor.v51.Detector(bank.mapValues { it.value.profile }, app.doors.layers)
    val scores = bank.mapValues { mutableListOf<Double>() }
    val singles = bank.mapValues { mutableListOf<Double>() }
    val sensor = File(dir, "sensors.csv").takeIf { it.isFile }?.bufferedReader()
    try {
        sensor?.readLine()
        RandomAccessFile(File(dir, "audio_16k.wav"), "r").use { wav ->
            wav.seek(44)
            val bytes = ByteArray(32000)
            while (wav.filePointer < wav.length()) {
                val n = minOf(bytes.size.toLong(), wav.length() - wav.filePointer).toInt()
                wav.readFully(bytes, 0, n)
                val view =
                    ByteBuffer.wrap(bytes, 0, n).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                val pcm = DoubleArray(n / 2) { view.get() / 32768.0 }
                val rows = List((pcm.size + 159) / 160) { sensor?.readLine()?.split(',') }
                val out =
                    detector.push(
                        pcm,
                        DoubleArray(rows.size) { rows[it]?.getOrNull(1)?.toDoubleOrNull() ?: 0.0 },
                        BooleanArray(rows.size) { rows[it]?.getOrNull(2) == "1" },
                    )
                for ((name, v) in out) {
                    scores.getValue(name).addAll(v.scores.toList())
                    singles.getValue(name).addAll(v.singles.toList())
                }
            }
        }
    } finally {
        sensor?.close()
    }
    val prompts = dir.array("prompts.json")
    val result = JSONObject()
    val spot = manifest.getJSONObject("spot").getString("label")
    for ((name, p) in bank) {
        val values = scores.getValue(name)
        val spans =
            prompts.map {
                Math.round(it.getDouble("window_start_s") * RATE) until
                    Math.round(it.getDouble("window_end_s") * RATE)
            }
        val maxima = DoubleArray(prompts.size)
        for ((i, r) in spans.withIndex()) {
            val lo = (r.first - 512 + 159).floorDiv(160L).coerceAtLeast(0L).toInt()
            val hi = (r.last - 512).floorDiv(160L).coerceAtMost(values.lastIndex.toLong()).toInt()
            for (j in lo..hi) maxima[i] = maxOf(maxima[i], values[j])
        }
        val kind = if (p.profile.kind == "tonal") "bell" else "knock"
        val valid = prompts.indices.filter { prompts[it].isNull("user_flag") }
        val pos =
            valid.filter {
                prompts[it].getString("kind") == kind &&
                    (prompts[it].optString("profile_id").let { id ->
                        id == app.profiles.soundId(name) ||
                            (id.isBlank() || id == "null") &&
                                bank.values.count { b ->
                                    (b.profile.kind == "tonal") == (kind == "bell")
                                } == 1
                    })
            }
        val neg =
            valid.filter {
                prompts[it].getString("kind") in setOf("silence", "confuser_near", "confuser_far")
            }
        fun replay(soft: Double, hard: Double): List<String> {
            val own = singles.getValue(name)
            val pairs = p.profile.model == "wave-head"
            // Each prompt is its own visit: they follow each other faster than real callers do.
            val visits = spans.map { DoorEvents(app.doors.window) }
            val heard = MutableList(prompts.size) { "Quiet" }
            values.forEachIndexed { i, v ->
                val level = severity(v, own[i], soft, hard, pairs, true)
                if (level > 0) {
                    val end = 512L + i * 160L
                    for ((idx, r) in spans.withIndex()) if (end in r) {
                        val tier = visits[idx].cross(end, level == 2, p.profile.kind == "tonal")
                        if (tier != null && heard[idx] != "Alert")
                            heard[idx] = if (tier == Tier.Alert) "Alert" else "Heads-up"
                    }
                }
            }
            return heard
        }
        var soft = p.soft
        var hard = p.profile.threshold
        val before = replay(soft, hard)
        var after = before
        var status = "Need labelled sounds and quiet"
        if (pos.isNotEmpty() && neg.isNotEmpty()) {
            val floor = neg.maxOf { maxima[it] }
            val top = pos.minOf { maxima[it] }
            status = "Sounds overlap"
            if (top > floor) {
                val l = floor + .25 * (top - floor)
                val h = floor + .5 * (top - floor)
                val proposed = replay(l, h)
                if (pos.all { proposed[it] == "Alert" } && neg.all { proposed[it] == "Quiet" }) {
                    soft = l
                    hard = h
                    after = proposed
                    status = if (apply) "Tuned for $spot" else "Ready to tune"
                    if (apply) app.doors.tune(name, p, l, h, spot)
                } else status = "Prompts too close together"
            }
        }
        result.put(
            name,
            JSONObject()
                .put("status", status)
                .put("beforeSoft", p.soft)
                .put("beforeAlert", p.profile.threshold)
                .put("soft", soft)
                .put("alert", hard)
                .put("peaks", JSONArray(maxima.toList()))
                .put("before", JSONArray(before))
                .put("after", JSONArray(after)),
        )
    }
    File(dir, "spot-v52.json").json(result)
    return result
}
