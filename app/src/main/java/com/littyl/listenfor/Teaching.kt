package com.littyl.listenfor

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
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

@Composable
fun NameSound(
    name: String,
    update: (String) -> Unit,
    existing: List<String>,
    knock: Boolean,
    setKnock: (Boolean) -> Unit,
    message: String,
    back: () -> Unit,
    /** Set while teaching is part of setup: carry on without it and teach later from Home. */
    skip: (() -> Unit)? = null,
    next: () -> Unit,
) {
    var error by rememberSaveable { mutableStateOf("") }
    Page(
        footer = {
            Action(
                "Continue",
                R.drawable.ic_arrow,
                kind =
                    if (name.isBlank() || detectableSounds.any { it.equals(name.trim(), true) })
                        Touch.Reject
                    else Touch.Tap,
            ) {
                error =
                    when {
                        name.isBlank() -> "Enter a sound name."
                        detectableSounds.any { it.equals(name.trim(), true) } ->
                            "Choose a different name. This sound is already in your list."
                        else -> ""
                    }
                if (error.isEmpty()) next()
            }
            if (skip != null) Action("Skip, teach later", style = ButtonKind.Link, click = skip)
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
                        Haptics.play(view, Haptic.Press)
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
        if (existing.drop(2).any { it.equals(name.trim(), true) })
            Label("Saving three new examples will replace this sound’s training.", color = p.muted)
        Panel {
            Label("What are you teaching?", 20, bold = true)
            Choice("Bell, alarm or chime", "", !knock) { setKnock(false) }
            Choice("Knocks on my door", "", knock) { setKnock(true) }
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
fun SoundAdded(name: String, setup: Boolean, test: () -> Unit, done: () -> Unit) {
    var burst by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { if (burst == 0) burst = 1 }
    val mic = Access.mic(androidx.compose.ui.platform.LocalContext.current)
    Page(
        footer = {
            // In setup this is the last step: it ends on Home, listening when the mic is allowed.
            if (setup && mic) Action("Start listening", R.drawable.ic_play, kind = Touch.ListenOn, click = done)
            else if (setup) Action("Go to Home", R.drawable.ic_home, click = done)
            else Action("Back to Home", R.drawable.ic_home, click = done)
        }
    ) {
        if (!setup) Back("Teach a sound", done)
        Box(contentAlignment = Alignment.Center) {
            Door(Engraving.Idle, Modifier.fillMaxWidth().aspectRatio(400f / 199f).clip(corner))
            Burst(burst, Modifier.matchParentSize())
        }
        if (!setup)
            Action("Test it from your seat", R.drawable.ic_ear, ButtonKind.Secondary, click = test)
        Title(
            "Sound added.",
            if (setup) "$name is saved and armed. Vinu will listen for it."
            else "$name is saved and armed. Start listening on Home to hear alerts.",
        )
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
