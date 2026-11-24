package com.littyl.listenfor

import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.ceil
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.*

internal data class RoomSetup(val sound: String, val spot: String, val distance: String)

internal data class RoomProgress(
    val text: String,
    val step: Int = 0,
    val total: Int = 0,
    val remaining: Int = 0,
    val paused: Boolean = false,
    val speaking: Boolean = false,
    val returning: Boolean = false,
)

internal val roomStamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC)

internal class RoomChecks(
    private val app: ListenFor,
    val root: File = File(app.filesDir, "room-checks"),
) {
    val progress = MutableStateFlow<RoomProgress?>(null)
    val latest = MutableStateFlow("")
    private var prepared: RoomVoice? = null

    @Synchronized
    fun prepareVoice() {
        if (prepared == null && writer == null) prepared = RoomVoice(app)
    }

    @Synchronized
    fun leaveSetup() {
        if (pending == null) {
            prepared?.close()
            prepared = null
        }
    }

    private var pending: RoomSetup? = null
    private var writer: RoomRecording? = null
    @Volatile
    var stopListeningAfter = false
        private set

    @Synchronized
    fun request(setup: RoomSetup, ownListening: Boolean) {
        check(writer == null && pending == null)
        stopListeningAfter = ownListening
        latest.value = ""
        pending = setup
        progress.value = RoomProgress("Starting microphone…")
    }

    @Synchronized
    fun packet(
        input: ShortArray,
        count: Int,
        mono: ShortArray,
        start: Long,
        frames: List<Decision>,
        motion: List<MotionBin>,
        route: CaptureRoute,
        captureEndNanos: Long = System.nanoTime(),
    ): Boolean {
        pending?.let {
            pending = null
            val voice = prepared ?: RoomVoice(app)
            prepared = null
            try {
                writer = RoomRecording(app, root, it, route, start, voice)
            } catch (e: Exception) {
                voice.close()
                throw e
            }
        }
        val w = writer ?: return false
        w.packet(input, count, mono, frames, motion, captureEndNanos)
        if (w.finished) {
            finish()
            return true
        }
        progress.value = w.progress()
        return false
    }

    @Synchronized
    fun pause() {
        writer?.let {
            it.togglePause()
            progress.value = it.progress()
        }
    }

    @Synchronized
    fun backAtSeat() {
        writer?.backAtSeat()
    }

    @Synchronized
    fun finish() {
        if (pending != null) {
            prepared?.close()
            prepared = null
        }
        pending = null
        val w = writer
        writer = null
        try {
            w?.finish()
            if (w != null) latest.value = w.dir.name
        } finally {
            progress.value = null
        }
    }

    init {
        root
            .listFiles()
            .orEmpty()
            .filter { File(it, ".checkpoint").isFile }
            .forEach { runCatching { recoverRoom(it) } }
    }

    fun sessions() =
        root
            .listFiles()
            .orEmpty()
            .filter { File(it, "result.json").isFile }
            .sortedByDescending { it.name }

    fun archive(dir: File): File {
        require(dir in sessions())
        val file =
            File(
                File(app.cacheDir, "field-exports").apply { mkdirs() },
                "listenfor-" + dir.name + ".zip",
            )
        val tmp = File.createTempFile("room-", ".tmp", file.parentFile)
        try {
            ZipOutputStream(tmp.outputStream().buffered()).use { zip ->
                for (f in dir.walkTopDown().filter { it.isFile && !it.name.startsWith(".") }) {
                    zip.putNextEntry(
                        ZipEntry(dir.name + "/" + f.relativeTo(dir).invariantSeparatorsPath)
                    )
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
            java.nio.file.Files.move(
                tmp.toPath(),
                file.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
            )
            return file
        } finally {
            tmp.delete()
        }
    }
}

private class RoomRecording(
    val app: ListenFor,
    root: File,
    setup: RoomSetup,
    route: CaptureRoute,
    val offset: Long,
    private val voice: RoomVoice,
) {
    private val now = Instant.now()
    val dir = File(root, "roomcheck-" + roomStamp.format(now))
    private val names = if (setup.sound == "Both") detectableSounds else listOf(setup.sound)
    private val selected = names.associateWith { app.profiles.soundId(it) }

    private fun knock(name: String) = name == "Knock" || app.profiles.info(name)?.knock == true

    private val script = roomScript(names.any(::knock), names.any { !knock(it) })
    private val phones = headphoneKind(app)
    private val speaker = phones == "none"
    private val manifest =
        JSONObject()
            .put("format_version", 1)
            .put("app_version", BuildConfig.VERSION_NAME)
            .put("build", BuildConfig.VERSION_CODE)
            .put("created_utc", now.toString())
            .put("spot", JSONObject().put("label", setup.spot).put("distance", setup.distance))
            .put("sounds_selected", JSONArray(selected.values.toList()))
            .put("headphones", JSONObject().put("connected", !speaker).put("kind", phones))

    init {
        root.mkdirs()
        check(dir.mkdir()) { "Could not start a new Room check. Try again in a moment." }
        File(dir, "device.json").json(route.device(app))
        val profiles = JSONArray()
        app.profiles.visitExamples { entry, folder ->
            if (entry.name in names) {
                profiles.put(
                    JSONObject()
                        .put("id", entry.id)
                        .put("name", entry.name)
                        .put("kind", if (entry.knock) "knock" else "tonal")
                        .put("sensitivity", app.profiles.offset(entry.name))
                )
                val dst = File(dir, "profiles/" + entry.id).apply { mkdirs() }
                for (i in 1..3) File(folder, i.toString() + ".wav")
                    .takeIf { it.isFile }
                    ?.copyTo(File(dst, "example_" + i + ".wav"))
            }
        }
        manifest.put("profiles", profiles)
    }

    init {
        voice.begin(speaker)
    }

    private val raw = WaveStream(File(dir, "audio_raw.wav"), route.rate, route.channels)
    private val mono = WaveStream(File(dir, "audio_16k.wav"), RATE, 1)
    private val journal = File(dir, "detector.jsonl").bufferedWriter()
    private val sensors =
        File(dir, "sensors.csv").bufferedWriter().apply { appendLine("t_s,accel_mag_max,touched") }
    private val prompts = JSONArray()
    private val results = JSONArray()
    private var index = 0
    private var attempt = 0
    private var issued = 0.0
    private var spoken = 0.0
    private var response: Double? = null
    private var started = false
    private var paused = false
    private var returned = false
    private var peaks = JSONObject()
    private var lines = JSONObject()
    private var maybe = JSONArray()
    private var alerts = JSONArray()
    private var sensorIndex = 0L
    private var omitted = 0L
    private val time
        get() = mono.samples.toDouble() / RATE

    val finished
        get() = index >= script.size

    fun progress(): RoomProgress {
        val p = script[index]
        val remaining =
            response?.let { ceil(it + p.responseSeconds(speaker) - time).toInt().coerceAtLeast(0) }
                ?: 0
        return RoomProgress(
            p.text,
            index + 1,
            script.size,
            remaining,
            paused,
            response == null,
            p.kind == "return" && response != null,
        )
    }

    private fun checkpoint() {
        val m = manifest.put("duration_s", time).put("prompt_voice", voice.kind)
        File(dir, ".checkpoint")
            .json(
                JSONObject()
                    .put("manifest", m)
                    .put("prompts", prompts)
                    .put("result", results)
                    .put("active", if (started) promptRecord(false) else JSONObject.NULL)
            )
    }

    fun backAtSeat() {
        if (!finished && script[index].kind == "return" && response != null) returned = true
    }

    fun togglePause() {
        if (!paused && started) {
            complete(skipped = true)
            attempt++
            voice.cancel()
        }
        paused = !paused
        checkpoint()
    }

    fun packet(
        input: ShortArray,
        n: Int,
        pcm: ShortArray,
        frames: List<Decision>,
        motion: List<MotionBin>,
        captureEndNanos: Long,
    ) {
        if (paused) {
            omitted += pcm.size
            return
        }
        if (!started) {
            issued = time
            spoken = time
            voice.speak(script[index])
            started = true
            checkpoint()
        }
        raw.append(input, n)
        mono.append(pcm, pcm.size)
        for (bin in motion) {
            if (sensorIndex * 160 >= mono.samples) break
            sensors.appendLine("${sensorIndex/100.0},${bin.magnitude},${if (bin.touched) 1 else 0}")
            sensorIndex++
        }
        val p = script[index]
        fun relative(nanos: Long) = (time + (nanos - captureEndNanos) / 1e9).coerceIn(issued, time)
        if (response == null) {
            val finishedSpeaking = voice.finished(p, time - issued)
            if (voice.startNanos != 0L) spoken = relative(voice.startNanos)
            if (finishedSpeaking && voice.endNanos <= captureEndNanos) {
                response = relative(voice.endNanos).coerceAtLeast(spoken)
                checkpoint()
            }
        }
        for (frame in frames) {
            val t = (frame.end - offset - omitted).toDouble() / RATE
            val scores = JSONObject()
            val cuts = JSONObject()
            val soft = JSONObject()
            val cues = JSONArray()
            val hits = JSONArray()
            val window =
                started &&
                    !paused &&
                    response?.let { t >= it && t < it + script[index].responseSeconds(speaker) } ==
                        true
            frame.labels.forEachIndexed { i, name ->
                val id =
                    runCatching { app.profiles.soundId(name) }.getOrNull() ?: return@forEachIndexed
                val s = frame.scores[i].toDouble()
                scores.put(id, s)
                cuts.put(id, frame.thresholds[i])
                soft.put(id, frame.softThresholds[i])
                if (frame.heard.any { it.name == name && it.headsUp && it.fire }) cues.put(id)
                if (window) {
                    peaks.put(id, maxOf(peaks.optDouble(id, 0.0), s))
                    lines.put(id, JSONArray(listOf(frame.softThresholds[i], frame.thresholds[i])))
                    if (frame.heard.any { it.name == name && it.fire && it.headsUp }) maybe.put(id)
                }
                if (
                    name !in app.profiles.disabled.value &&
                        frame.heard.any { it.name == name && it.fire && !it.headsUp }
                ) {
                    hits.put(id)
                    if (window) alerts.put(JSONObject().put("id", id).put("t_s", t))
                }
            }
            journal.appendLine(
                JSONObject()
                    .put("t_s", t)
                    .put("version", "v5.2")
                    .put("soft_thresholds", soft)
                    .put("heads_up", cues)
                    .put("scores", scores)
                    .put("thresholds", cuts)
                    .put("alerts", hits)
                    .toString()
            )
        }
        if (returned || response?.let { time >= it + p.responseSeconds(speaker) } == true) {
            complete()
            index++
            attempt = 0
            checkpoint()
        }
    }

    private fun promptRecord(skipped: Boolean): JSONObject {
        val p = script[index]
        val id = "p" + p.number + if (attempt > 0) "-" + attempt else ""
        val start = response ?: time
        val end = minOf(time, start + p.responseSeconds(speaker))
        return JSONObject()
            .put("id", id)
            .put("kind", p.kind)
            .put("text", p.text)
            .put(
                "variant",
                JSONObject()
                    .put("count", p.count)
                    .put("pace", p.pace)
                    .put("force", p.force)
                    .put("presses", p.presses),
            )
            .put("prompt_start_s", spoken)
            .put("prompt_end_s", start)
            .put("window_start_s", start)
            .put("window_end_s", end)
            .put("user_flag", if (skipped) "skipped" else JSONObject.NULL)
    }

    private fun complete(skipped: Boolean = false) {
        if (!started) return
        val p = script[index]
        val row = promptRecord(skipped)
        val id = row.getString("id")
        prompts.put(row)
        val target =
            names
                .filter { (p.kind == "knock" && knock(it)) || (p.kind == "bell" && !knock(it)) }
                .map(selected::get)
        val heard = alerts.objects().any { it.getString("id") in target }
        results.put(
            JSONObject()
                .put("id", id)
                .put("heard", heard)
                .put("max_score", peaks)
                .put("lines", lines)
                .put("heads_up", maybe)
                .put("alerts", alerts)
        )
        peaks = JSONObject()
        lines = JSONObject()
        maybe = JSONArray()
        alerts = JSONArray()
        started = false
        response = null
        returned = false
    }

    fun finish() {
        try {
            complete()
            while (sensorIndex * 160 < mono.samples) {
                sensors.appendLine("${sensorIndex/100.0},0.0,0")
                sensorIndex++
            }
            manifest.put("duration_s", time).put("prompt_voice", voice.kind)
            File(dir, "manifest.json").json(manifest)
            File(dir, "prompts.json").json(prompts)
        } finally {
            try {
                journal.close()
                sensors.close()
                raw.close()
                mono.close()
            } finally {
                voice.close()
            }
        }
        File(dir, "result.json").json(results)
        File(dir, ".checkpoint").delete()
    }
}
