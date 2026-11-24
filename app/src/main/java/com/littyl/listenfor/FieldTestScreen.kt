package com.littyl.listenfor

import android.media.AudioManager
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun FieldTestScreen(
    app: ListenFor,
    back: () -> Unit,
    start: () -> Unit,
    selfTest: () -> Unit,
    roomChecks: () -> Unit,
    message: String,
) {
    val context = LocalContext.current
    val field = app.field
    val session by app.listening.session.collectAsStateWithLifecycle()
    val route by app.listening.route.collectAsStateWithLifecycle()
    val latency by app.listening.lastLatencyMs.collectAsStateWithLifecycle()
    val recent by field.recent.collectAsStateWithLifecycle()
    val notice by field.notice.collectAsStateWithLifecycle()
    val busy by field.busy.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val owner = LocalLifecycleOwner.current
    var output by remember { mutableStateOf("Checking…") }
    var mode by remember { mutableStateOf("Checking…") }
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val audio = context.getSystemService(AudioManager::class.java)
            while (true) {
                output = mediaOutput(context)
                mode = modeName(audio.mode)
                delay(1000)
            }
        }
    }

    fun mark(label: String, caption: String) {
        if (busy) return
        val clip = app.listening.mark(label)
        if (clip == null) {
            field.notice.value = "Waiting for microphone samples. Tap again in a moment."
            return
        }
        app.scope.launch {
            field.busy.value = true
            field.notice.value = "Saving clip…"
            try {
                field.save(clip)
                val seconds =
                    String.format(Locale.getDefault(), "%.1f", clip.pcm.size.toDouble() / RATE)
                field.notice.value = "Saved $caption · $seconds s"
            } catch (_: IOException) {
                field.notice.value = "Could not save the clip. Check free space and try again."
            } finally {
                field.busy.value = false
            }
        }
    }

    Page(gap = 18) {
        Back("Settings", back)
        Title(
            "Field test",
            if (!field.available) "Review recordings from your seat."
            else if (session == null) "Start listening to mark a sound."
            else "Mark what you heard. Each tap saves the last 30 seconds available.",
            titleKey = "field",
        )
        Action("Room checks", R.drawable.ic_mic, ButtonKind.Secondary, click = roomChecks)
        if (!field.available) return@Page
        Action(
            "Self-test",
            R.drawable.ic_mic,
            ButtonKind.Secondary,
            titleKey = "self-test",
            click = selfTest,
        )
        Column(Modifier.entrance(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (session == null) {
                if (message.isNotBlank()) Label(message, color = p.accent)
                Action("Start listening", R.drawable.ic_play, kind = Touch.On, click = start)
            } else {
                Action(
                    "Real knock just now",
                    R.drawable.ic_knock,
                    kind = Touch.Confirm,
                    enabled = !busy,
                ) {
                    mark("real-knock", "knock")
                }
                Action(
                    "Real doorbell just now",
                    R.drawable.ic_bell,
                    ButtonKind.Secondary,
                    kind = Touch.Confirm,
                    enabled = !busy,
                ) {
                    mark("real-doorbell", "doorbell")
                }
                Action(
                    "That alert was wrong",
                    R.drawable.ic_no,
                    ButtonKind.Secondary,
                    kind = Touch.Confirm,
                    enabled = !busy,
                ) {
                    mark("wrong-alert", "false alert")
                }
            }
            if (notice.isNotEmpty())
                Label(
                    notice,
                    14,
                    p.accent,
                    mod = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
        }
        Column(Modifier.entrance(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Group("Detector log")
            if (recent.isEmpty())
                Label("Waiting for a detection or near-threshold candidate.", 14, p.muted)
            val clock = remember { DateFormat.getTimeInstance(DateFormat.MEDIUM) }
            for (row in recent.take(4)) {
                LevelBar(
                    row.confidence,
                    row.threshold.toFloat(),
                    row.name + " score and alert levels",
                    row.soft.toFloat(),
                )
                val score = String.format(Locale.getDefault(), "%.3f", row.confidence)
                Label("${clock.format(Date(row.timeMs))} · ${row.name} · ${row.kind}", bold = true)
                Label(
                    "$score · Heads-up %.3f · Alert %.3f".format(row.soft, row.threshold),
                    14,
                    p.muted,
                )
            }
            if (recent.size > 4) Label("Export includes the full log.", 14, p.muted)
        }
        for (diagnostics in listOf(true, false)) {
            Action(
                if (diagnostics) "Share diagnostics" else "Export field clips",
                R.drawable.ic_arrow,
                ButtonKind.Secondary,
                enabled = !busy,
            ) {
                scope.launch {
                    field.busy.value = true
                    try {
                        val chooser = if (diagnostics) field.diagnostics() else field.export()
                        context.startActivity(chooser)
                        field.notice.value = ""
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: IOException) {
                        field.notice.value = e.localizedMessage ?: "Could not create the zip."
                    } catch (_: android.content.ActivityNotFoundException) {
                        field.notice.value = "Android sharing is unavailable."
                    } finally {
                        field.busy.value = false
                    }
                }
            }
        }
        Panel {
            Label("Diagnostics", 20, bold = true)
            if (session == null)
                Label(
                    if (route == null) "Microphone idle" else "Last microphone session",
                    14,
                    p.muted,
                )
            Reading("Detector", MODEL_VERSION)
            Reading("Input", route?.input ?: "Idle")
            Reading("Channels", route?.channels?.toString() ?: "Idle")
            Reading(
                "Unprocessed supported",
                route?.let { if (it.unprocessed) "Yes" else "No" } ?: "Idle",
            )
            Reading("Routed input type", route?.type?.toString() ?: "Idle")
            Reading("Source", route?.source ?: "Idle")
            Reading("Capture rate", route?.let { "${it.rate} Hz" } ?: "Idle")
            Reading(
                "Session silenced",
                route?.silenced?.let { if (it) "Yes" else "No" } ?: "Unavailable",
            )
            Reading("Audio mode", mode)
            Reading("Media output", output)
            Reading("Decision to notification", latency?.let { "$it ms" } ?: "No alert yet")
        }
    }
}

@Composable
private fun Reading(label: String, value: String) {
    Column {
        Label(label, 13, p.muted)
        Label(value)
    }
}
