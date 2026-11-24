package com.littyl.listenfor

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

@Composable
fun NameSound(
    name: String,
    update: (String) -> Unit,
    existing: List<String>,
    message: String,
    back: () -> Unit,
    next: () -> Unit,
) {
    var error by rememberSaveable { mutableStateOf("") }
    Page(
        footer = {
            Action(
                "Continue",
                R.drawable.ic_arrow,
                kind =
                    if (name.isBlank() || existing.any { it.equals(name.trim(), true) })
                        Touch.Reject
                    else Touch.Tap,
            ) {
                error =
                    when {
                        name.isBlank() -> "Enter a sound name."
                        existing.any { it.equals(name.trim(), true) } ->
                            "Choose a different name. This sound is already in your list."
                        else -> ""
                    }
                if (error.isEmpty()) next()
            }
        }
    ) {
        Back("Teach a sound", back, "teach")
        if (message.isNotEmpty()) Label(message, color = p.accent)
        Title("Name your sound.", "Choose a name you’ll recognize when it appears in an alert.")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Label("Sound name")
            val interaction = remember { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            val view = LocalView.current
            LaunchedEffect(interaction) {
                interaction.interactions.collect {
                    if (it is PressInteraction.Release)
                        view.performHapticFeedback(Touch.Tap.pattern())
                }
            }
            BasicTextField(
                name,
                {
                    if (it.length <= 40) {
                        update(it)
                        error = ""
                    }
                },
                interactionSource = interaction,
                singleLine = true,
                textStyle = TextStyle(color = p.fg, fontFamily = Sans, fontSize = 16.sp),
                cursorBrush = SolidColor(p.accent),
                modifier =
                    Modifier.fillMaxWidth()
                        .clip(corner)
                        .pressFeedback()
                        .semantics { contentDescription = "Sound name" }
                        .background(p.panel, corner)
                        .border(
                            if (focused) 2.dp else 1.dp,
                            if (focused) p.accent else p.line,
                            corner,
                        )
                        .heightIn(min = 52.dp)
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                decorationBox = { inner ->
                    Box {
                        if (name.isEmpty()) Label("Kitchen timer", color = p.muted)
                        inner()
                    }
                },
            )
            if (error.isNotEmpty())
                Label(
                    error,
                    14,
                    p.accent,
                    mod = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
        }
        Panel {
            Label("Three examples", 20, bold = true)
            Label(
                "Make the same sound three times, with your phone where you usually listen.",
                color = p.muted,
            )
        }
    }
}

@Composable
fun Example(
    name: String,
    number: Int,
    recorder: ExampleRecorder,
    back: () -> Unit,
    save: () -> Unit,
) {
    var tries by rememberSaveable { mutableIntStateOf(0) }
    var quality by remember { mutableStateOf(SampleQuality.Ready) }
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf("") }
    val level = recorder.level.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { recorder.finish() }
    val view = LocalView.current
    LaunchedEffect(tries, quality) {
        if (quality == SampleQuality.Recording) {
            quality = recorder.record(name, number, tries)
            view.performHapticFeedback(
                (if (quality == SampleQuality.Good) Touch.Confirm else Touch.Reject).pattern()
            )
        }
    }
    fun record() {
        tries++
        quality = SampleQuality.Recording
    }
    val good = quality == SampleQuality.Good
    Page(
        footer = {
            when (quality) {
                SampleQuality.Good -> {
                    Action(
                        if (number == 3) "Save sound" else "Save example",
                        R.drawable.ic_check,
                        kind = Touch.Confirm,
                        click = {
                            if (!saving)
                                scope.launch {
                                    saving = true
                                    if (recorder.accept(name, number)) save()
                                    else saveError = "Could not save this example. Try again."
                                    saving = false
                                }
                        },
                    )
                    Action("Record again", style = ButtonKind.Link, click = ::record)
                }
                SampleQuality.Recording ->
                    Action(
                        "Finish recording",
                        R.drawable.ic_stop,
                        ButtonKind.Secondary,
                        click = recorder::finish,
                    )
                else ->
                    Action(
                        if (quality == SampleQuality.Quiet) "Try again" else "Record example",
                        R.drawable.ic_mic,
                        click = ::record,
                    )
            }
        }
    ) {
        Back("Teach a sound", back, "teach")
        Title("Example $number of 3", name)
        if (saveError.isNotEmpty()) Label(saveError, color = p.accent)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (i in 1..3) {
                val color = if (i <= number) p.accent else p.muted
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalDivider(color = color, thickness = 2.dp)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val current = i == number
                        Box(
                            Modifier.size(24.dp)
                                .border(1.dp, color, CircleShape)
                                .then(
                                    if (current) Modifier.background(color, CircleShape)
                                    else Modifier
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (i < number) Glyph(R.drawable.ic_check, color, 14)
                            else Label("$i", 13, if (current) p.ink else color)
                        }
                        Label(
                            if (i < number) "Saved" else if (current) "Current" else "Next",
                            14,
                            color,
                        )
                    }
                }
            }
        }
        Panel {
            Meter(true, quality, p.accent) {
                if (quality == SampleQuality.Recording) level.value else 1f
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(if (good) R.drawable.ic_check else R.drawable.ic_mic)
                Label(
                    when (quality) {
                        SampleQuality.Good -> "Good level"
                        SampleQuality.Quiet -> "Too quiet or too short"
                        SampleQuality.Unavailable -> "Microphone unavailable"
                        SampleQuality.Recording -> "Recording…"
                        else -> "Ready to record"
                    },
                    20,
                    bold = true,
                    mod = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            Gap(8)
            Label(
                when (quality) {
                    SampleQuality.Good -> "This example is clear enough to save."
                    SampleQuality.Unavailable -> recorder.error
                    SampleQuality.Quiet -> "Move the phone closer and try this example again."
                    SampleQuality.Recording -> "Make the sound now."
                    else -> "Tap record, then make the sound once."
                },
                color = p.muted,
                center = true,
                mod = Modifier.fillMaxWidth(),
            )
        }
        Note(R.drawable.ic_mic, "Examples stay on this phone.")
    }
}

@Composable
fun SoundAdded(name: String, home: () -> Unit) {
    Page(footer = { Action("Back to Home", R.drawable.ic_home, click = home) }) {
        Back("Teach a sound", home)
        Door(Engraving.Idle, Modifier.fillMaxWidth().aspectRatio(400f / 199f).clip(corner))
        Title("Sound added.", "Three examples of $name are saved for future personal matching.")
        Column {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Glyph(R.drawable.ic_check)
                Label(name, bold = true, mod = Modifier.weight(1f))
                Label("3 examples saved", 14, p.muted)
            }
            Line()
        }
    }
}
