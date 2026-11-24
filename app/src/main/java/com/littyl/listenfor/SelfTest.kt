package com.littyl.listenfor

import android.os.Build
import android.os.SystemClock
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal const val SELF_TEST_SECONDS = 20 * 60
internal val selfTestSteps =
    linkedMapOf(
        "phoneInPlace" to "Phone in its usual spot",
        "bluetoothMovie" to "Movie on Bluetooth headphones",
        "softKnocks" to "Three soft knock groups",
        "normalKnocks" to "Three normal knock groups",
        "hardKnocks" to "Three hard knock groups",
        "doorbell" to "Three doorbell rings",
        "normalNoise" to "Five minutes of ordinary room noise",
    )

internal enum class TestPhase {
    Idle,
    Starting,
    Recording,
    Saving,
}

// Owned by the existing microphone worker. Offsets in this file always start at WAV sample zero.
internal class TestRecording(
    private val stage: File,
    private val startSample: Long,
    private val session: Session,
    route: CaptureRoute,
    output: MediaOutput,
    sensitivity: Int,
) {
    private val wav = RandomAccessFile(File(stage, "recording.wav"), "rw")
    private var buffer = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)
    private val events = JSONArray()
    private val posts = JSONArray()
    private var lastOutput = output
    private val outputChanges = JSONArray()
    private var bluetooth = output.bluetooth
    private var nextOutputCheck = RATE
    private var squares = 0.0
    private var peak = 0
    private var count = 0
    val startMs = session.wallStart + startSample * 1000 / RATE
    val elapsedStart = SystemClock.elapsedRealtime()
    private val metadata =
        JSONObject()
            .put("schemaVersion", 1)
            .put("startTimeMs", startMs)
            .put("listeningStartTimeMs", session.wallStart)
            .put("listeningStartSample", startSample)
            .put("appVersion", BuildConfig.VERSION_NAME)
            .put("modelVersion", MODEL_VERSION)
            .put("sensitivity", sensitivityNames[sensitivity])
            .put("phoneModel", "${Build.MANUFACTURER} ${Build.MODEL}")
            .put("androidVersion", Build.VERSION.RELEASE)
            .put("androidApi", Build.VERSION.SDK_INT)
            .put("micSource", route.source)
            .put("micRoute", route.input)
            .put("captureSampleRateHz", route.rate)
            .put("sampleRateHz", RATE)
            .put("mediaOutputAtStart", output.description)
            .put("bluetoothOutputActiveAtStart", output.bluetooth ?: JSONObject.NULL)

    init {
        try {
            wav.write(wavHeader(0))
        } catch (e: Exception) {
            wav.close()
            throw e
        }
    }

    fun auditOutput(read: () -> MediaOutput) {
        if (count < nextOutputCheck) return
        nextOutputCheck = count + RATE
        val now = read()
        if (now != lastOutput) {
            outputChanges.put(
                JSONObject()
                    .put("sample", count)
                    .put("output", now.description)
                    .put("bluetooth", now.bluetooth ?: JSONObject.NULL)
            )
            lastOutput = now
        }
        if (now.bluetooth == true) bluetooth = true
    }

    fun append(pcm: ShortArray, rows: List<TraceRow>): Boolean {
        val n = minOf(pcm.size, SELF_TEST_SECONDS * RATE - count)
        if (buffer.capacity() < n * 2)
            buffer = ByteBuffer.allocate(n * 2).order(ByteOrder.LITTLE_ENDIAN)
        buffer.clear()
        for (i in 0 until n) {
            val value = pcm[i]
            buffer.putShort(value)
            squares += value.toDouble() * value
            peak = maxOf(peak, abs(value.toInt()))
        }
        wav.write(buffer.array(), 0, n * 2)
        count += n
        for (row in rows) {
            val end = row.end - startSample
            if (row.kind != "below" && end in 1..count.toLong())
                events.put(row.json().put("endSample", end))
        }
        return count < SELF_TEST_SECONDS * RATE
    }

    @Synchronized
    fun posted(event: SoundEvent, timeMs: Long, enabled: Boolean) {
        if (event.at >= startMs)
            posts.put(
                JSONObject()
                    .put("eventId", event.id)
                    .put("class", event.name)
                    .put("decisionTimeMs", event.at)
                    .put("postedAtMs", timeMs)
                    .put("notificationsEnabled", enabled)
            )
    }

    @Synchronized
    fun finish(reason: String, modelHash: String): File {
        wav.use {
            it.setLength(44L + count * 2L)
            it.seek(0)
            it.write(wavHeader(count))
        }
        val json =
            metadata
                .put("sampleCount", count)
                .put("stopReason", reason)
                .put("modelSha256", modelHash)
                .put("bluetoothOutputActive", bluetooth ?: JSONObject.NULL)
                .put("mediaOutputChanges", outputChanges)
                .put(
                    "inputRmsDbfs",
                    20 * log10((sqrt(squares / maxOf(count, 1)) / 32768).coerceAtLeast(1e-6)),
                )
                .put("inputPeakPcm16", peak)
                .put("events", events)
                .put("alertsPosted", posts)
                .put("stepsTicked", JSONArray())
        File(stage, "session.json").writeText(json.toString())
        return Files.move(
                stage.toPath(),
                File(stage.parentFile, "$startMs-${UUID.randomUUID()}").toPath(),
                StandardCopyOption.ATOMIC_MOVE,
            )
            .toFile()
    }
}

