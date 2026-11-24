package com.littyl.listenfor

import java.io.File
import java.io.RandomAccessFile
import org.json.*

/**
 * Recover the shared, complete prefix after Android kills the capture process without onDestroy.
 */
internal fun recoverRoom(dir: File) {
    val checkpoint = File(dir, ".checkpoint")
    if (File(dir, "result.json").isFile) {
        checkpoint.delete()
        return
    }
    val saved = JSONObject(checkpoint.readText())
    val device = JSONObject(File(dir, "device.json").readText())
    val manifest = saved.getJSONObject("manifest")
    val hz = device.getInt("sample_rate_hz")
    val channels = device.getInt("channels")
    val raw = File(dir, "audio_raw.wav")
    val mono = File(dir, "audio_16k.wav")
    val rawFrames = ((raw.length() - 44).coerceAtLeast(0) / (2 * channels))
    val samples =
        minOf((mono.length() - 44).coerceAtLeast(0) / 2, (rawFrames * RATE + hz - 1) / hz).toInt()
    val seconds = samples.toDouble() / RATE
    fun fix(file: File, count: Int, rate: Int, ch: Int) {
        RandomAccessFile(file, "rw").use {
            it.setLength(44L + count * 2L)
            it.seek(0)
            it.write(wavHeader(count, rate, ch))
        }
    }
    fix(raw, minOf(rawFrames, Math.round(seconds * hz)).toInt() * channels, hz, channels)
    fix(mono, samples, RATE, 1)
    val prompts = saved.getJSONArray("prompts")
    val results = saved.getJSONArray("result")
    val pending = saved.optJSONObject("active")
    val all = File(dir, "detector.jsonl")
    val rows =
        all.useLines {
            it.mapNotNull { line -> runCatching { JSONObject(line) }.getOrNull() }
                .filter { row -> row.optDouble("t_s") <= seconds }
                .toList()
        }
    all.writeText(rows.joinToString("") { it.toString() + "\n" })
    if (pending != null) {
        // A checkpoint with a closed, zero-length response at speech start has no known response
        // yet.
        val spoken = pending.getDouble("prompt_start_s").coerceAtMost(seconds)
        val response =
            if (pending.getDouble("prompt_end_s") > spoken)
                pending.getDouble("prompt_end_s").coerceAtMost(seconds)
            else seconds
        pending
            .put("prompt_start_s", spoken)
            .put("prompt_end_s", response)
            .put("window_start_s", response)
            .put("window_end_s", seconds)
        val hits = JSONArray()
        val peak = JSONObject()
        for (h in rows.filter { it.getDouble("t_s") in response..seconds }) {
            val scores = h.getJSONObject("scores")
            for (n in scores.keys()) peak.put(n, maxOf(peak.optDouble(n, 0.0), scores.getDouble(n)))
            val alerts = h.getJSONArray("alerts")
            for (i in 0 until alerts.length()) hits.put(
                JSONObject().put("id", alerts.getString(i)).put("t_s", h.getDouble("t_s"))
            )
        }
        val kind = pending.getString("kind")
        val selected = manifest.getJSONArray("sounds_selected")
        val ids =
            (0 until selected.length())
                .map { selected.getString(it) }
                .filter { id ->
                    val profile =
                        manifest.getJSONArray("profiles").objects().find {
                            it.getString("id") == id
                        }
                    val targetKind =
                        if (profile == null) id
                        else if (profile.getString("kind") == "tonal") "bell" else "knock"
                    targetKind == kind
                }
        prompts.put(pending)
        results.put(
            JSONObject()
                .put("id", pending.getString("id"))
                .put("heard", hits.objects().any { it.getString("id") in ids })
                .put("max_score", peak)
                .put("alerts", hits)
        )
    }
    val sensors = File(dir, "sensors.csv")
    val copy = File(dir, ".sensors.tmp")
    copy.bufferedWriter().use { out ->
        out.appendLine("t_s,accel_mag_max,touched")
        sensors.bufferedReader().use { reader ->
            reader.readLine()
            for (i in 0 until (samples + 159) / 160) {
                val line = reader.readLine()
                out.appendLine(
                    if (line != null && line.matches(Regex("[0-9.]+,[0-9.Ee+\\-]+,[01]"))) line
                    else "${i/100.0},0.0,0"
                )
            }
        }
    }
    java.nio.file.Files.move(
        copy.toPath(),
        sensors.toPath(),
        java.nio.file.StandardCopyOption.REPLACE_EXISTING,
    )
    File(dir, "manifest.json").json(manifest.put("duration_s", seconds))
    File(dir, "prompts.json").json(prompts)
    File(dir, "result.json").json(results)
    checkpoint.delete()
}
