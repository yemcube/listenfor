package com.littyl.listenfor

import android.content.ActivityNotFoundException
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun SelfTestScreen(app: ListenFor, back: () -> Unit, start: () -> Unit, message: String) {
    val tests = app.selfTest
    val phase by tests.phase.collectAsStateWithLifecycle()
    val latest by tests.latest.collectAsStateWithLifecycle()
    val notice by tests.notice.collectAsStateWithLifecycle()
    val elapsedStart by tests.elapsedStart.collectAsStateWithLifecycle()
    var selected by rememberSaveable(latest) { mutableStateOf(latest) }
    var sessions by remember { mutableStateOf(emptyList<String>()) }
    var newTest by rememberSaveable(latest) { mutableStateOf(false) }
    var choose by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(latest) { sessions = tests.recordings() }
    val review = selected != null && phase == TestPhase.Idle && !newTest
    val id = selected
    Page(gap = 16) {
        Back("Field test", back)
        Title("Self-test", titleKey = "self-test")
        if (message.isNotBlank()) Label(message, 14, p.accent)
        if (review && id != null) {
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            var ticks by remember(id) { mutableStateOf(tests.ticks(id)) }
            var exporting by remember { mutableStateOf(false) }
            var error by remember(id) { mutableStateOf("") }
            Group("Recorded ${testDate(id)}")
            Label("Tick what you actually did.", 19, bold = true)
            for ((key, label) in selfTestSteps) {
                val on = key in ticks
                Row(
                    Modifier.fillMaxWidth()
                        .semantics { toggleableState = ToggleableState(on) }
                        .touch(if (on) Touch.Off else Touch.On, role = Role.Checkbox) {
                            ticks = if (on) ticks - key else ticks + key
                            tests.setTicks(id, ticks)
                        }
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Glyph(
                        if (on) R.drawable.ic_check else R.drawable.ic_circle,
                        if (on) p.accent else p.muted,
                    )
                    Label(label)
                }
            }
            if (error.isNotEmpty()) Label(error, 14, p.accent)
            Action(
                if (exporting) "Preparing zip…" else "Export",
                R.drawable.ic_arrow,
                enabled = !exporting,
            ) {
                scope.launch {
                    exporting = true
                    try {
                        context.startActivity(tests.export(id))
                    } catch (_: IOException) {
                        error = "Could not create the zip. Check free storage and try again."
                    } catch (_: ActivityNotFoundException) {
                        error = "Android sharing is unavailable."
                    } finally {
                        exporting = false
                    }
                }
            }
            Action("New self-test", R.drawable.ic_plus, ButtonKind.Secondary) { newTest = true }
            ReviewMoments(tests, id)
            if (sessions.size > 1) {
                Action("Previous recordings", style = ButtonKind.Link) { choose = !choose }
                if (choose)
                    for (other in sessions.filter { it != id }) Action(
                        testDate(other),
                        style = ButtonKind.Secondary,
                    ) {
                        selected = other
                        choose = false
                    }
            }
        } else {
            when (phase) {
                TestPhase.Idle -> {
                    Label("Put the phone where you usually watch, with the mic uncovered.")
                    Label(
                        "For a realistic test, start a movie on your Bluetooth headphones.",
                        color = p.muted,
                    )
                    Panel {
                        Note(
                            R.drawable.ic_mic,
                            "Records continuously until you stop (max 20 min). Stays on this phone until you export.",
                        )
                    }
                    Action("Start self-test", R.drawable.ic_play, kind = Touch.On, click = start)
                }
                TestPhase.Recording -> {
                    Panel {
                        Group("Recording self-test")
                        RecordingClock(elapsedStart)
                        Action("Stop", R.drawable.ic_stop, kind = Touch.Off) {
                            changeSession(app, false)
                        }
                    }
                }
                TestPhase.Starting -> Label("Opening the phone microphone…")
                TestPhase.Saving -> Label("Saving your recording…")
            }
            Column(Modifier.entrance(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Group("At the door")
                Label("Go outside and close the door. Wait about 10 seconds between groups.")
                Label("1. Knock softly in three groups.")
                Label("2. Knock normally in three groups.")
                Label("3. Knock hard in three groups.")
                Label("4. Ring the bell three times.")
            }
            Panel {
                Group("Back inside")
                Label(
                    "Leave the room as you normally would. Move around and make ordinary household noise for five minutes."
                )
                Label("Tap Stop, tick what you did, then export the recording.")
            }
            if (phase == TestPhase.Idle && latest != null)
                Action("Review last recording", style = ButtonKind.Link) {
                    selected = latest
                    newTest = false
                }
        }
        if (notice.isNotBlank()) Label(notice, 14, p.accent)
    }
}

private fun testDate(id: String): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM)
        .format(Date(id.substringBefore('-').toLong()))

@Composable
private fun RecordingClock(start: Long) {
    var seconds by remember(start) { mutableLongStateOf(0) }
    LaunchedEffect(start) {
        while (true) {
            seconds =
                ((SystemClock.elapsedRealtime() - start) / 1000).coerceIn(
                    0,
                    SELF_TEST_SECONDS.toLong(),
                )
            delay(500)
        }
    }
    Label("%d:%02d".format(seconds / 60, seconds % 60), 40, serif = true)
}
