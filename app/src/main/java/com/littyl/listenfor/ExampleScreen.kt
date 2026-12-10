package com.littyl.listenfor

import android.media.MediaPlayer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import java.io.IOException
import kotlinx.coroutines.*

@Composable
internal fun Example(
    name: String,
    number: Int,
    app: ListenFor,
    draft: String,
    knock: Boolean,
    alone: Boolean,
    mode: (Boolean) -> Unit,
    back: () -> Unit,
    save: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val dir = remember(draft) { app.profiles.draft(draft) }
    val review = File(dir, "review-$number.wav")
    val recorder = app.recorder
    var quality by rememberSaveable { mutableStateOf(SampleQuality.Ready) }
    var bars by rememberSaveable { mutableStateOf(floatArrayOf()) }
    var start by rememberSaveable { mutableFloatStateOf(0f) }
    var end by rememberSaveable { mutableFloatStateOf(0f) }
    var error by rememberSaveable { mutableStateOf("") }
    var countdown by remember { mutableIntStateOf(0) }
    var job by remember { mutableStateOf<Job?>(null) }
    var saving by remember { mutableStateOf(false) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    val level = recorder.level.collectAsStateWithLifecycle()
    val working = job != null
    val good = quality == SampleQuality.Good
    fun stopPlayer() {
        player?.release()
        player = null
    }
    fun play() {
        stopPlayer()
        try {
            val next = MediaPlayer()
            player = next
            next.setDataSource(review.path)
            next.setOnCompletionListener { stopPlayer() }
            next.prepare()
            next.start()
        } catch (_: Exception) {
            stopPlayer()
            error = "Could not play this example. Record it again."
        }
    }
    DisposableEffect(working) {
        if (working) view.keepScreenOn = true
        onDispose { if (working) view.keepScreenOn = false }
    }
    DisposableEffect(Unit) { onDispose { player?.release() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        stopPlayer()
        if (job != null) {
            job?.cancel()
            quality = SampleQuality.Ready
            error = "Recording interrupted. Tap Record to try again."
        }
    }
    LaunchedEffect(Unit) {
        if (number == 3 && app.profiles.info(name)?.folder == dir.name) {
            save()
            return@LaunchedEffect
        }
        if (quality == SampleQuality.Recording || (good && !review.isFile)) {
            quality = SampleQuality.Ready
            error = "Tap Record to take this example again."
        }
    }
    fun record(solo: Boolean) {
        if (job != null || saving) return
        stopPlayer()
        bars = floatArrayOf()
        error = ""
        quality = SampleQuality.Ready
        job =
            scope.launch {
                try {
                    for (i in (if (solo) 20 else 3) downTo 1) {
                        countdown = i
                        delay(1000)
                    }
                    countdown = 0
                    quality = SampleQuality.Recording
                    val (found, size) = recorder.capture(review, solo, knock)
                    start = found.start.toFloat() / maxOf(1, size)
                    end = found.end.toFloat() / maxOf(1, size)
                    bars = found.bars
                    quality = found.quality
                    Haptics.play(
                        view,
                        if (quality == SampleQuality.Good) Haptic.Captured else Haptic.Error,
                    )
                    if (solo && quality == SampleQuality.Good) play()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    quality = SampleQuality.Unavailable
                    error =
                        if (e is IOException)
                            "Could not store the example. Free some space and try again."
                        else e.localizedMessage ?: "Microphone interrupted. Try again."
                } finally {
                    countdown = 0
                    job = null
                }
            }
    }
    fun accept() {
        if (saving) return
        saving = true
        stopPlayer()
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    saveWav(File(dir, "$number.wav"), readExample(review))
                    if (number == 3) app.profiles.commit(draft, name, knock)
                }
                review.delete()
                Haptics.play(view, if (number == 3) Haptic.Success else Haptic.Accepted)
                save()
            } catch (e: IOException) {
                Haptics.play(view, Haptic.Error)
                error = "Could not save. Check the examples and free space, then try again."
            } finally {
                saving = false
            }
        }
    }
    Page(
        gap = 16,
        footer = {
            when {
                countdown > 0 ->
                    Action("Cancel countdown", style = ButtonKind.Secondary) { job?.cancel() }
                working ->
                    Action(
                        "Finish recording",
                        R.drawable.ic_stop,
                        ButtonKind.Secondary,
                        click = recorder::finish,
                    )
                good -> {
                    Action(
                        if (number == 3) "Save sound"
                        else if (alone) "Yes, use example" else "Use example",
                        R.drawable.ic_check,
                        enabled = !saving,
                        click = ::accept,
                    )
                    Action(
                        "Try again",
                        style = ButtonKind.Link,
                        enabled = !saving,
                        click = { record(alone) },
                    )
                }
                else ->
                    Action(
                        if (quality == SampleQuality.Ready) "Record" else "Try again",
                        R.drawable.ic_mic,
                        click = { record(alone) },
                    )
            }
        },
    ) {
        Back("Teach a sound", back, "teach")
        Title("Example $number of 3", name)
        if (!working && quality == SampleQuality.Ready) {
            Label(
                "Tap Record once. Then make the sound one time, the way it normally happens. Ring the bell once, or knock like a visitor would, with 3–4 knocks. Recording stops by itself."
            )
            Panel {
                Choice(
                    "I’ll make the sound here",
                    "Start after 3 seconds. Record up to 8 seconds.",
                    !alone,
                ) {
                    mode(false)
                }
                Choice(
                    "I’m alone — give me time",
                    "Start after 20 seconds. Record for 60 seconds.",
                    alone,
                ) {
                    mode(true)
                }
            }
            if (alone)
                Label(
                    "Put the phone where you watch, go to the door, and ring or knock.",
                    color = p.muted,
                )
        } else {
            Panel {
                val caption =
                    when {
                        countdown > 0 -> "Recording starts in $countdown s"
                        working -> "Recording…"
                        good -> "Good"
                        quality == SampleQuality.Quiet ->
                            "Too quiet. Move closer or make it louder."
                        quality == SampleQuality.Noise -> "Too much noise. Try again."
                        else -> "Recording interrupted"
                    }
                Label(
                    caption,
                    20,
                    bold = true,
                    mod = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                if (working) {
                    Meter(true, quality, p.accent) { level.value }
                    Label(
                        if (countdown > 0 && alone) "Go to the door."
                        else if (countdown > 0) "Get ready." else "Make the sound once.",
                        color = p.muted,
                    )
                } else if (bars.isNotEmpty()) {
                    val accent = p.accent
                    val muted = p.muted
                    Canvas(
                        Modifier.fillMaxWidth().height(76.dp).semantics {
                            contentDescription = "Recorded waveform. Selected sound highlighted."
                        }
                    ) {
                        val w = size.width / bars.size
                        drawRect(
                            accent.copy(alpha = .14f),
                            Offset(start * size.width, 0f),
                            Size((end - start) * size.width, size.height),
                        )
                        for (i in bars.indices) {
                            val h = maxOf(1f, bars[i] * size.height * .46f)
                            val x = (i + .5f) * w
                            drawLine(
                                if (x / size.width in start..end) accent else muted,
                                Offset(x, center.y - h),
                                Offset(x, center.y + h),
                                w * .65f,
                            )
                        }
                    }
                    if (alone && good) Label("Is this the sound?", bold = true)
                    Action(
                        if (player == null) "Play found sound" else "Stop playback",
                        R.drawable.ic_play,
                        ButtonKind.Secondary,
                    ) {
                        if (player == null) play() else stopPlayer()
                    }
                }
            }
        }
        if (error.isNotBlank())
            Label(
                error,
                color = p.accent,
                mod = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
    }
}

@Composable
internal fun ProfileActions(app: ListenFor, name: String) {
    var action by rememberSaveable(name) { mutableStateOf("") }
    var text by rememberSaveable(name) { mutableStateOf(name) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Row {
        Action("Rename", style = ButtonKind.Link, full = false) {
            action = "Rename"
            text = name
            error = ""
        }
        Action("Forget", style = ButtonKind.Link, full = false) {
            action = "Forget"
            error = ""
        }
    }
    if (action.isNotEmpty())
        AlertDialog(
            onDismissRequest = { action = "" },
            title = {
                Label(if (action == "Forget") "Forget $name?" else "Rename sound", 20, bold = true)
            },
            text = {
                Column {
                    if (action == "Rename")
                        OutlinedTextField(
                            text,
                            { if (it.length <= 40) text = it },
                            singleLine = true,
                            label = { Text("Sound name") },
                        )
                    else Label("This removes the profile and its training examples.")
                    if (error.isNotEmpty()) Label(error, color = p.accent)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val replacement = if (action == "Rename") text.trim() else null
                        // Renaming and forgetting rewrite files, so not on the main thread.
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    app.profiles.manage(name, replacement)
                                }
                                action = ""
                            } catch (e: IOException) {
                                error = e.localizedMessage ?: "Could not save the change."
                            }
                        }
                    }
                ) {
                    Text(action)
                }
            },
            dismissButton = { TextButton(onClick = { action = "" }) { Text("Cancel") } },
            containerColor = p.bg,
        )
}
