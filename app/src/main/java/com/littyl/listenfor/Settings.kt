package com.littyl.listenfor

import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon as PlatformIcon
import android.os.Build
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp

@Composable
internal fun Choice(
    s: String,
    desc: String,
    active: Boolean,
    multiple: Boolean = false,
    choose: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .semantics {
                if (multiple) toggleableState = ToggleableState(active) else selected = active
            }
            .touch(
                if (multiple && active) Touch.Off else Touch.On,
                if (multiple) Role.Checkbox else Role.RadioButton,
                choose,
            )
            .heightIn(min = if (desc.isEmpty()) 48.dp else 64.dp)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val shape = if (multiple) RoundedCornerShape(4.dp) else CircleShape
        Box(
            Modifier.size(20.dp)
                .background(if (multiple && active) p.accent else Color.Transparent, shape)
                .border(1.5.dp, if (active) p.accent else p.line, shape),
            contentAlignment = Alignment.Center,
        ) {
            if (active && multiple) Glyph(R.drawable.ic_check, p.ink, 16)
            else if (active) Box(Modifier.size(12.dp).background(p.accent, CircleShape))
        }
        Column {
            Label(s, bold = true)
            if (desc.isNotEmpty()) Label(desc, 14, p.muted)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Disclosure(
    title: String,
    value: String = "",
    content: @Composable ColumnScope.() -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column {
        FlowRow(
            Modifier.fillMaxWidth().touch { open = !open }.heightIn(min = 48.dp),
            verticalArrangement = Arrangement.Center,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Glyph(if (open) R.drawable.ic_down else R.drawable.ic_chev, size = 14)
                Label(title, bold = true)
            }
            if (value.isNotEmpty()) Label(value, 14, p.muted)
        }
        if (open) Column(content = content)
    }
}

/** The glow over other apps: the owner's choice, and Android's permission for it. */
/** Clips from answers, missed sounds and checks. Taught sounds are removed on their own page. */
@Composable
private fun DeleteRecordings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    Action("Delete saved recordings", style = ButtonKind.Link, full = false) { asking = true }
    if (done) Label("Deleted.", 14, p.muted)
    if (asking) {
        val listening = SessionService.running
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { asking = false },
            title = { Label("Delete saved recordings?", 20, bold = true) },
            text = {
                Label(
                    if (listening) "Stop listening first."
                    else
                        "This removes clips from answered alerts, missed sounds and checks, and " +
                            "what was learned from them. Sounds you taught stay; remove those " +
                            "from their own page."
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    enabled = !listening,
                    onClick = {
                        asking = false
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                val app = context.engine
                                app.profiles.forgetClips()
                                listOf("room-checks", "self-tests", "field-test").forEach {
                                    java.io.File(app.filesDir, it).deleteRecursively()
                                }
                                java.io.File(app.cacheDir, "field-exports").deleteRecursively()
                            }
                            done = true
                        }
                    },
                ) {
                    androidx.compose.material3.Text("Delete")
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { asking = false }) {
                    androidx.compose.material3.Text("Keep")
                }
            },
            containerColor = p.bg,
        )
    }
}

/** Android asks for full-screen alerts separately. Strong alerts on Android 14 and up need it. */
@Composable
private fun LockScreenRow() {
    val context = LocalContext.current
    val allowed by rememberOnResume(Access::fullScreen)
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Gap(8)
        Label("Over the lock screen", bold = true)
        Label(
            if (allowed) "Allowed. A strong alert can open over the lock screen."
            else "Not allowed. A strong alert is only a notification.",
            14,
            p.muted,
        )
    }
    if (!allowed)
        Action("Open settings", R.drawable.ic_settings, ButtonKind.Link, full = false) {
            Access.open(context, Access.fullScreenSettings(context))
        }
}

@Composable
private fun GlowChoice() {
    val context = LocalContext.current
    val prefs = context.engine.preferences
    val allowed by rememberOnResume(Access::overlay)
    var wanted by remember { mutableStateOf(prefs.getBoolean(ORB, false)) }
    val on = wanted && allowed
    Choice(
        "Glow over other apps",
        when {
            on -> "On. A light in the corner of your film while listening."
            wanted -> "Not allowed yet. Tap, then allow “Display over other apps”."
            else -> "Off. A soft light in the corner when someone’s at the door."
        },
        on,
        true,
    ) {
        wanted = !on
        prefs.edit().putBoolean(ORB, wanted).apply()
        if (wanted && !allowed) Access.open(context, Access.overlaySettings(context))
    }
    if (allowed)
        Action("Show me", R.drawable.ic_play, ButtonKind.Link, full = false) {
            context.engine.orb.preview()
        }
}

