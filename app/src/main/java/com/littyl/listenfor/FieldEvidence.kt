package com.littyl.listenfor

import android.content.ClipData
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.log10
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class FieldExportProvider : FileProvider()

internal val sensitivityNames = listOf("Low", "Balanced", "High")
internal const val CANDIDATE_MARGIN = .10f

internal data class TraceRow(
    val end: Long,
    val timeMs: Long,
    val name: String,
    val confidence: Float,
    val threshold: Double,
    val physicalScore: Float,
    val kind: String,
    val sensitivity: Int,
    val armed: Boolean,
    val eventId: String?,
    val soft: Double = threshold,
) {
    fun json() =
        JSONObject()
            .put("endSample", end)
            .put("timeMs", timeMs)
            .put("class", name)
            .put("confidence", confidence.toDouble())
            .put("threshold", threshold)
            .put("softThreshold", soft)
            .put("physicalScore", physicalScore.toDouble())
            .put("kind", kind)
            .put("armed", armed)
            .put("sensitivity", sensitivityNames[sensitivity])
            .put("eventId", eventId ?: JSONObject.NULL)
}

internal fun Decision.trace(
    start: Long,
    disabled: Set<String>,
    events: List<SoundEvent>,
): List<TraceRow> =
    scores.indices.map { i ->
        val knock = i == 0
        val name = labels[i]
        val hit = heard.find { it.name == name }
        val event = events.find { it.name == name && it.stillHearing }
        val kind =
            when {
                event != null && !event.update -> if (event.headsUp) "heads-up" else "alert"
                event != null -> "continuing"
                hit != null && name in disabled -> "disarmed"
                hit != null -> "suppressed"
                scores[i] >= softThresholds[i] - CANDIDATE_MARGIN -> "candidate"
                else -> "below"
            }
        TraceRow(
            end,
            start + end * 1000 / RATE,
            name,
            scores[i],
            thresholds[i],
            if (i > 1) scores[i] else if (knock) raw[1] else raw[3] * minOf(1f, 1.5f * raw[2]),
            kind,
            sensitivity,
            name !in disabled,
            event?.id,
            softThresholds[i],
        )
    } +
        events
            .filter { !it.stillHearing }
            .map { event ->
                val i = labels.indexOf(event.name)
                TraceRow(
                    end,
                    start + end * 1000 / RATE,
                    event.name,
                    event.confidence,
                    thresholds.getOrElse(i) { TONAL_CUT },
                    if (i !in 0..1) event.confidence
                    else if (i == 0) raw[1] else raw[3] * minOf(1f, 1.5f * raw[2]),
                    "ended",
                    sensitivity,
                    event.name !in disabled,
                    event.id,
                )
            }

internal data class FieldClip(
    val label: String,
    val at: Long,
    val sessionStart: Long,
    val end: Long,
    val pcm: ShortArray,
    val trace: List<TraceRow>,
    val route: CaptureRoute,
    val sensitivity: Int,
    val lastAlert: SoundEvent? = null,
)

internal class CaptureWindow(val session: Session) {
    private val pcm = PcmRing(180 * RATE)
    private val trace = ArrayDeque<TraceRow>()

    @Synchronized
    fun append(packet: ShortArray, rows: List<TraceRow>, frames: List<Decision> = emptyList()) {
        decisions.addAll(frames)
        while (
            decisions.isNotEmpty() &&
                decisions.first().end <= pcm.totalWritten + packet.size - 180 * RATE
        ) decisions.removeFirst()
        pcm.append(packet, packet.size)
        trace.addAll(rows)
        while (trace.isNotEmpty() && trace.first().end <= pcm.totalWritten - 30 * RATE) trace
            .removeFirst()
    }

    private val decisions = ArrayDeque<Decision>()

    @Synchronized
    fun recent(end: Long, packet: ShortArray): ShortArray {
        val length = (end - pcm.totalWritten).coerceIn(0, packet.size.toLong()).toInt()
        return pcm.snapshot(5 * RATE - length) + packet.copyOf(length)
    }

