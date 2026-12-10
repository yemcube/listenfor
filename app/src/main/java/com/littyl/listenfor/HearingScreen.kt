package com.littyl.listenfor

import android.media.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.*
import kotlinx.coroutines.*

@Composable
internal fun Playback(): (ShortArray) -> Unit {
    var track by remember { mutableStateOf<AudioTrack?>(null) }
    fun stop() {
        track?.release()
        track = null
    }
    DisposableEffect(Unit) { onDispose { stop() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { stop() }
    return { samples ->
        stop()
        if (samples.isNotEmpty()) {
            val audio =
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(RATE)
                            .build()
                    )
                    .setBufferSizeInBytes(maxOf(1024, samples.size * 2))
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
            track = audio
            if (audio.write(samples, 0, samples.size) > 0) audio.play()
        }
    }
}

@Composable
internal fun Waveform(samples: ShortArray) {
    val bars =
        remember(samples) {
            FloatArray(80) { i ->
                    var peak = 0
                    for (j in i * samples.size / 80 until (i + 1) * samples.size / 80) peak =
                        max(peak, abs(samples[j].toInt()))
                    peak.toFloat()
                }
                .also {
                    val scale = it.maxOrNull()?.coerceAtLeast(1f) ?: 1f
                    for (i in it.indices) it[i] = sqrt(it[i] / scale)
                }
        }
    val accent = p.accent
    Canvas(
        Modifier.fillMaxWidth().height(44.dp).semantics { contentDescription = "Recorded waveform" }
    ) {
        bars.forEachIndexed { i, h ->
            val x = (i + .5f) * size.width / bars.size
            val height = max(1f, h * size.height * .46f)
            drawLine(
                accent,
                Offset(x, center.y - height),
                Offset(x, center.y + height),
                size.width / bars.size * .62f,
            )
        }
    }
}

@Composable
internal fun DropChoice(
    label: String,
    value: String,
    options: List<String>,
    choose: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Column {
        Label(label, 14, p.muted)
        Box {
            Action(value, R.drawable.ic_down, ButtonKind.Secondary) { open = true }
            DropdownMenu(open, { open = false }, containerColor = p.panel) {
                options.forEach { n ->
                    DropdownMenuItem(
                        text = { Label(n) },
                        onClick = {
                            open = false
                            choose(n)
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun LevelBar(value: Float, mark: Float, label: String, soft: Float = mark) {
    LevelBar({ value }, { mark }, label, { soft })
}

/** Reads its numbers while drawing, so a live level never recomposes anything. */
@Composable
internal fun LevelBar(
    value: () -> Float,
    mark: () -> Float,
    label: String,
    soft: () -> Float = mark,
) {
    val ink = p.accent
    val track = p.panel
    val line = p.fg
    Canvas(Modifier.fillMaxWidth().height(20.dp).semantics { contentDescription = label }) {
        drawRect(track, Offset(0f, center.y - 4.dp.toPx()), Size(size.width, 8.dp.toPx()))
        drawRect(
            ink,
            Offset(0f, center.y - 4.dp.toPx()),
            Size(size.width * value().coerceIn(0f, 1f), 8.dp.toPx()),
        )
        val sx = size.width * soft().coerceIn(0f, 1f)
        drawLine(
            line.copy(alpha = .55f),
            Offset(sx, center.y),
            Offset(sx, size.height),
            2.dp.toPx(),
        )
        val x = size.width * mark().coerceIn(0f, 1f)
        drawLine(line, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
    }
}

@Composable
internal fun HearingScreen(app: ListenFor, back: () -> Unit, start: () -> Unit, message: String) {
    val session by app.listening.session.collectAsStateWithLifecycle()
    Page {
        Back("Hearing check", back)
        Title("Knock now to test", "Leave the phone at your seat.")
        if (message.isNotBlank()) Label(message, color = p.accent)
        if (session == null) Action("Start listening", R.drawable.ic_mic, click = start)
        else {
            // Each section follows its own stream, so one update doesn't rebuild the page.
            RoomLoudness(app)
            RecentSounds(app)
            SoundScores(app)
        }
    }
}

@Composable
private fun RoomLoudness(app: ListenFor) {
    val level = app.listening.roomLevel.collectAsStateWithLifecycle()
    val bar = rememberLevel(app.listening.roomLevel, 0f)
    val floor = app.listening.noiseFloor.collectAsStateWithLifecycle()
    // Rounded, so the text changes only when the number does.
    val reading by remember {
        derivedStateOf {
            "${(level.value*65-65).roundToInt()} dBFS · floor ${(floor.value*65-65).roundToInt()} dBFS"
        }
    }
    Column(Modifier.entrance()) {
        Group("Room loudness")
        Label(reading)
        LevelBar({ bar.value }, { floor.value }, "Room level and noise floor")
    }
}

@Composable
private fun RecentSounds(app: ListenFor) {
    val dots = app.listening.activityDots.collectAsStateWithLifecycle()
    Column {
        Group("Recent sounds")
        val ink = p.accent
        val base = p.line
        Canvas(
            Modifier.fillMaxWidth().height(52.dp).semantics {
                contentDescription = "Recent detector activity"
            }
        ) {
            drawLine(base, Offset(0f, center.y), Offset(size.width, center.y))
            val values = dots.value
            values.forEachIndexed { i, v ->
                if (v > .015f)
                    drawCircle(
                        ink,
                        (2 + 6 * v).dp.toPx(),
                        Offset((48 - values.size + i + .5f) * size.width / 48, center.y),
                    )
            }
        }
    }
}

@Composable
private fun SoundScores(app: ListenFor) {
    val frame by app.listening.lastFrame.collectAsStateWithLifecycle()
    Group("Sound scores")
    Label("The short line marks a heads-up. The tall line marks an alert.", 14, p.muted)
    frame?.let { f ->
        f.labels.forEachIndexed { i, n ->
            Column {
                Label("$n · ${(f.scores[i]*100).roundToInt()}%", bold = true)
                LevelBar(
                    f.scores[i],
                    f.thresholds[i].toFloat(),
                    "Heads-up at ${f.softThresholds[i]}, alert at ${f.thresholds[i]}",
                    f.softThresholds[i].toFloat(),
                )
            }
        }
    }
}

@Composable
internal fun MissedReview(
    app: ListenFor,
    id: String,
    at: Long,
    back: () -> Unit,
    saved: () -> Unit,
) {
    val frozen = remember(id) { app.listening.held?.takeIf { it.first == id }?.second }
    val ranges by
        produceState<List<IntRange>?>(null, id) {
            value =
                withContext(Dispatchers.Default) {
                    frozen?.let { missedCandidates(it.pcm) }.orEmpty()
                }
        }
    val chosen = rememberSaveable(id) { mutableStateOf(intArrayOf()) }
    var target by rememberSaveable(id) { mutableStateOf("Knock") }
    var newName by rememberSaveable(id) { mutableStateOf("") }
    var knock by rememberSaveable(id) { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val play = Playback()
    val names by app.profiles.names.collectAsStateWithLifecycle()
    val create = target == "New sound…"
    fun store(none: Boolean) {
        saving = true
        scope.launch {
            try {
                val selection = if (none) emptyList() else chosen.value.map { ranges!![it] }
                app.listening.saveMiss(
                    id,
                    if (none) "" else if (create) newName.trim() else target,
                    at,
                    selection,
                    knock,
                    create,
                )
                saved()
            } catch (e: Exception) {
                error = e.localizedMessage ?: "Could not save. Try again."
            } finally {
                saving = false
            }
        }
    }
    Page(
        footer = {
            if (chosen.value.isNotEmpty())
                Action(
                    "Save selected sounds",
                    R.drawable.ic_check,
                    enabled = !saving && (!create || newName.isNotBlank()),
                    kind = Touch.Confirm,
                ) {
                    store(false)
                }
            Action("None of these", style = ButtonKind.Link, enabled = !saving) { store(true) }
        }
    ) {
        Back("Missed a sound", back)
        Title(
            "Which was it?",
            "Play the sounds. Select any that match. The clips stay on this phone.",
        )
        if (ranges == null) Label("Finding sounds…")
        else if (ranges!!.isEmpty())
            Label(
                if (frozen == null) "Start listening to catch a sound next time."
                else "No clear sound in the held audio."
            )
        else {
            Label("Last ${(frozen!!.pcm.size+RATE-1)/RATE} seconds", bold = true)
            val ink = p.accent
            val line = p.line
            Canvas(
                Modifier.fillMaxWidth().height(36.dp).semantics {
                    contentDescription = "Candidate positions, oldest to newest"
                }
            ) {
                drawLine(line, Offset(0f, center.y), Offset(size.width, center.y), 2.dp.toPx())
                ranges!!.forEachIndexed { i, r ->
                    val x = r.first.toFloat() / frozen.pcm.size * size.width
                    val w =
                        maxOf(
                            4.dp.toPx(),
                            (r.last - r.first + 1).toFloat() / frozen.pcm.size * size.width,
                        )
                    val height = if (i in chosen.value) 30.dp.toPx() else 14.dp.toPx()
                    drawRect(ink, Offset(x, center.y - height / 2), Size(w, height))
                }
            }
            ranges!!.forEachIndexed { i, r ->
                val seconds = (frozen.pcm.size - r.first) / RATE
                val picked = i in chosen.value
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Box(Modifier.weight(1f)) {
                        Choice("${seconds}s ago", "", picked, multiple = true) {
                            chosen.value =
                                if (picked) chosen.value.filter { it != i }.toIntArray()
                                else chosen.value + i
                        }
                    }
                    Action("Play", R.drawable.ic_play, ButtonKind.Link, full = false) {
                        play(frozen.pcm.copyOfRange(r.first, r.last + 1))
                    }
                }
                Line()
            }
            DropChoice("Save for", target, names + "New sound…") { target = it }
            if (create) {
                OutlinedTextField(
                    newName,
                    { if (it.length <= 40) newName = it },
                    label = { Label("Sound name") },
                    singleLine = true,
                )
                Choice("Knock", "", knock) { knock = true }
                Choice("Bell, alarm or chime", "", !knock) { knock = false }
            }
        }
        if (error.isNotBlank()) Label(error, color = p.accent)
    }
}
