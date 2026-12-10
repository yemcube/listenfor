package com.littyl.listenfor

import android.Manifest
import android.app.Activity
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** Everything a setup step can ask the app to do. */
internal class SetupActions(
    val go: (SetupStep) -> Unit,
    val leave: () -> Unit,
    val teach: () -> Unit,
    val room: () -> Unit,
    val listen: (Boolean) -> Unit,
    val finish: (Boolean) -> Unit,
    val skipAll: () -> Unit,
    val strength: (Boolean) -> Unit,
    val playback: (String) -> Unit,
)

internal data class SetupChoices(val strong: Boolean, val playback: String)

@Composable
internal fun Setup(
    app: ListenFor,
    step: SetupStep,
    replay: Boolean,
    choices: SetupChoices,
    actions: SetupActions,
) {
    val steps = setupSteps(choices.strong, Build.VERSION.SDK_INT)
    val previous = stepBefore(step, steps)
    fun move(next: SetupStep, skipped: Boolean) {
        app.preferences.markStep(step, skipped)
        actions.go(next)
    }
    Column(Modifier.fillMaxSize()) {
        if (step != SetupStep.Welcome)
            Progress(steps, step) { if (previous != null) actions.go(previous) }
        else if (replay)
            Box(Modifier.padding(horizontal = 24.dp)) { Back("Settings", actions.leave) }
        Box(Modifier.weight(1f)) {
            MovingPage(
                step,
                depth = { it.ordinal },
                previous = previous,
                onBack = previous?.let { { actions.go(it) } },
            ) { page ->
                val next = stepAfter(page, steps)
                val forward = { move(next, false) }
                val skip = { move(next, true) }
                Box(Modifier.fillMaxSize().background(p.bg)) {
                    when (page) {
                        SetupStep.Welcome -> Welcome(forward, actions.skipAll)
                        SetupStep.How -> HowItWorks(forward)
                        SetupStep.Microphone -> MicrophoneStep(app, forward, skip)
                        SetupStep.Notifications -> NotificationStep(app, forward, skip)
                        SetupStep.Headphones -> HeadphoneStep(app, forward)
                        SetupStep.Spot -> SpotStep(app, forward)
                        SetupStep.Teach -> TeachStep(app, actions, forward, skip)
                        SetupStep.Alerts -> AlertStep(app, choices, actions, forward)
                        SetupStep.FullScreen -> FullScreenStep(forward, skip)
                        SetupStep.Battery -> BatteryStep(forward, skip)
                        SetupStep.TryIt -> TryItStep(app, actions, forward, skip)
                        SetupStep.Done -> DoneStep(app, actions)
                    }
                }
            }
        }
    }
}

@Composable
private fun Progress(steps: List<SetupStep>, step: SetupStep, back: () -> Unit) {
    val shown = steps.filter { it != SetupStep.Welcome }
    val index = shown.indexOf(step).coerceAtLeast(0)
    val filled by
        animateFloatAsState(
            index + 1f,
            if (Reduced.current) snap() else Motion.smooth(),
            label = "progress",
        )
    val accent = p.accent
    val track = p.panel
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).touch(click = back),
            contentAlignment = Alignment.Center,
        ) {
            Glyph(R.drawable.ic_back, desc = "Back")
        }
        Box(
            Modifier.weight(1f)
                .height(6.dp)
                .clearAndSetSemantics { contentDescription = "Step ${index + 1} of ${shown.size}" }
                .drawBehind {
                    val gap = 4.dp.toPx()
                    val width = (size.width - gap * (shown.size - 1)) / shown.size
                    val radius = CornerRadius(size.height / 2)
                    repeat(shown.size) { i ->
                        val x = i * (width + gap)
                        drawRoundRect(
                            track,
                            androidx.compose.ui.geometry.Offset(x, 0f),
                            Size(width, size.height),
                            radius,
                        )
                        val part = (filled - i).coerceIn(0f, 1f)
                        if (part > 0f)
                            drawRoundRect(
                                accent,
                                androidx.compose.ui.geometry.Offset(x, 0f),
                                Size(width * part, size.height),
                                radius,
                            )
                    }
                }
        )
        Label("${index + 1}/${shown.size}", 13, p.muted, mod = Modifier.clearAndSetSemantics {})
    }
}