internal class SelfTests(private val app: ListenFor) {
    val phase = MutableStateFlow(TestPhase.Idle)
    val elapsedStart = MutableStateFlow(0L)
    val latest = MutableStateFlow(app.preferences.getString("latestSelfTest", null))
    val notice = MutableStateFlow("")
    private val root = File(app.filesDir, "self-tests")
    @Volatile private var recording: TestRecording? = null

    @Synchronized
    fun request() {
        if (phase.value == TestPhase.Idle) {
            notice.value = ""
            phase.value = TestPhase.Starting
        }
    }

    @Synchronized
    fun open(session: Session, offset: Long, route: CaptureRoute): TestRecording? {
        if (phase.value != TestPhase.Starting) return null
        root.mkdirs()
        val stage = Files.createTempDirectory(root.toPath(), ".pending-").toFile()
        return TestRecording(
                stage,
                offset,
                session,
                route,
                selectedMediaOutput(app),
                app.preferences.getInt("sensitivity", 1).coerceIn(0, 2),
            )
            .also {
                recording = it
                elapsedStart.value = it.elapsedStart
                phase.value = TestPhase.Recording
            }
    }

    fun posted(event: SoundEvent, enabled: Boolean) {
        recording?.posted(event, System.currentTimeMillis(), enabled)
    }

    @Synchronized
    fun stopping() {
        phase.value = if (recording == null) TestPhase.Idle else TestPhase.Saving
    }

    fun finish(writer: TestRecording, reason: String) {
        try {
            val saved = writer.finish(reason, app.field.modelHash)
            app.preferences.edit().putString("latestSelfTest", saved.name).apply()
            latest.value = saved.name
            notice.value = if (reason == "manual") "Recording saved." else reason
        } catch (_: IOException) {
            notice.value = "Could not finish saving the recording. Check free storage."
        } finally {
            synchronized(this) {
                recording = null
                phase.value = TestPhase.Idle
            }
        }
    }

    suspend fun recordings(): List<String> =
        withContext(Dispatchers.IO) {
            root
                .listFiles()
                .orEmpty()
                .filter { it.isDirectory && !it.name.startsWith(".") }
                .map { it.name }
                .sortedDescending()
        }

    fun wav(id: String) = File(File(root, id), "recording.wav")

    private fun tags(id: String) =
        app.getSharedPreferences("self-test-tags-$id", android.content.Context.MODE_PRIVATE)

    fun tag(id: String, sample: Int): String? = tags(id).getString(sample.toString(), null)

    fun setTag(id: String, sample: Int, value: String?) {
        tags(id).edit().putString(sample.toString(), value).apply()
    }

    fun ticks(id: String): Set<String> =
        app.preferences.getStringSet("selfTestSteps-$id", emptySet()).orEmpty().toSet()

    fun setTicks(id: String, steps: Set<String>) {
        app.preferences.edit().putStringSet("selfTestSteps-$id", steps).apply()
    }

    suspend fun export(id: String) =
        withContext(Dispatchers.IO) {
            val dir = File(root, id)
            val selected = ticks(id)
            val annotations =
                tags(id)
                    .all
                    .entries
                    .sortedBy { it.key.toInt() }
                    .map { JSONObject().put("sample", it.key.toInt()).put("tag", it.value) }
            val meta =
                JSONObject(File(dir, "session.json").readText())
                    .put("stepsTicked", JSONArray(selfTestSteps.keys.filter { it in selected }))
                    .put("momentTags", JSONArray(annotations))
            val archive = newFieldArchive(app, "self-test-${meta.getLong("startTimeMs")}-")
            try {
                ZipOutputStream(archive.outputStream().buffered()).use { zip ->
                    zip.putNextEntry(ZipEntry("session.json"))
                    zip.write(meta.toString().toByteArray())
                    zip.closeEntry()
                    zip.putNextEntry(ZipEntry("recording.wav"))
                    File(dir, "recording.wav").inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
                shareArchive(app, archive, "Export self-test")
            } catch (e: Exception) {
                archive.delete()
                throw e
            }
        }
}
