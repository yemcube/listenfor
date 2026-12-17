package com.littyl.listenfor

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Everything the first run can ask the app to do. */
internal class SetupActions(
    val go: (SetupStep) -> Unit,
    val leave: () -> Unit,
    /** The door is unusual: straight into Quick teach. */
    val teach: () -> Unit,
    /** Done. `true` starts listening, if the microphone is allowed. */
    val finish: (Boolean) -> Unit,
    val skipAll: () -> Unit,
)

@Composable
internal fun Setup(app: ListenFor, step: SetupStep, replay: Boolean, actions: SetupActions) {
    val previous = stepBefore(step)
    Column(Modifier.fillMaxSize()) {
        if (previous != null) BackRow { actions.go(previous) }
        else if (replay)
            Box(Modifier.padding(horizontal = 24.dp)) { Back("Settings", actions.leave) }
        Box(Modifier.weight(1f)) {
            MovingPage(
                step,
                depth = { it.ordinal },
                previous = previous,
                onBack = previous?.let { { actions.go(it) } },
                axis = true,
            ) { page ->
                Box(Modifier.fillMaxSize().background(p.bg)) {
                    when (page) {
                        SetupStep.Welcome ->
                            Welcome({ actions.go(SetupStep.Door) }, actions.skipAll)
                        SetupStep.Door -> DoorQuestion(app, actions)
                    }
                }
            }
        }
    }
}

@Composable
private fun BackRow(back: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 24.dp)) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).touch(click = back),
            contentAlignment = Alignment.Center,
        ) {
            Glyph(R.drawable.ic_back, desc = "Back")
        }
    }
}