@Composable
private fun Heading(title: String, body: String, size: Int = 40) {
    Column(Modifier.entrance(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
        Box(
            Modifier.size(44.dp).background(p.panel, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Glyph(icon, p.accent, 22)
        }
        Column(Modifier.weight(1f)) {
            Label(title, bold = true)
            if (body.isNotEmpty()) Label(body, 14, p.muted)
        }
    }
}

/** A live status line, announced when it changes. */
@Composable
private fun Status(done: Boolean, text: String) {
    Row(
        Modifier.entrance()
            .fillMaxWidth()
            .background(p.panel, corner)
            .border(1.dp, if (done) p.accent else p.line, corner)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(if (done) R.drawable.ic_check else R.drawable.ic_circle, p.accent, 20)
        Label(text, bold = true, mod = Modifier.weight(1f))
    }
}

/** Play the success haptic when something flips to done while the step is on screen. */
@Composable
private fun Celebrate(done: Boolean) {
    val view = LocalView.current
    var was by rememberSaveable { mutableStateOf(done) }
    LaunchedEffect(done) {
        if (done && !was) Haptics.play(view, Haptic.Success)
        was = done
    }
}

@Composable
private fun Welcome(next: () -> Unit, skipAll: () -> Unit) {
    Page(
        gap = 20,
        footer = {
            Action("Get started", R.drawable.ic_arrow, click = next)
            Action("Skip setup", style = ButtonKind.Link, click = skipAll)
        },
    ) {
        Door(
            Engraving.Live,
            Modifier.entrance()
                .fillMaxWidth()
                .then(if (largeType) Modifier.height(96.dp) else Modifier.aspectRatio(400f / 230f))
                .clip(corner),
        )
        Heading("Hear your door while you wear headphones.", "", 46)
        Fact(R.drawable.ic_mic, "Your phone’s own mic listens", "Put it down where you watch.")
        Fact(
            R.drawable.ic_head,
            "Your sound never changes",
            "Music and films keep their full quality.",
        )
        Fact(R.drawable.ic_lock, "Nothing leaves your phone", "No account. No internet.")
    }
}

@Composable
private fun HowItWorks(next: () -> Unit) {
    val reduced = Reduced.current
    val view = LocalView.current
    // An infinite transition, so tests and screen readers see the page as settled.
    val clock =
        if (reduced) remember { mutableFloatStateOf(.8f) }
        else
            rememberInfiniteTransition(label = "story")
                .animateFloat(
                    0f,
                    1.18f, // The last part is a held pause on the finished picture.
                    infiniteRepeatable(tween(6100, easing = LinearEasing)),
                    label = "story clock",
                )
    LaunchedEffect(reduced) {
        // Let the first knock be felt as well as seen.
        if (!reduced) {
            delay(360)
            Haptics.play(view, Haptic.Knock)
        }
    }
    val phase by remember(clock) { derivedStateOf { scenePhase(clock.value.coerceAtMost(1f)) } }
    Page(footer = { Action("Next", R.drawable.ic_arrow, click = next) }) {
        SetupScene(
            { clock.value.coerceAtMost(1f) },
            Modifier.entrance()
                .fillMaxWidth()
                .aspectRatio(400f / 220f)
                .clip(corner)
                .background(p.panel)
                .semantics {
                    contentDescription =
                        "A knock at the door reaches the phone beside the sofa, which sends a tick to the headphones."
                },
        )
        Heading("How it works", "")
        listOf(
                "Someone knocks or rings.",
                "Your phone hears it from where you sit.",
                "Your headphones tick. A sure knock pauses the film.",
            )
            .forEachIndexed { i, text ->
                val on = !reduced && phase == i
                Row(
                    Modifier.entrance().fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(32.dp).background(if (on) p.accent else p.panel, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Label("${i + 1}", 14, if (on) p.ink else p.accent, true)
                    }
                    Label(text, 17, if (on || reduced) p.fg else p.muted, on, Modifier.weight(1f))
                }
            }
    }
}

/**
 * A runtime permission with its reason. After a refusal Android may not ask again, so the button then
 * opens the app's settings page instead.
 */
@Composable
private fun PermissionStep(
    granted: Boolean,
    permission: String,
    settings: () -> Unit,
    allow: String,
    refused: String,
    next: () -> Unit,
    skip: () -> Unit,
    result: (Boolean) -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val activity = LocalActivity.current as Activity
    var denied by rememberSaveable { mutableStateOf(false) }
    var blocked by rememberSaveable { mutableStateOf(false) }
    val request =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            denied = !it
            blocked = !it && !activity.shouldShowRequestPermissionRationale(permission)
            result(it)
        }
    Celebrate(granted)
    Page(
        footer = {
            if (granted) Action("Next", R.drawable.ic_arrow, click = next)
            else {
                if (blocked) Action("Open settings", R.drawable.ic_settings, click = settings)
                else Action(allow, R.drawable.ic_arrow) { request.launch(permission) }
                Action("Skip for now", style = ButtonKind.Link, click = skip)
            }
        }
    ) {
        content()
        if (denied && !granted) Label(refused, 15, p.accent, mod = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}

@Composable
private fun MicrophoneStep(app: ListenFor, next: () -> Unit, skip: () -> Unit) {
    val context = LocalContext.current
    var asked by remember { mutableIntStateOf(0) }
    val resumed by rememberOnResume(Access::mic)
    val granted = remember(resumed, asked) { Access.mic(context) }
    PermissionStep(
        granted,
        Manifest.permission.RECORD_AUDIO,
        { Access.open(context, Access.appDetails(context)) },
        "Allow microphone",
        "Listen For can’t hear your door without it. You can allow it later.",
        next,
        skip,
        { asked++ },
    ) {
        Emblem(R.drawable.ic_mic, done = granted)
        Heading(
            "Let your phone listen.",
            "To hear a knock, the microphone has to be on while you watch.",
        )
        Fact(R.drawable.ic_lock, "Checked on this phone", "The app has no internet access.")
        Fact(R.drawable.ic_stop, "You start and stop it", "It never switches on by itself.")
        if (granted) Status(true, "Microphone is allowed")
    }
}

@Composable
private fun NotificationStep(app: ListenFor, next: () -> Unit, skip: () -> Unit) {
    val context = LocalContext.current
    var asked by remember { mutableIntStateOf(0) }
    val resumed by rememberOnResume(Access::notifications)
    val granted = remember(resumed, asked) { Access.notifications(context) }
    PermissionStep(
        granted,
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS
        else Manifest.permission.RECORD_AUDIO,
        { Access.open(context, Access.notificationSettings(context)) },
        "Allow notifications",
        "Without notifications you only get the sound in your headphones.",
        next,
        skip,
        { asked++ },
    ) {
        Emblem(R.drawable.ic_bell, done = granted)
        Heading("See who’s there.", "A notification shows what was heard, even over your film.")
        Fact(R.drawable.ic_no, "Say when it’s wrong", "One tap on “Not a knock” helps it learn.")
        Fact(R.drawable.ic_ear, "A quiet note while listening", "It stays until you tap Stop.")
        if (granted) Status(true, "Notifications are allowed")
    }
}

private fun headphoneName(app: ListenFor): String? {
    if (headphoneKind(app) == "none" && selectedMediaOutput(app).bluetooth != true) return null
    return selectedMediaOutput(app).description.substringAfter("· ", "your headphones")
}

@Composable
private fun HeadphoneStep(app: ListenFor, next: () -> Unit) {
    val view = LocalView.current
    val name by
        produceState(headphoneName(app)) {
            while (true) {
                value = headphoneName(app)
                delay(1000)
            }
        }
    Celebrate(name != null)
    Page(
        footer = {
            Action("Play a test tick", R.drawable.ic_play, ButtonKind.Secondary) {
                app.presenter.preview(headsUp = true)
                Haptics.play(view, Haptic.MaybeTick)
            }
            Action("Next", R.drawable.ic_arrow, click = next)
        }
    ) {
        Emblem(R.drawable.ic_head, done = name != null)
        Heading(
            "Wear your headphones.",
            "Ticks and chimes play wherever your film plays, so you hear them inside your headphones.",
        )
        Status(
            name != null,
            name?.let { "Connected: $it" } ?: "No headphones yet. Connect them any time.",
        )
        Fact(
            R.drawable.ic_mic,
            "The headphone mic stays off",
            "That keeps Bluetooth sound at full quality.",
        )
    }
}

internal val spots = listOf("Sofa", "Bed", "Desk", "Other")

@Composable
private fun SpotStep(app: ListenFor, next: () -> Unit) {
    var spot by remember { mutableStateOf(app.preferences.getString("spot", "Sofa")!!) }
    Page(footer = { Action("Next", R.drawable.ic_arrow, click = next) }) {
        Emblem(R.drawable.ic_map, breathe = false)
        Heading(
            "Where do you watch?",
            "Leave the phone there while you listen. It learns your door from that spot.",
        )
        spots.forEach { value ->
            OptionCard(
                if (value == "Other") "Somewhere else" else value,
                selected = spot == value,
                haptic = Touch.On,
            ) {
                spot = value
                app.preferences.edit().putString("spot", value).apply()
            }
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

/** True once the app has a sound of the user's own: a taught sound or a finished door check. */
internal fun doorTaught(app: ListenFor) =
    app.profiles.names.value.any { it !in detectableSounds } || app.rooms.sessions().isNotEmpty()

@Composable
private fun TeachStep(
    app: ListenFor,
    actions: SetupActions,
    next: () -> Unit,
    skip: () -> Unit,
) {
    val names by app.profiles.names.collectAsStateWithLifecycle()
    val taught = remember(names) { doorTaught(app) }
    Celebrate(taught)
    Page(
        footer = { if (taught) Action("Next", R.drawable.ic_arrow, click = next) }
    ) {
        Emblem(R.drawable.ic_knock, done = taught, breathe = false)
        Heading(
            "Teach it your door.",
            "Every door sounds different. Teaching yours gives far fewer misses.",
        )
        if (taught) Status(true, "Your door is taught")
        OptionCard(
            "Guided door check",
            "About 5 minutes. A voice in your headphones walks you through it.",
            R.drawable.ic_map,
            badge = "Best",
            click = actions.room,
        )
        OptionCard(
            "Quick teach",
            "About 1 minute. Knock three times and save it.",
            R.drawable.ic_mic,
            click = actions.teach,
        )
        if (!taught)
            OptionCard(
                "Use built-in knock for now",
                "It works, but misses more. Teach later from Home.",
                R.drawable.ic_knock,
                click = skip,
            )
    }
}

@Composable
private fun AlertStep(
    app: ListenFor,
    choices: SetupChoices,
    actions: SetupActions,
    next: () -> Unit,
) {
    val view = LocalView.current
    var heads by remember { mutableStateOf(app.preferences.getBoolean("heads-up", true)) }
    fun preview(headsUp: Boolean, playback: String = choices.playback) {
        app.presenter.preview(headsUp, playback)
        Haptics.play(view, if (headsUp) Haptic.MaybeTick else Haptic.Knock)
    }
    Page(footer = { Action("Next", R.drawable.ic_arrow, click = next) }) {
        Heading("How should it tell you?", "Try each one. You can change them later.")
        Column(Modifier.entrance()) {
            Group("Maybe a knock")
            Choice("A quiet tick", "Your film keeps playing.", heads, true) {
                heads = !heads
                app.preferences.edit().putBoolean("heads-up", heads).apply()
                if (heads) preview(true)
            }
            Action("Hear the tick", R.drawable.ic_play, ButtonKind.Link, full = false) {
                preview(true)
            }
        }
        Column(Modifier.entrance()) {
            Group("Sure it’s your door")
            listOf(
                    "Pause + chime" to "Pause and chime",
                    "Lower volume + chime" to "Lower the volume and chime",
                    "Vibrate only" to "Vibrate only",
                )
                .forEach { (value, title) ->
                    Choice(title, "", value == choices.playback) {
                        actions.playback(value)
                        if (value != "Vibrate only") preview(false, value)
                        else Haptics.play(view, Haptic.Knock)
                    }
                }
            Action("Preview a knock alert", R.drawable.ic_play, ButtonKind.Link, full = false) {
                preview(false)
            }
        }
        Column(Modifier.entrance()) {
            Group("Hard to miss")
            Choice(
                "Strong alerts",
                "Full screen, flash and long vibration.",
                choices.strong,
                true,
            ) {
                actions.strength(!choices.strong)
            }
        }
    }
}

@Composable
private fun FullScreenStep(next: () -> Unit, skip: () -> Unit) {
    val context = LocalContext.current
    val granted by rememberOnResume(Access::fullScreen)
    Celebrate(granted)
    Page(
        footer = {
            if (granted) Action("Next", R.drawable.ic_arrow, click = next)
            else {
                Action("Open settings", R.drawable.ic_settings) {
                    Access.open(context, Access.fullScreenSettings(context))
                }
                Action("Skip for now", style = ButtonKind.Link, click = skip)
            }
        }
    ) {
        Emblem(R.drawable.ic_phone, done = granted)
        Heading(
            "Show it over the lock screen.",
            "Android asks for this separately. Without it, a strong alert is only a notification.",
        )
        Status(
            granted,
            if (granted) "Full-screen alerts are allowed"
            else "Turn on full-screen notifications for Listen For.",
        )
    }
}

@Composable
private fun BatteryStep(next: () -> Unit, skip: () -> Unit) {
    val context = LocalContext.current
    val ready by rememberOnResume(Access::battery)
    val guide = remember { makerGuide(Build.MANUFACTURER) }
    Celebrate(ready)
    Page(
        footer = {
            if (ready) Action("Next", R.drawable.ic_arrow, click = next)
            else {
                Action("Open settings", R.drawable.ic_settings) {
                    Access.open(context, Access.appDetails(context))
                }
                Action("Skip for now", style = ButtonKind.Link, click = skip)
            }
        }
    ) {
        Emblem(R.drawable.ic_battery, done = ready)
        Heading(
            "Keep listening, screen off.",
            "Phones close background apps to save battery. This stops yours closing Listen For mid-film.",
        )
        if (!ready) {
            Label("On ${guide.maker}", 14, p.accent, true, Modifier.entrance())
            guide.steps.forEachIndexed { i, text ->
                Row(
                    Modifier.entrance().fillMaxWidth().semantics(mergeDescendants = true) {},
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(32.dp).background(p.panel, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Label("${i + 1}", 14, p.accent, true)
                    }
                    Label(text, mod = Modifier.weight(1f))
                }
            }
        }
        Status(ready, if (ready) "Background listening is allowed" else "Not set yet")
    }
}

private enum class Trial {
    Idle,
    Listening,
    Noise,
    Heard,
}

@Composable
private fun TryItStep(
    app: ListenFor,
    actions: SetupActions,
    next: () -> Unit,
    skip: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val session by app.listening.session.collectAsStateWithLifecycle()
    val mic by rememberOnResume(Access::mic)
    var asked by remember { mutableStateOf(false) }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            asked = true
            if (it) actions.listen(true)
        }
    var heard by rememberSaveable { mutableStateOf("") }
    var noise by remember { mutableStateOf(false) }
    var slow by remember { mutableStateOf(false) }
    var burst by remember { mutableIntStateOf(0) }
    val level = remember { Animatable(0f) }
    val live = session != null
    LaunchedEffect(live) {
        if (!live) return@LaunchedEffect
        launchLevel(app, level) { noise = true }
    }
    LaunchedEffect(Unit) {
        app.listening.events.collect {
            if (heard.isEmpty() && !it.update) {
                heard = it.name
                burst++
                Haptics.play(view, Haptic.Success)
                delay(450)
                Haptics.play(view, Haptic.Knock)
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
            noise -> Trial.Noise
            else -> Trial.Listening
        }
    Page(
        footer = {
            when {
                trial == Trial.Heard -> Action("Next", R.drawable.ic_arrow, click = next)
                !live ->
                    Action("Start listening", R.drawable.ic_mic, kind = Touch.ListenOn) {
                        if (Access.mic(context)) actions.listen(true)
                        else permission.launch(Manifest.permission.RECORD_AUDIO)
                    }
            }
            if (trial != Trial.Heard)
                Action("Skip for now", style = ButtonKind.Link) {
                    actions.listen(false)
                    skip()
                }
        }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Emblem(
                if (live) R.drawable.ic_ear else R.drawable.ic_mic,
                done = trial == Trial.Heard,
                breathe = live,
                level = { level.value },
            )
            Burst(burst, Modifier.matchParentSize())
        }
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
        when (trial) {
            Trial.Idle ->
                if (!mic && asked) Status(false, "Allow the microphone to try it.")
            Trial.Listening -> Status(false, "Listening… knock twice.")
            Trial.Noise -> Status(false, "I can hear you. Knock twice, a bit firmer.")
            Trial.Heard -> Status(true, "Alerts are working")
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

/** Follow the room level into the rings, and report the first clear sound above the room's floor. */
private suspend fun launchLevel(
    app: ListenFor,
    level: Animatable<Float, AnimationVector1D>,
    loud: () -> Unit,
) {
    var packets = 0
    app.listening.roomLevel.collect {
        val above = (it - app.listening.noiseFloor.value).coerceAtLeast(0f)
        // The floor settles over the first second of capture.
        if (packets++ > 15 && above > .2f) loud()
        level.snapTo((above * 3f).coerceAtMost(1f))
    }
}

@Composable
private fun DoneStep(app: ListenFor, actions: SetupActions) {
    val context = LocalContext.current
    val view = LocalView.current
    val session by app.listening.session.collectAsStateWithLifecycle()
    val mic by rememberOnResume(Access::mic)
    val notify by rememberOnResume(Access::notifications)
    val battery by rememberOnResume(Access::battery)
    val taught = remember { doorTaught(app) }
    var burst by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        delay(250)
        burst++
        Haptics.play(view, Haptic.Flourish)
    }
    Page(
        footer = {
            if (session != null)
                Action("Go to Home", R.drawable.ic_home) { actions.finish(false) }
            else if (mic) {
                Action("Start listening", R.drawable.ic_play, kind = Touch.ListenOn) {
                    actions.finish(true)
                }
                Action("Not now", style = ButtonKind.Link) { actions.finish(false) }
            } else Action("Go to Home", R.drawable.ic_home) { actions.finish(false) }
        }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Emblem(R.drawable.ic_check)
            Burst(burst, Modifier.matchParentSize())
        }
        Heading(
            "You’re all set.",
            if (session != null) "Listen For is listening now."
            else "Start it before your next film.",
        )
        Column(Modifier.entrance(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Tick(mic, "Microphone")
            Tick(notify, "Notifications")
            Tick(taught, "Your door sound")
            Tick(battery, "Background listening")
        }
        if (!mic || !notify || !taught || !battery)
            Label("Anything left shows on Home, ready when you are.", 14, p.muted, mod = Modifier.entrance())
        Label(
            "While the mic is on, a “Listening” notification stays. Tap Stop there any time.",
            15,
            p.muted,
            mod = Modifier.entrance(),
        )
    }
}

@Composable
private fun Tick(done: Boolean, text: String) {
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            stateDescription = if (done) "Done" else "For later"
        },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(if (done) R.drawable.ic_check else R.drawable.ic_circle, if (done) p.accent else p.muted, 20)
        Label(text, bold = done, color = if (done) p.fg else p.muted, mod = Modifier.weight(1f))
        if (!done) Label("Later", 13, p.muted)
    }
}
