package com.littyl.listenfor

import android.content.Intent
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.util.UUID
import kotlin.math.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/**
 * One identity per continuous sound. A dismissed identity cannot reacquire focus on a later hop.
 */
internal class Episodes(private val wallStart: Long) {
    private data class Heard(val event: SoundEvent, val end: Long)

    private val open = mutableMapOf<String, Heard>()

    fun advance(frame: Decision, enabled: (String) -> Boolean, send: (SoundEvent) -> Unit) {
        for ((name, heard) in open.toMap()) {
            if (
                frame.end - heard.end >= RATE ||
                    !enabled(name) ||
                    frame.heard.any { it.name == name && it.fire }
            ) {
                send(heard.event.copy(stillHearing = false, update = true))
                open.remove(name)
            }
        }
        for (hit in frame.heard) {
            if (!enabled(hit.name)) continue
            val previous = open[hit.name]?.event
            if (previous == null && !hit.fire) continue
            val latest = wallStart + frame.end * 1000 / RATE
            val event =
                previous?.copy(
                    lastAt = max(previous.lastAt, latest),
                    confidence = max(previous.confidence, hit.confidence),
                    update = true,
                )
                    ?: SoundEvent(
                        hit.name,
                        if (hit.name == "Knock") 0 else 1,
                        latest,
                        lastAt = latest,
                        confidence = hit.confidence,
                    )
            open[hit.name] = Heard(event, frame.end)
            send(event)
        }
    }
}

class LiveListening internal constructor(private val app: ListenFor) :
    ListeningController, SoundEventSource {
    private val current = MutableStateFlow<Session?>(null)
    override val session = current.asStateFlow()
    override val roomLevel = MutableStateFlow(0f)
    val error = MutableStateFlow("")
    private val stream = MutableSharedFlow<SoundEvent>(extraBufferCapacity = 32)
    override val events = stream.asSharedFlow()
    private var worker: Job? = null
    @Volatile private var generation = 0
    @Volatile private var ring: CaptureWindow? = null
    internal val route = MutableStateFlow<CaptureRoute?>(null)
    internal var lastPosted: SoundEvent? = null
    internal val lastLatencyMs = MutableStateFlow<Long?>(null)

    internal fun mark(label: String): FieldClip? {
        val window = ring ?: return null
        val input = route.value ?: return null
        return window
            .mark(label, input, app.preferences.getInt("sensitivity", 1).coerceIn(0, 2))
            ?.copy(lastAlert = lastPosted)
    }

    private var held: Pair<String, ShortArray>? = null

    override fun holdRecent(clipId: String): Int {
        val pcm = ring?.audio()
        held = if (pcm == null || pcm.isEmpty()) null else clipId to pcm
        return ((pcm?.size ?: 0) + RATE - 1) / RATE
    }

    fun releaseHeld() {
        held = null
    }

    fun hasHeld(id: String) = held?.first == id

    suspend fun saveHeld(id: String, label: String, at: Long): Boolean {
        val clip = held?.takeIf { it.first == id }?.second ?: return false
        val file = File(app.filesDir, "missed/$id.wav")
        try {
            withContext(Dispatchers.IO) { saveWav(file, clip) }
            app.history.insert(Entry(id, label, at, "Missed", (clip.size + RATE - 1) / RATE))
        } catch (_: java.io.IOException) {
            return false
        }
        if (hasHeld(id)) releaseHeld()
        return true
    }

    override fun start() {
        if (worker?.isActive == true) return
        timeLimit = false
        val token = ++generation
        route.value = null
        error.value = ""
        worker =
            app.scope.launch(Dispatchers.IO) {
                var writer: TestRecording? = null
                var offset = 0L
                var stopReason = "manual"
                try {
                    ModelDetector(app) { app.preferences.getInt("sensitivity", 1) }
                        .use { detector ->
                            lateinit var episodes: Episodes
                            lateinit var samples: CaptureWindow
                            var elapsed = 0L
                            app.microphone.read(
                                ready = {
                                    elapsed = SystemClock.elapsedRealtime()
                                    val started = Session(elapsed, System.currentTimeMillis())
                                    episodes = Episodes(started.wallStart)
                                    samples = CaptureWindow(started)
                                    app.scope.launch {
                                        if (token == generation) {
                                            app.field.recent.value = emptyList()
                                            lastPosted = null
                                            lastLatencyMs.value = null
                                            ring = samples
                                            current.value = started
                                        }
                                    }
                                },
                                audit = { if (token == generation) route.value = it },
                            ) { pcm ->
                                if (token != generation) return@read false
                                if (
                                    writer == null && app.selfTest.phase.value == TestPhase.Starting
                                ) {
                                    writer =
                                        app.selfTest.open(
                                            samples.session,
                                            offset,
                                            checkNotNull(route.value),
                                        )
                                }
                                val rows = mutableListOf<TraceRow>()
                                roomLevel.value = meterLevel(pcm)
                                detector.feed(pcm, pcm.size) { frame ->
                                    val disabled = app.profiles.disabled.value
                                    val events = mutableListOf<SoundEvent>()
                                    episodes.advance(frame, { it !in disabled }) { event ->
                                        events.add(event)
                                        if (!event.update)
                                            Log.i(
                                                "ListenForEvent",
                                                "${event.name} sample=${frame.end} elapsedMs=${SystemClock.elapsedRealtime()-elapsed} decisionMs=${event.at - (current.value?.wallStart ?: event.at)} confidence=${event.confidence}",
                                            )
                                        app.scope.launch {
                                            if (token == generation) stream.emit(event)
                                        }
                                    }
                                    rows.addAll(
                                        frame.trace(samples.session.wallStart, disabled, events)
                                    )
                                }
                                val withinLimit =
                                    writer?.let { test ->
                                        test.auditOutput { selectedMediaOutput(app) }
                                        test.append(pcm, rows) &&
                                            SystemClock.elapsedRealtime() - test.elapsedStart <
                                                SELF_TEST_SECONDS * 1000L
                                    } ?: true
                                offset += pcm.size
                                samples.append(pcm, rows)
                                if (rows.isNotEmpty() && token == generation && app.field.available)
                                    app.field.log(samples.session.wallStart, rows)
                                if (!withinLimit) {
                                    stopReason = "20-minute limit reached."
                                    app.scope.launch {
                                        if (token == generation) changeSession(app, false)
                                    }
                                }
                                withinLimit && token == generation
                            }
                        }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    stopReason = e.localizedMessage ?: "Capture interrupted."
                    withContext(Dispatchers.Main) {
                        if (token == generation) {
                            val reason =
                                e.localizedMessage
                                    ?: "Unable to listen. Open the app and try again."
                            fail(reason)
                            app.stopService(Intent(app, SessionService::class.java))
                        }
                    }
                } finally {
                    writer?.let {
                        app.selfTest.finish(
                            it,
                            if (timeLimit) "20-minute limit reached." else stopReason,
                        )
                    }
                }
            }
    }

    fun fail(reason: String) {
        error.value = reason
        Log.w("ListenForMic", reason)
        android.widget.Toast.makeText(app, reason, android.widget.Toast.LENGTH_LONG).show()
    }

    @Volatile private var timeLimit = false

    internal fun limitReached() {
        timeLimit = true
    }

    override fun stop() {
        generation++
        app.selfTest.stopping()
        worker?.cancel()
        worker = null
        current.value = null
        roomLevel.value = 0f
        ring = null
        app.presenter.dismiss()
    }
}