    @Synchronized
    fun freeze(): FrozenSound {
        val clip = pcm.snapshot()
        return FrozenSound(clip, pcm.totalWritten - clip.size, decisions.toList())
    }

    @Synchronized
    fun mark(label: String, route: CaptureRoute, sensitivity: Int): FieldClip? {
        if (pcm.totalWritten == 0L) return null
        return FieldClip(
            label,
            System.currentTimeMillis(),
            session.wallStart,
            pcm.totalWritten,
            pcm.snapshot(30 * RATE),
            trace.toList(),
            route,
            sensitivity,
        )
    }
}

internal class FieldEvidence(private val app: ListenFor) {
    val available
        get() = BuildConfig.DEBUG || app.preferences.getBoolean("fieldTest", false)

    val recent = MutableStateFlow<List<TraceRow>>(emptyList())
    val busy = MutableStateFlow(false)
    val notice = MutableStateFlow("")
    private val root = File(app.filesDir, "field-test")
    private val archiveLock = Any()
    val modelHash by lazy {
        val digest = MessageDigest.getInstance("SHA-256")
        app.assets.open("detector/$MODEL_FILE").use { input ->
            val buf = ByteArray(65536)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    // Capture worker. Export holds this lock only while taking its directory/length snapshot.
    fun log(start: Long, rows: List<TraceRow>) {
        val interesting = rows.filter { it.kind != "below" }
        if (interesting.isEmpty()) return
        val lines = interesting.joinToString("\n", postfix = "\n") { it.json().toString() }
        journal(start, lines)
        recent.value = (interesting.asReversed() + recent.value).take(30)
    }

    fun measurements(start: Long, rows: List<org.json.JSONObject>) {
        if (rows.isEmpty()) return
        journal(start, rows.joinToString("\n", postfix = "\n"))
    }

    // The journal is a diagnostic that only the Field test screen can share, so nobody else pays for
    // it. A full disk must never end listening.
    private fun journal(start: Long, lines: String) {
        if (!available) return
        try {
            synchronized(archiveLock) {
                root.mkdirs()
                val file = File(root, "session-$start.jsonl")
                // One long night is split too, so pruning can drop its oldest hours.
                if (file.length() >= JOURNAL_PART_BYTES)
                    file.renameTo(File(root, "session-$start-${System.currentTimeMillis()}.jsonl"))
                if (!file.exists()) prune()
                file.appendText(lines)
            }
        } catch (e: IOException) {
            android.util.Log.w("ListenForField", "could not write the journal", e)
        }
    }

    /** Motion alone is a few megabytes per listening hour, so old journals have to go. */
    private fun prune() {
        pruneJournals(root, System.currentTimeMillis())
    }

    suspend fun save(clip: FieldClip) =
        withContext(Dispatchers.IO) {
            val id = "${clip.at}-${clip.label}-${UUID.randomUUID()}"
            root.mkdirs()
            val stage = Files.createTempDirectory(root.toPath(), ".pending-").toFile()
            try {
                saveWav(File(stage, "$id.wav"), clip.pcm)
                val json =
                    JSONObject()
                        .put("schemaVersion", 2)
                        .put("label", clip.label)
                        .put("markedAtMs", clip.at)
                        .put("sessionStartMs", clip.sessionStart)
                        .put("startSample", clip.end - clip.pcm.size)
                        .put("endSample", clip.end)
                        .put("sampleRateHz", RATE)
                        .put("sensitivity", sensitivityNames[clip.sensitivity])
                        .put("appVersion", BuildConfig.VERSION_NAME)
                        .put("appVersionCode", BuildConfig.VERSION_CODE)
                        .put("modelVersion", MODEL_VERSION)
                        .put("modelSha256", modelHash)
                        .put("phoneModel", "${Build.MANUFACTURER} ${Build.MODEL}")
                        .put("micSource", clip.route.source)
                        .put("routedInput", clip.route.input)
                        .put("captureSampleRateHz", clip.route.rate)
                        .put("windowRmsDbfs", 20 * log10(rms(clip.pcm).coerceAtLeast(1e-6)))
                        .put(
                            "lastAlert",
                            clip.lastAlert?.let { event ->
                                JSONObject()
                                    .put("id", event.id)
                                    .put("class", event.name)
                                    .put("decisionMs", event.at)
                                    .put("confidence", event.confidence.toDouble())
                                    .put("count", event.count.takeIf { it > 0 } ?: JSONObject.NULL)
                            } ?: JSONObject.NULL,
                        )
                        .put("trace", JSONArray(clip.trace.map { it.json() }))
                File(stage, "$id.json").writeText(json.toString(2))
                synchronized(archiveLock) {
                    Files.move(
                        stage.toPath(),
                        File(root, id).toPath(),
                        StandardCopyOption.ATOMIC_MOVE,
                    )
                }
                if (clip.label == "wrong-alert") {
                    val alert = clip.lastAlert
                    val hit =
                        clip.trace.lastOrNull { it.kind == "alert" && it.eventId == alert?.id }
                    if (alert != null && hit != null && hit.name !in detectableSounds) {
                        val end = (hit.end - (clip.end - clip.pcm.size)).toInt()
                        if (end in WINDOW..clip.pcm.size)
                            app.profiles.negative(
                                hit.name,
                                alert.id,
                                clip.pcm.copyOfRange(end - WINDOW, end),
                            )
                    }
                }
            } finally {
                stage.deleteRecursively()
            }
        }

    suspend fun diagnostics(): Intent =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val since = now - 2 * 60 * 60 * 1000
            val logs =
                synchronized(archiveLock) {
                    root
                        .listFiles()
                        .orEmpty()
                        .filter { it.name.endsWith(".jsonl") && it.lastModified() >= since }
                        .associateWith { it.length() }
                }
            val file = newFieldArchive(app, "listen-for-diagnostics-")
            try {
                ZipOutputStream(file.outputStream().buffered()).use { zip ->
                    fun entry(path: String, data: String) {
                        zip.putNextEntry(ZipEntry(path))
                        zip.write(data.toByteArray())
                        zip.closeEntry()
                    }
                    val device =
                        JSONObject()
                            .put("manufacturer", Build.MANUFACTURER)
                            .put("model", Build.MODEL)
                            .put("androidApi", Build.VERSION.SDK_INT)
                            .put("appVersion", BuildConfig.VERSION_NAME)
                            .put("modelSha256", modelHash)
                            .put("personalContract", 4)
                            .put("fromMs", since)
                            .put("throughMs", now)
                            .put("captureRate", app.listening.route.value?.rate)
                            .put("input", app.listening.route.value?.input)
                    app.listening.route.value?.let { device.put("capture", it.device(app)) }
                    entry("device.json", device.toString(2))
                    val health = app.reliability.issues()
                    entry(
                        "health.json",
                        JSONObject()
                            .put("issues", JSONArray(health.map { it.name }))
                            .put("listening", HealthBus.health.value.listening)
                            .put("wanted", app.reliability.wanted)
                            .put("stopped", app.reliability.stopped?.name ?: JSONObject.NULL)
                            .toString(2),
                    )
                    entry("exits.json", Crashes.exits(app).toString(2))
                    for (report in Crashes.directory(app).listFiles().orEmpty())
                        entry("crashes/${report.name}", report.readText())
                    for (room in app.rooms.sessions()) {
                        for (name in
                            listOf(
                                "manifest.json",
                                "prompts.json",
                                "result.json",
                                "device.json",
                            )) entry("room-checks/${room.name}/$name", File(room, name).readText())
                    }
                    zip.putNextEntry(ZipEntry("detector.jsonl"))
                    for ((source, length) in logs) {
                        var read = 0L
                        source.bufferedReader().useLines { lines ->
                            for (line in lines) {
                                val bytes = (line + "\n").toByteArray()
                                read += bytes.size
                                if (read > length) break
                                if (JSONObject(line).getLong("timeMs") in since..now)
                                    zip.write(bytes)
                            }
                        }
                    }
                    zip.closeEntry()
                    val metadata = JSONArray()
                    app.profiles.visitExamples { profile, dir ->
                        metadata.put(
                            JSONObject()
                                .put("name", profile.name)
                                .put("id", profile.folder)
                                .put("kind", if (profile.knock) "knock" else "tonal")
                                .put("enabled", profile.name !in app.profiles.disabled.value)
                                .put("negativeExamples", profile.wrong.size)
                        )
                        for (i in 1..3) {
                            val wav = File(dir, "$i.wav")
                            if (!wav.isFile) continue
                            zip.putNextEntry(ZipEntry("examples/${profile.folder}/$i.wav"))
                            wav.inputStream().use { it.copyTo(zip) }
                            zip.closeEntry()
                        }
                    }
                    entry("profiles.json", metadata.toString(2))
                }
                shareArchive(app, file, "Share diagnostics")
            } catch (e: Exception) {
                file.delete()
                throw e
            }
        }

    suspend fun export(): Intent =
        withContext(Dispatchers.IO) {
            val entries =
                synchronized(archiveLock) {
                    root
                        .listFiles()
                        .orEmpty()
                        .filterNot { it.name.startsWith(".") }
                        .flatMap {
                            if (it.isDirectory)
                                it.listFiles()?.toList() ?: throw IOException("Cannot read clips.")
                            else listOf(it)
                        }
                        .associateWith { it.length() }
                }
            if (entries.isEmpty())
                throw IOException("No field-test files yet. Mark a sound while listening.")
            val file = newFieldArchive(app, "listen-for-${System.currentTimeMillis()}-")
            try {
                ZipOutputStream(file.outputStream().buffered()).use { zip ->
                    val buffer = ByteArray(65536)
                    for ((source, length) in entries) {
                        zip.putNextEntry(ZipEntry(source.relativeTo(root).invariantSeparatorsPath))
                        source.inputStream().use { stream ->
                            var left = length
                            while (left > 0) {
                                val n =
                                    stream.read(
                                        buffer,
                                        0,
                                        minOf(left, buffer.size.toLong()).toInt(),
                                    )
                                if (n < 0)
                                    throw IOException("A field file changed. Try Export again.")
                                zip.write(buffer, 0, n)
                                left -= n
                            }
                        }
                        zip.closeEntry()
                    }
                }
            } catch (e: Exception) {
                file.delete()
                throw e
            }
            shareArchive(app, file, "Export field test")
        }
}

internal const val JOURNAL_DAYS = 3
internal const val JOURNAL_BYTES = 64L * 1024 * 1024
private const val JOURNAL_PART_BYTES = 16L * 1024 * 1024

/** Removes session journals older than [JOURNAL_DAYS], then the oldest beyond [JOURNAL_BYTES]. */
internal fun pruneJournals(root: File, now: Long, maxBytes: Long = JOURNAL_BYTES) {
    val journals =
        root
            .listFiles()
            .orEmpty()
            .filter { it.isFile && it.name.startsWith("session-") && it.name.endsWith(".jsonl") }
            .sortedByDescending { it.lastModified() }
    var total = 0L
    for (file in journals) {
        total += file.length()
        if (total > maxBytes || now - file.lastModified() > JOURNAL_DAYS * 86_400_000L)
            file.delete()
    }
}

internal fun newFieldArchive(app: ListenFor, prefix: String): File {
    val dir = File(app.cacheDir, "field-exports").apply { mkdirs() }
    dir.listFiles()
        ?.filter { it.lastModified() < System.currentTimeMillis() - 86400000L }
        ?.forEach { it.delete() }
    return File.createTempFile(prefix, ".zip", dir)
}

internal fun shareArchive(app: ListenFor, file: File, title: String): Intent {
    val uri = FileProvider.getUriForFile(app, "${app.packageName}.fieldexport", file)
    return Intent.createChooser(
        Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("Field test", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        },
        title,
    )
}