@Composable
fun SettingsScreen(
    strong: Boolean,
    strength: (Boolean) -> Unit,
    playback: String,
    play: (String) -> Unit,
    sensitivity: Int,
    sense: (Int) -> Unit,
    names: List<String>,
    off: Set<String>,
    enable: (String, Boolean) -> Unit,
    teach: () -> Unit,
    reteach: (String) -> Unit,
    profile: (String) -> Unit,
    preview: () -> Unit,
    onboarding: () -> Unit,
    masks: () -> Unit,
    fieldTest: () -> Unit,
    fallback: () -> Unit,
    message: String,
    tryIt: () -> Unit = {},
) {
    val context = LocalContext.current
    val prefs = context.engine.preferences
    var unlocked by remember { mutableStateOf(context.engine.field.available) }
    var versionTaps by remember { mutableIntStateOf(0) }
    Page {
        Title("Settings.")
        if (message.isNotEmpty()) Label(message, color = p.accent)
        Column(Modifier.entrance()) {
            Group("Alerts")
            var heads by remember { mutableStateOf(prefs.getBoolean("heads-up", true)) }
            Choice(
                "Heads-up for maybe-knocks",
                "A quiet tick keeps your movie playing.",
                heads,
                true,
            ) {
                heads = !heads
                prefs.edit().putBoolean("heads-up", heads).apply()
            }
            GlowChoice()
            Gap(16)
            Label("Alert strength", bold = true)
            Gap(8)
            Column(
                Modifier.fillMaxWidth().background(p.panel, corner).padding(horizontal = 16.dp)
            ) {
                Choice(
                    "Gentle",
                    when (playback) {
                        "Pause + chime" -> "Notification, pause and chime"
                        "Vibrate only" -> "Notification and vibration"
                        else -> "Notification, lower volume and chime"
                    },
                    !strong,
                ) {
                    strength(false)
                }
                Line()
                Choice("Strong", "Full screen, flash and long vibration", strong) { strength(true) }
            }
            Gap(8)
            if (strong) {
                Label(
                    "Android may show a notification first. Tap Open for the full alert.",
                    color = p.muted,
                )
                if (Build.VERSION.SDK_INT >= 34) LockScreenRow()
            } else
                Disclosure("Gentle playback", playback) {
                    listOf("Pause + chime", "Lower volume + chime", "Vibrate only").forEach {
                        Choice(it, "", it == playback) { play(it) }
                    }
                }
            Gap(8)
            Action("Preview an alert", R.drawable.ic_play, ButtonKind.Secondary, click = preview)
            Action("Try it with a real knock", R.drawable.ic_knock, ButtonKind.Link, full = false, click = tryIt)
        }
        Column(Modifier.entrance()) {
            Group("Feel")
            Gap(8)
            var haptics by remember { mutableStateOf(Haptics.enabled(context)) }
            val view = LocalView.current
            Choice("Haptics", "Gentle taps as you use the app.", haptics, true) {
                haptics = !haptics
                Haptics.setEnabled(context, haptics)
                if (haptics) Haptics.play(view, Haptic.Success)
            }
        }
        Action(
            "Field test",
            R.drawable.ic_mic,
            ButtonKind.Secondary,
            titleKey = "field",
            click = fieldTest,
        )
        Column(Modifier.entrance()) {
            Group("Sounds")
            Gap(8)
            names.forEach { name ->
                val on = name !in off
                Row(
                    Modifier.fillMaxWidth()
                        .semantics { toggleableState = ToggleableState(on) }
                        .touch(if (on) Touch.Off else Touch.On, Role.Switch) { enable(name, !on) }
                        .heightIn(min = 56.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    FactIcon(soundIcon(name), on)
                    Label(name, bold = true, mod = Modifier.weight(1f))
                    Box(
                        Modifier.size(48.dp, 32.dp)
                            .background(if (on) p.accent else p.panel, CircleShape)
                            .border(2.dp, if (on) p.accent else p.line, CircleShape)
                            .padding(horizontal = 5.dp),
                        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
                    ) {
                        Box(
                            Modifier.size(if (on) 22.dp else 16.dp)
                                .background(if (on) p.ink else p.line, CircleShape)
                        )
                    }
                }
                Action("$name sensitivity", style = ButtonKind.Link, full = false) { profile(name) }
                if (name !in detectableSounds) {
                    if (context.engine.profiles.info(name)?.needsExamples == true)
                        Label("This profile needs three clear examples.", color = p.muted)
                    Action("Teach again", style = ButtonKind.Link, full = false) { reteach(name) }
                    ProfileActions(context.engine, name)
                }
                Line()
            }
            Action(
                "Teach a sound",
                R.drawable.ic_plus,
                ButtonKind.Link,
                full = false,
                titleKey = "teach",
                click = teach,
            )
            Gap(8)
            val sensitivityLevels = listOf("Low", "Balanced", "High")
            Disclosure("Detection sensitivity", sensitivityLevels[sensitivity]) {
                sensitivityLevels.forEachIndexed { i, s ->
                    Choice(s, "", i == sensitivity) { sense(i) }
                }
            }
        }
        Column(Modifier.entrance()) {
            Group("Battery")
            Gap(16)
            Label("The microphone uses battery until you stop listening.", color = p.muted)
            Gap(8)
            val allowed by rememberOnResume(Access::battery)
            Disclosure("Background listening help", if (allowed) "Allowed" else "Not set") {
                val guide = remember { makerGuide(Build.MANUFACTURER) }
                Label("On ${guide.maker}:", color = p.muted)
                guide.steps.forEachIndexed { i, step -> Label("${i + 1}. $step", color = p.muted) }
                Action("Open settings", R.drawable.ic_settings, ButtonKind.Link, full = false) {
                    Access.open(context, Access.appDetails(context))
                }
            }
        }
        Column(Modifier.entrance()) {
            Group("Privacy")
            Gap(16)
            Label(OFFLINE_TITLE + ". " + OFFLINE_LINE, color = p.muted)
            Gap(8)
            Label(KEPT_LINE, color = p.muted)
            DeleteRecordings()
            Gap(8)
            Label("Free and open source.", 14, p.muted)
            val version = "Version ${BuildConfig.VERSION_NAME}"
            if (prefs.getBoolean("advanced", false))
                Disclosure("Advanced listening") {
                    var adapt by remember { mutableStateOf(prefs.getBoolean("room-adapt", false)) }
                    Choice(
                        "Adapt to room noise",
                        "Learn from longer listening sessions.",
                        adapt,
                        true,
                    ) {
                        adapt = !adapt
                        prefs.edit().putBoolean("room-adapt", adapt).apply()
                    }
                }

            Action(version, style = ButtonKind.Link, full = false) {
                if (++versionTaps == 7) {
                    versionTaps = 0
                    unlocked = !unlocked
                    prefs
                        .edit()
                        .putBoolean("fieldTest", unlocked)
                        .putBoolean("advanced", !prefs.getBoolean("advanced", false))
                        .apply()
                    android.widget.Toast.makeText(
                            context,
                            if (unlocked) "Extra field tools enabled"
                            else "Extra field tools hidden",
                            android.widget.Toast.LENGTH_SHORT,
                        )
                        .show()
                }
            }
        }
        Column(Modifier.entrance()) {
            Line()
            Action(
                "Getting started",
                R.drawable.ic_arrow,
                ButtonKind.Link,
                full = false,
                click = onboarding,
            )
            Disclosure("Android previews") {
                Action(
                    "Strong notification fallback",
                    R.drawable.ic_bell,
                    ButtonKind.Link,
                    full = false,
                    click = fallback,
                )
                Action(
                    "Launcher icon",
                    R.drawable.ic_arrow,
                    ButtonKind.Link,
                    full = false,
                    titleKey = "masks",
                    click = masks,
                )
                if (Build.VERSION.SDK_INT >= 33)
                    Action(
                        "Add Quick Settings tile",
                        R.drawable.ic_plus,
                        ButtonKind.Link,
                        full = false,
                    ) {
                        context
                            .getSystemService(StatusBarManager::class.java)
                            .requestAddTileService(
                                ComponentName(context, ListenTile::class.java),
                                "Vinu",
                                PlatformIcon.createWithResource(context, R.drawable.mark),
                                context.mainExecutor,
                            ) {}
                    }
                Action("Notification settings", R.drawable.ic_bell, ButtonKind.Link, full = false) {
                    context.startActivity(
                        Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(
                                android.provider.Settings.EXTRA_APP_PACKAGE,
                                context.packageName,
                            )
                    )
                }
            }
        }
    }
}

@Composable
fun Masks(back: () -> Unit) {
    val ctx = LocalContext.current
    Page(
        footer = {
            Action("View on Home screen", R.drawable.ic_arrow, ButtonKind.Secondary) {
                ctx.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
            }
        }
    ) {
        Back("Launcher icon", back, "masks")
        Title("The door mark.")
        Box(
            Modifier.fillMaxWidth().background(p.panel, corner).padding(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(144.dp).background(hex(0x204BEB), RoundedCornerShape(32.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Glyph(R.drawable.mark, Color.White, 98)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("Round", "Squircle", "Square", "Themed").forEachIndexed { i, s ->
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        Modifier.size(56.dp)
                            .background(
                                if (i == 3) p.fg else hex(0x204BEB),
                                when (i) {
                                    0 -> CircleShape
                                    2 -> RoundedCornerShape(0.dp)
                                    else -> corner
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Glyph(R.drawable.mark, if (i == 3) p.bg else Color.White, 38)
                    }
                    Label(s, 13, center = true)
                }
            }
        }
        Column {
            Line()
            Row(
                Modifier.padding(vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(
                    Modifier.size(48.dp).background(hex(0x204BEB), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph(R.drawable.mark, Color.White, 32)
                }
                Column {
                    Label("Vinu", bold = true)
                    Label("48 dp · Launcher size", 14, p.muted)
                }
            }
            Line()
        }
    }
}