internal class PrivateRecorder(private val app: ListenFor) : ExampleRecorder {
    @Volatile private var finished = false
    private var accepted: Triple<String, Int, ShortArray>? = null
    override val level = MutableStateFlow(0f)
    override var error = ""
        private set

    override fun finish() {
        finished = true
    }

    override suspend fun record(profile: String, example: Int, attempt: Int): SampleQuality {
        finished = false
        accepted = null
        val samples = PcmRing(3 * RATE)
        var size = 0
        try {
            app.microphone.read({}) { pcm ->
                samples.append(pcm, pcm.size)
                level.value = meterLevel(pcm)
                size += pcm.size
                !finished && size < RATE * 24 / 10
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.localizedMessage ?: "Phone microphone unavailable."
            return SampleQuality.Unavailable
        }
        val pcm = samples.snapshot()
        if (!acceptableExample(pcm)) return SampleQuality.Quiet
        accepted = Triple(profile, example, pcm)
        return SampleQuality.Good
    }

    override suspend fun accept(profile: String, example: Int): Boolean {
        val clip = accepted?.takeIf { it.first == profile && it.second == example } ?: return false
        val dir = File(app.filesDir, "examples/" + UUID.nameUUIDFromBytes(profile.toByteArray()))
        return withContext(Dispatchers.IO) {
            try {
                saveWav(File(dir, "$example.wav"), clip.third)
                File(dir, "label.txt").writeText(profile)
                true
            } catch (_: java.io.IOException) {
                false
            }
        }
    }
}
