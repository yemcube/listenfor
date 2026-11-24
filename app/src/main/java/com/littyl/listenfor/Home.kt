package com.littyl.listenfor

import android.os.SystemClock
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow

@Composable
fun Onboard(page: Screen, back: () -> Unit, next: () -> Unit, skip: () -> Unit) {
    val i = listOf(Screen.Welcome, Screen.Microphone, Screen.Notifications).indexOf(page)
    Page(
        footer = {
            Action(
                listOf("Continue", "Allow microphone", "Allow notifications")[i],
                R.drawable.ic_arrow,
                click = next,
            )
            if (i > 0)
                Action(
                    if (i == 1) "Skip for now" else "Maybe later",
                    style = ButtonKind.Link,
                    click = skip,
                )
        }
    ) {
        Back("Getting started · ${i+1} of 3", back)
        if (i == 0)
            Door(Engraving.Idle, Modifier.fillMaxWidth().aspectRatio(400f / 199f).clip(corner))
        else
            Column {
                Line()
                Row(
                    Modifier.padding(vertical = 22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    Glyph(if (i == 1) R.drawable.ic_mic else R.drawable.ic_bell, p.accent, 48)
                    Label(if (i == 1) "Phone microphone" else "Notifications", 19, p.accent, true)
                }
                Line()
            }
        Title(
            listOf("Hear your door.", "Use your phone’s mic.", "See it the moment it rings.")[i],
            listOf(
                "Keep your headphones on. Listen For can pick up a knock or doorbell while you watch or listen.",
                "Sound is checked on this phone. Your headphone mic stays off, so your audio quality stays the same.",
                "Allow notifications for a visible alert over your movie. You can also choose a short headphone chime and vibration.",
            )[i],
        )
        Panel {
            Label(
                listOf("Ready out of the box", "Audio stays here", "You start each session")[i],
                20,
                bold = true,
            )
            Label(
                listOf(
                    "Knocks and doorbells are ready to use. Teach an unusual sound whenever you like.",
                    "Free and open source. No account, internet connection or audio uploads.",
                    "Android needs one tap to start the microphone. You can stop listening at any time.",
                )[i],
                color = p.muted,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Home(
    session: Session?,
    level: Flow<Float>,
    armed: List<String>,
    strong: Boolean,
    message: String,
    toggle: () -> Unit,
    teach: () -> Unit,
    missed: () -> Unit,
    settings: () -> Unit,
    simulate: () -> Unit,
    hearing: () -> Unit,
    room: () -> Unit,
    profile: (String) -> Unit,
) {
    val updating by
        androidx.compose.ui.platform.LocalContext.current.engine.doors.progress
            .collectAsStateWithLifecycle()
    val live = session != null
    val ratio by
        animateFloatAsState(
            if (live) 400f / 199f else 1.6f,
            if (Reduced.current) snap() else Motion.smooth(),
            label = "listening plate",
        )
    Page(
        gap = 16,
        footer = {
            if (live)
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Action(
                        "Missed a sound",
                        R.drawable.ic_plus,
                        ButtonKind.Link,
                        full = false,
                        click = missed,
                    )
                    if (BuildConfig.DEBUG)
                        Action(
                            "Simulate knock",
                            style = ButtonKind.Link,
                            full = false,
                            click = simulate,
                        )
                }
            Note(
                if (live) R.drawable.ic_battery else R.drawable.ic_head,
                if (live) "The mic uses battery while listening."
                else "Your headphones keep their usual sound.",
                true,
            )
        },
    ) {
        Title(
            if (updating.isNotEmpty()) updating else if (live) "Listening." else "Ready to listen.",
            if (live) "Your phone is listening for your sounds."
            else "Start before your movie or music.",
            56,
        )
        Column(
            Modifier.entrance()
                .fillMaxWidth()
                .clip(corner)
                .background(if (live) p.accent else p.panel)
        ) {
            Door(
                if (live) Engraving.Live else Engraving.Idle,
                if (largeType) Modifier.fillMaxWidth().height(96.dp)
                else Modifier.fillMaxWidth().aspectRatio(ratio),
            )
            val ink = if (live) p.ink else p.fg
            FlowRow(
                Modifier.fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (live) {
                        val envelope =
                            if (Reduced.current) null else level.collectAsStateWithLifecycle(1f)
                        Meter(false, SampleQuality.Good, ink) { envelope?.value ?: 1f }
                    } else Glyph(R.drawable.ic_mic, ink, 20)
                    Label(if (live) "Room level" else "Phone microphone", 14, ink)
                }
                if (session != null) Elapsed(session, ink) else Label("Off", 14, ink, true)
            }
        }
        Action(
            if (live) "Stop listening" else "Start listening",
            if (live) R.drawable.ic_stop else R.drawable.ic_play,
            kind = if (live) Touch.Off else Touch.On,
            click = toggle,
        )
        if (message.isNotEmpty()) Label(message, color = p.accent)
        Action("Hearing check", R.drawable.ic_ear, ButtonKind.Secondary, click = hearing)
        Action("Train at your seat", R.drawable.ic_mic, ButtonKind.Secondary, click = room)
        Column(Modifier.entrance()) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                    Label(if (live) "Listening for" else "Listen for", 20, bold = true)
                }
                Action(
                    "Teach a sound",
                    R.drawable.ic_plus,
                    ButtonKind.Link,
                    full = false,
                    titleKey = "teach",
                    click = teach,
                )
            }
            Gap(8)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                armed.forEach {
                    Row(
                        Modifier.touch { profile(it) }
                            .background(p.panel, RoundedCornerShape(8.dp))
                            .border(1.dp, p.line, RoundedCornerShape(8.dp))
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Glyph(soundIcon(it), size = 19)
                        Label(if (it in detectableSounds) it else "$it · Armed", bold = true)
                    }
                }
                if (armed.isEmpty()) Label("Turn on a sound in Settings.", color = p.muted)
            }
        }
        Column(Modifier.entrance()) {
            Line()
            FlowRow(
                Modifier.fillMaxWidth().touch(click = settings).heightIn(min = 54.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Glyph(R.drawable.ic_bell, size = 20)
                    Label("Alert strength")
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Label(if (strong) "Strong" else "Gentle", color = p.accent, bold = true)
                    Glyph(R.drawable.ic_chev, p.accent, 16)
                }
            }
            Line()
        }
    }
}

@Composable
private fun Elapsed(session: Session, color: androidx.compose.ui.graphics.Color) {
    val seconds by
        produceState(0L, session) {
            while (true) {
                val elapsed = SystemClock.elapsedRealtime() - session.elapsedStart
                value = elapsed / 1000
                delay(1000 - elapsed % 1000)
            }
        }
    Label(
        String.format(
            Locale.ROOT,
            "%02d:%02d:%02d",
            seconds / 3600,
            seconds / 60 % 60,
            seconds % 60,
        ),
        14,
        color,
        true,
    )
}
