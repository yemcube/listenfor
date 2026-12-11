package com.littyl.listenfor

import android.content.Intent
import android.os.SystemClock
import android.util.Log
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
                        headsUp = hit.headsUp,
                    )
            open[hit.name] = Heard(event, frame.end)
            send(event)
        }
    }
}

private const val STALL_MS = 6_000L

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

    /** Counts the owner's answers, for the detector on the capture thread. Main thread writes. */
    @Volatile
    internal var answers = 0
        private set

    internal fun answered() {
        answers++
    }
    internal val lastLatencyMs = MutableStateFlow<Long?>(null)

    private val clips = android.util.LruCache<String, ShortArray>(48)

    internal fun clip(id: String) = clips.get(id)

    internal fun mark(label: String): FieldClip? {
        val window = ring ?: return null
        val input = route.value ?: return null
        return window
            .mark(label, input, app.preferences.getInt("sensitivity", 1).coerceIn(0, 2))
            ?.copy(lastAlert = lastPosted)
    }

    internal var held: Pair<String, FrozenSound>? = null
        private set

    internal val lastFrame = MutableStateFlow<Decision?>(null)
    internal val noiseFloor = MutableStateFlow(0f)
    internal val activityDots = MutableStateFlow<List<Float>>(emptyList())
    @Volatile internal var motion: MotionSamples? = null

    override fun holdRecent(clipId: String): Int {
        return hold(clipId, ring?.freeze())
    }

    internal fun hold(clipId: String, frozen: FrozenSound?): Int {
        held = frozen?.let { clipId to it }
        return ((frozen?.pcm?.size ?: 0) + RATE - 1) / RATE
    }

    fun releaseHeld() {
        held = null
    }

    fun hasHeld(id: String) = held?.first == id

    internal suspend fun saveMiss(
        id: String,
        name: String,
        at: Long,
        ranges: List<IntRange>,
        knock: Boolean,
        create: Boolean,
    ) {
        val frozen = held?.takeIf { it.first == id }?.second
        withContext(Dispatchers.IO) {
            val row =
                org.json
                    .JSONObject()
                    .put("kind", "miss")
                    .put("timeMs", at)
                    .put("name", name)
                    .put("id", id)
            if (ranges.isNotEmpty()) {
                checkNotNull(frozen) { "The held audio has expired." }
                val clips = ranges.map { frozen.pcm.copyOfRange(it.first, it.last + 1) }
                app.profiles.positive(name, knock, id, clips, create)
                row.put(
                    "candidates",
                    org.json.JSONArray(
                        ranges.map {
                            org.json
                                .JSONObject()
                                .put("startSample", frozen.start + it.first)
                                .put("endSample", frozen.start + it.last + 1)
                                .put("scores", frozen.peaks(it))
                        }
                    ),
                )
            }
            app.field.measurements(at, listOf(row))
            app.history.insert(
                Entry(
                    id,
                    name.ifBlank { "Missed sound" },
                    at,
                    "Missed",
                    ranges.sumOf { it.last + 1 - it.first }.let { (it + RATE - 1) / RATE },
                )
            )
        }
        if (hasHeld(id)) releaseHeld()
    }

    @Volatile private var beat = 0L

    override fun start() {
        if (worker?.isActive == true) return
        timeLimit = false
        val token = ++generation
        route.value = null
        error.value = ""
        worker =
            app.scope.launch(Dispatchers.IO) {
                val stall = launch { unstick() }
                try {
                    val fatal =
                        superviseCapture(
                            wanted = { token == generation },
                            clock = SystemClock::uptimeMillis,
                            capture = { attempt(token) },
                            inCall = { app.microphone.inCall },
                            paused = { pause, fault, e -> interrupted(token, pause, fault, e) },
                        )
                    if (fatal != null) end(token, fatal.message.orEmpty(), StopCause.Permission)
                } finally {
                    stall.cancel()
                }
            }
    }

    /** AudioRecord.read can block for ever when the audio server stops delivering. */
    private suspend fun unstick() {
        while (true) {
            delay(2_000)
            val last = beat
            // uptimeMillis excludes deep sleep, so only a live process can look stalled.
            if (last != 0L && SystemClock.uptimeMillis() - last > STALL_MS) {
                beat = 0
                Crashes.note(app, "capture", "stalled, reopening")
                app.microphone.interrupt()
            }
        }
    }

    /** One uninterrupted capture. A room check that opened the mic itself ends with it. */
    private suspend fun attempt(token: Int) {
        val room = app.rooms.progress.value != null
        try {
            capture(token)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!room || !app.rooms.stopListeningAfter) throw e
            withContext(Dispatchers.Main) {
                if (token == generation) {
                    fail(e.localizedMessage ?: "The Room check was interrupted.")
                    changeSession(app, false)
                }
            }
        }
    }

    private fun interrupted(
        token: Int,
        pause: Pause,
        fault: CaptureFault,
        e: Exception,
    ) {
        Log.w("ListenForMic", "capture failed: $fault ${e.message}")
        Crashes.note(app, "capture", "$fault ${e.javaClass.simpleName}: ${e.message}")
        if (fault == CaptureFault.Other) Log.w("ListenForMic", "unexpected capture failure", e)
        if (token != generation) return
        roomLevel.value = 0f
        app.reliability.capturePaused(pause)
        app.scope.launch {
            if (token != generation) return@launch
            error.value = pause.detail
            // The session stays on while we retry, so Stop remains available.
            if (current.value == null)
                current.value = Session(SystemClock.elapsedRealtime(), System.currentTimeMillis())
        }
    }

    private fun silenced(token: Int, pause: Pause?) {
        // A capture that is winding down after a stop has nothing to report.
        if (token != generation) return
        if (pause != null) {
            Crashes.note(app, "capture", "held $pause")
            app.reliability.capturePaused(pause)
        } else {
            Crashes.note(app, "capture", "released")
            app.reliability.captureRunning()
        }
        app.scope.launch { if (token == generation) error.value = pause?.detail.orEmpty() }
    }

    private suspend fun end(token: Int, reason: String, cause: StopCause) =
        withContext(Dispatchers.Main) {
            if (token == generation) {
                fail(reason)
                app.reliability.stoppedBySystem(cause)
                SessionService.stop(app)
            }
        }

    private suspend fun capture(token: Int) =
        coroutineScope {
                var writer: TestRecording? = null
                var sensor: MotionSamples? = null
                var rawPacket = ShortArray(0)
                var rawCount = 0
                var captureEnd = 0L
                var floor = 0f
                var packets = 0
                val binLog = mutableListOf<org.json.JSONObject>()
                var offset = 0L
                var stopReason = "manual"
                try {
                    app.doors.refresh()
                    DoorListening(app) { route.value?.let { "${it.type}/${it.inputId}" }.orEmpty() }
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
                                    sensor = MotionSamples(app)
                                    motion = sensor
                                    activityDots.value = emptyList()
                                    lastFrame.value = null
                                    route.value?.let {
                                        app.field.measurements(
                                            started.wallStart,
                                            listOf(
                                                it.device(app)
                                                    .put("timeMs", started.wallStart)
                                                    .put("kind", "capture")
                                            ),
                                        )
                                    }
                                    beat = SystemClock.uptimeMillis()
                                    if (token == generation) app.reliability.captureRunning()
                                    app.scope.launch {
                                        if (token == generation) {
                                            app.field.recent.value = emptyList()
                                            lastPosted = null
                                            lastLatencyMs.value = null
                                            ring = samples
                                            if (current.value == null) current.value = started
                                            error.value = ""
                                        }
                                    }
                                },
                                raw = { data, n, endNanos ->
                                    captureEnd = endNanos
                                    rawPacket = data
                                    rawCount = n
                                },
                                audit = { if (token == generation) route.value = it },
                                held = { silenced(token, it) },
                            ) { pcm ->
                                if (token != generation) return@read false
                                beat = SystemClock.uptimeMillis()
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
                                val traced = app.field.available
                                roomLevel.value = meterLevel(pcm)
                                floor =
                                    if (packets++ == 0) roomLevel.value
                                    else
                                        floor +
                                            (roomLevel.value - floor) *
                                                (if (roomLevel.value < floor) .15f else .003f)
                                noiseFloor.value = floor
                                val frames = mutableListOf<Decision>()
                                val bins = sensor?.through(offset + pcm.size).orEmpty()
                                detector.feed(pcm, bins) { frame ->
                                    frames.add(frame)
                                    lastFrame.value = frame
                                    val peak = frame.scores.maxOrNull() ?: 0f
                                    activityDots.value = (activityDots.value + peak).takeLast(48)
                                    val disabled = app.profiles.disabled.value
                                    val events = mutableListOf<SoundEvent>()
                                    episodes.advance(frame, { it !in disabled }) { event ->
                                        events.add(event)
                                        if (!event.update)
                                            clips.put(event.id, samples.recent(frame.end, pcm))
                                        if (!event.update)
                                            Log.i(
                                                "ListenForEvent",
                                                "${event.name} sample=${frame.end} elapsedMs=${SystemClock.elapsedRealtime()-elapsed} decisionMs=${event.at - (current.value?.wallStart ?: event.at)} confidence=${event.confidence}",
                                            )
                                        app.scope.launch {
                                            if (token == generation) stream.emit(event)
                                        }
                                    }
                                    if (traced)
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
                                if (traced && bins.isNotEmpty()) {
                                    binLog.add(
                                        org.json
                                            .JSONObject()
                                            .put(
                                                "timeMs",
                                                samples.session.wallStart + bins.first().index * 10,
                                            )
                                            .put("kind", "motion")
                                            .put("first10ms", bins.first().index)
                                            .put(
                                                "accel_mag_max",
                                                org.json.JSONArray(bins.map { it.magnitude }),
                                            )
                                            .put(
                                                "touched",
                                                org.json.JSONArray(
                                                    bins.map { if (it.touched) 1 else 0 }
                                                ),
                                            )
                                    )
                                    if (binLog.size >= 20) {
                                        app.field.measurements(samples.session.wallStart, binLog)
                                        binLog.clear()
                                    }
                                }
                                if (
                                    app.rooms.progress.value != null &&
                                        app.rooms.packet(
                                            rawPacket,
                                            rawCount,
                                            pcm,
                                            offset,
                                            frames,
                                            bins,
                                            checkNotNull(route.value),
                                            captureEnd,
                                        )
                                )
                                    app.scope.launch {
                                        if (token == generation)
                                            changeSession(app, !app.rooms.stopListeningAfter)
                                    }
                                offset += pcm.size
                                samples.append(pcm, rows, frames)
                                if (rows.isNotEmpty() && token == generation)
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
                    throw e
                } finally {
                    beat = 0
                    sensor?.close()
                    if (motion === sensor) motion = null
                    if (binLog.isNotEmpty())
                        app.field.measurements(
                            binLog.first().getLong("timeMs") -
                                binLog.first().getLong("first10ms") * 10,
                            binLog,
                        )
                    // A newer segment must not inherit a room check or self-test from this one.
                    if (token == generation) runCatching { app.rooms.finish() }
                    writer?.let {
                        app.selfTest.finish(
                            it,
                            if (timeLimit) "20-minute limit reached." else stopReason,
                        )
                    }
                }
        }

    /** Android asks for memory back: keep only the newest feedback clips. */
    internal fun trimMemory() = clips.trimToSize(8)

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
        app.rooms.finish()
        app.selfTest.stopping()
        worker?.cancel()
        worker = null
        current.value = null
        roomLevel.value = 0f
        ring = null
        beat = 0
        app.reliability.captureEnded()
        app.presenter.endRehearsal()
        app.presenter.dismiss()
    }
}