@Composable
private fun Heading(title: String, body: String, size: Int = 40) {
    Column(Modifier.entrance(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Label(title, if (largeType) 30 else size, serif = true, mod = Modifier.semantics { heading() })
        if (body.isNotEmpty()) Label(body, 17, p.muted)
    }
}

@Composable
private fun Fact(icon: Int, title: String, body: String = "") {
    Row(
        Modifier.entrance().fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FactIcon(icon)
        Column(Modifier.weight(1f)) {
            Label(title, bold = true)
            if (body.isNotEmpty()) Label(body, 14, p.muted)
        }
    }
}

/**
 * The one button asks for the microphone and then, on Android 13 and up, for notifications. They
 * come back to back as the system's own dialogs, with no page of explanation in front of each.
 */
@Composable
private fun Welcome(next: () -> Unit, skipAll: () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current as Activity
    val micNow by rememberOnResume(Access::mic)
    // The microphone was refused; the page then offers it again, or moving on without it.
    var refused by rememberSaveable { mutableStateOf(false) }
    // Android has stopped asking, so only its settings page can allow it now.
    var blocked by rememberSaveable { mutableStateOf(false) }
    val request =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (Access.mic(context)) next()
            else {
                refused = true
                blocked =
                    !activity.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
            }
        }
    fun ask() {
        val wanted = buildList {
            if (!Access.mic(context)) add(Manifest.permission.RECORD_AUDIO)
            if (
                Build.VERSION.SDK_INT >= 33 &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                        PackageManager.PERMISSION_GRANTED
            )
                add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (wanted.isEmpty()) next() else request.launch(wanted.toTypedArray())
    }
    // Back from Android's settings with the microphone allowed.
    LaunchedEffect(micNow) { if (refused && micNow) next() }
    Page(
        gap = 20,
        footer = {
            if (refused) {
                if (blocked)
                    Action("Open settings", R.drawable.ic_settings) {
                        Access.open(context, Access.appDetails(context))
                    }
                else Action("Allow microphone", R.drawable.ic_mic, click = ::ask)
                Action("Not now", style = ButtonKind.Link, click = next)
            } else {
                Action("Start listening", R.drawable.ic_play, kind = Touch.ListenOn, click = ::ask)
                Action("Skip setup", style = ButtonKind.Link, click = skipAll)
            }
        },
    ) {
        Door(
            Engraving.Live,
            Modifier.sharedHero()
                .fillMaxWidth()
                .then(if (largeType) Modifier.height(96.dp) else Modifier.aspectRatio(400f / 230f))
                .clip(corner),
        )
        Heading("Hear your door while you wear headphones.", "")
        Fact(R.drawable.ic_mic, "Your phone’s own mic listens", "Put it down where you watch.")
        Fact(
            R.drawable.ic_head,
            "Your sound never changes",
            "Music and films keep their full quality.",
        )
        Fact(R.drawable.ic_lock, OFFLINE_TITLE, OFFLINE_LINE)
        if (refused)
            Label(
                "Vinu can’t hear your door without the microphone.",
                15,
                p.accent,
                mod = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
    }
}

/**
 * The only question. A normal door needs nothing more; an unusual one goes straight to Quick teach.
 * Not sure starts like Yes and leaves Teach on Home for later.
 */
@Composable
private fun DoorQuestion(app: ListenFor, actions: SetupActions) {
    Page(
        gap = 16,
        footer = { Note(R.drawable.ic_phone, "Leave your phone where you sit.", true) },
    ) {
        DoorScene(false)
        Heading(
            "Does your door sound like most doors?",
            "Vinu already knows a normal knock and doorbell.",
        )
        OptionCard(
            "Yes, a normal knock or doorbell",
            "Start with the built-in sounds.",
            R.drawable.ic_knock,
        ) {
            actions.finish(true)
        }
        OptionCard(
            "No, it’s different",
            "A buzzer, a tune, a gate or a special knock. Teach it in about a minute.",
            R.drawable.ic_ear,
            click = actions.teach,
        )
        OptionCard("Not sure", "Start now. You can teach it later.", R.drawable.ic_clock) {
            app.preferences.leave(Later.Teach, true)
            actions.finish(true)
        }
    }
}

/** A large tappable choice. With `selected` set it behaves as a radio button. */
@Composable
internal fun OptionCard(
    title: String,
    body: String = "",
    icon: Int? = null,
    badge: String = "",
    selected: Boolean? = null,
    haptic: Touch = Touch.Tap,
    click: () -> Unit,
) {
    val on = selected == true
    Row(
        Modifier.entrance()
            .fillMaxWidth()
            .clip(corner)
            .background(p.panel)
            .border(if (on) 2.dp else 1.dp, if (on) p.accent else p.line, corner)
            .then(if (selected != null) Modifier.semantics { this.selected = on } else Modifier)
            .touch(haptic, if (selected != null) Role.RadioButton else Role.Button, click)
            .heightIn(min = 60.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Glyph(icon, p.accent, 26)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (badge.isNotEmpty()) Label(badge, 13, p.accent, true)
            Label(title, 18, bold = true)
            if (body.isNotEmpty()) Label(body, 14, p.muted)
        }
        if (selected != null) {
            if (on) Glyph(R.drawable.ic_check, p.accent, 22) else Spacer(Modifier.size(22.dp))
        } else Glyph(R.drawable.ic_chev, p.muted, 16)
    }
}

/** [doorTaught] for composition: the names answer at once, the saved checks are listed off-main. */
@Composable
internal fun rememberDoorTaught(app: ListenFor): Boolean {
    val names by app.profiles.names.collectAsStateWithLifecycle()
    return produceState(names.any { it !in detectableSounds }, names) {
            value = withContext(Dispatchers.IO) { doorTaught(app) }
        }
        .value
}

/** True once the app has a sound of the user's own: a taught sound or a finished door check. */
internal fun doorTaught(app: ListenFor) =
    app.profiles.names.value.any { it !in detectableSounds } || app.rooms.sessions().isNotEmpty()

private enum class Trial {
    Idle,
    Listening,
    Unsure,
    Heard,
}

/**
 * Knock twice and see Vinu hear it. A card on Home opens it, and so does Settings. While it is on
 * screen what it hears is a test: nothing pauses and nothing is saved.
 */
@Composable
internal fun TryIt(app: ListenFor, from: String, back: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val session by app.listening.session.collectAsStateWithLifecycle()
    val mic by rememberOnResume(Access::mic)
    var asked by remember { mutableStateOf(false) }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            asked = true
            if (it) changeSession(context, true)
        }
    var heard by rememberSaveable { mutableStateOf("") }
    var knocks by remember { mutableIntStateOf(0) }
    var impacts by remember { mutableIntStateOf(0) }
    // Set the instant the detector fires, a moment before the screen says so.
    var caught by remember { mutableStateOf(false) }
    var unsure by remember { mutableStateOf(false) }
    var slow by remember { mutableStateOf(false) }
    var burst by remember { mutableIntStateOf(0) }
    val level = remember { mutableFloatStateOf(0f) }
    val live = session != null
    LifecycleResumeEffect(Unit) {
        app.rehearsing = true
        onPauseOrDispose { app.rehearsing = false }
    }
    DisposableEffect(Unit) { onDispose { app.presenter.endRehearsal() } }
    LaunchedEffect(live) {
        if (!live) {
            level.floatValue = 0f
            return@LaunchedEffect
        }
        val counter = Impacts()
        // Timed, not counted: a silent room repeats the same level, which a StateFlow only sends once.
        val settled = SystemClock.elapsedRealtime() + 800
        app.listening.roomLevel.collect {
            val above = (it - app.listening.noiseFloor.value).coerceAtLeast(0f)
            level.floatValue = (above * 3f).coerceAtMost(1f)
            // The floor settles over the first second of capture.
            val now = SystemClock.elapsedRealtime()
            if (now > settled && !caught && heard.isEmpty() && counter.heard(above, now)) {
                unsure = false
                knocks = (knocks + 1).coerceAtMost(2)
                impacts++
                Haptics.impact(view)
            }
        }
    }
    // Sounds, then quiet, and the detector didn't take them for a knock.
    LaunchedEffect(impacts) {
        if (impacts == 0) return@LaunchedEffect
        delay(1600)
        if (heard.isEmpty()) {
            unsure = true
            knocks = 0
        }
    }
    LaunchedEffect(Unit) {
        app.listening.events.collect {
            if (!caught && heard.isEmpty() && !it.update) {
                caught = true
                knocks = 2
                // Let the second dot be seen filling before the celebration.
                delay(260)
                heard = it.name
                app.preferences.edit().putBoolean(TRIED, true).apply()
                burst++
                Haptics.play(view, Haptic.Success)
                // The notification vibrates the knock itself; without one, the app plays it.
                if (!Access.notifications(context)) {
                    delay(700)
                    Haptics.play(view, Haptic.Knock)
                }
            }
        }
    }
    LaunchedEffect(live, heard) {
        slow = false
        if (live && heard.isEmpty()) {
            delay(20_000)
            slow = true
        }
    }
    val trial =
        when {
            heard.isNotEmpty() -> Trial.Heard
            !live -> Trial.Idle
            unsure -> Trial.Unsure
            else -> Trial.Listening
        }
    Page(
        gap = 16,
        footer = {
            when {
                trial == Trial.Heard -> Action("Done", R.drawable.ic_check, click = back)
                !live ->
                    Action("Start listening", R.drawable.ic_play, kind = Touch.ListenOn) {
                        if (Access.mic(context)) changeSession(context, true)
                        else permission.launch(Manifest.permission.RECORD_AUDIO)
                    }
            }
            if (trial != Trial.Heard)
                Action("Not now", style = ButtonKind.Link, click = back)
        },
    ) {
        Back(from, back)
        LiveRings(
            live,
            trial == Trial.Heard,
            { level.floatValue },
            if (trial == Trial.Heard) 2 else knocks,
            burst,
        )
        Heading(
            when (trial) {
                Trial.Heard -> if (heard == "Doorbell") "Heard your bell." else "Heard your knock."
                else -> "Try it now."
            },
            when (trial) {
                Trial.Heard -> "That’s it working. This is what you’ll get when someone’s at the door."
                else ->
                    "Put the phone down. Knock twice on a door or wall nearby, without touching the phone."
            },
        )
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            when (trial) {
                Trial.Idle ->
                    if (!mic && asked) StatusNote(false, "Allow the microphone to try it.")
                Trial.Listening ->
                    StatusNote(
                        false,
                        when (knocks) {
                            0 -> "Listening… knock twice."
                            1 -> "One. Knock again."
                            else -> "Two. Checking…"
                        },
                    )
                Trial.Unsure ->
                    StatusNote(false, "I heard something, but not a knock. Try a bit firmer.")
                Trial.Heard ->
                    StatusNote(
                        true,
                        when (heard) {
                            "Knock" -> "Matched the built-in knock"
                            "Doorbell" -> "Matched the doorbell"
                            else -> "Matched your own sound: $heard"
                        },
                    )
            }
        }
        if (slow && trial != Trial.Heard)
            Label(
                "Still nothing? The built-in knock is careful. Teaching your own door works much better.",
                15,
                p.muted,
                mod = Modifier.entrance(),
            )
    }
}
