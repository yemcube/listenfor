package com.littyl.listenfor

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

internal val SoundEvent.headline: String
    get() =
        if (headsUp) "Maybe a knock"
        else
            when (name) {
                "Knock" -> "Someone’s knocking"
                "Doorbell" -> "Your doorbell rang"
                else -> name
            }
private val SoundEvent.evidence: String
    get() =
        when (name) {
            "Knock" ->
                when (count) {
                    0 -> "Knock series"
                    1 -> "1 knock"
                    else -> "$count knocks"
                }
            else -> if (count == 1) name else "$name × $count"
        }
/** What "no, that was wrong" is called, here, in History and on the notification. */
internal fun rejectLabel(name: String, headsUp: Boolean) =
    if (headsUp || name == "Knock") "Not a knock" else "False alert"

private val SoundEvent.rejectLabel: String
    get() = rejectLabel(name, headsUp)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Film(
    event: SoundEvent,
    playback: String,
    open: () -> Unit,
    wrong: () -> Unit,
    resume: () -> Unit,
) {
    val card = if (p.dark) hex(0x282A2E) else hex(0xFBFBFD)
    val ink = if (p.dark) hex(0xF5F5F7) else hex(0x191B20)
    Box(Modifier.fillMaxSize()) {
        Image(
            painterResource(R.drawable.film),
            null,
            Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            alignment = BiasAlignment(.06f, 0f),
        )
        Box(
            Modifier.fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = .4f),
                            Color.Transparent,
                            Color.Transparent,
                            Color.Black,
                        )
                    )
                )
        )
        Column(
            Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 16.dp)
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(card)
                    .padding(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        Modifier.size(22.dp).background(p.accent, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Glyph(R.drawable.mark, p.ink, 16)
                    }
                    Label("Listen For · now", 13, ink, true)
                }
                Column(
                    Modifier.fillMaxWidth().touch(click = open).padding(start = 28.dp, top = 8.dp)
                ) {
                    Label(event.headline, 17, ink, true)
                    Label(
                        event.evidence +
                            " · " +
                            when (playback) {
                                "Vibrate only" -> "vibration only"
                                "Lower volume + chime" -> "volume lowered"
                                else -> "movie paused"
                            },
                        14,
                        ink,
                    )
                }
                FlowRow(Modifier.padding(start = 20.dp)) {
                    listOf("Open" to open, event.rejectLabel to wrong, "Resume" to resume)
                        .forEach { (s, click) ->
                            Box(
                                Modifier.touch(
                                        if (s == event.rejectLabel) Touch.Reject else Touch.Tap,
                                        click = click,
                                    )
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Label(s, 14, p.accent, true)
                            }
                        }
                }
            }
        }
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Label(if (playback == "Pause + chime") "Paused" else "Now playing", 14, Color.White)
            Label("Tears of Steel", 25, Color.White, true)
            Box(Modifier.fillMaxWidth().height(3.dp).background(Color.Gray)) {
                Box(Modifier.fillMaxWidth(.2f).fillMaxHeight().background(Color.White))
            }
            Label("02:34   /   12:14", 14, Color.White)
        }
    }
}

@Composable
fun Alert(
    event: SoundEvent,
    strong: Boolean,
    playback: String,
    answer: String,
    feedback: (String) -> Unit,
    resume: () -> Unit,
    playing: Boolean = false,
    interrupted: Boolean = false,
) {
    val pulse = remember(event.id) { Animatable(1f) }
    val reduce = Reduced.current
    LaunchedEffect(event.id, strong, reduce) {
        if (strong && !reduce) {
            pulse.snapTo(0f)
            pulse.animateTo(1f, tween(1250, easing = LinearEasing))
        }
    }
    val paper = p
    val plate = if (strong) p.fg else p.accent
    val ink = if (strong) p.bg else p.ink
    Box(Modifier.fillMaxSize().drawBehindPulse(strong && !reduce, pulse, paper)) {
        Page(
            gap = 16,
            footer = {
                Column(
                    Modifier.fillMaxWidth().background(p.bg),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Action(
                        if (event.name in listOf("Knock", "Doorbell")) "Yes, that’s my door"
                        else "Yes, that’s right",
                        R.drawable.ic_check,
                        kind = Touch.Confirm,
                    ) {
                        feedback("Yes")
                    }
                    Action(
                        event.rejectLabel,
                        R.drawable.ic_no,
                        ButtonKind.Secondary,
                        Touch.Reject,
                    ) {
                        feedback("No")
                    }
                    Action(
                        closeLabel(interrupted),
                        R.drawable.ic_play.takeIf { interrupted },
                        ButtonKind.Link,
                        click = resume,
                    )
                }
            },
        ) {
            Column(Modifier.fillMaxWidth().clip(corner).background(plate)) {
                if (!largeType) {
                    Door(
                        Engraving.Alert,
                        Modifier.fillMaxWidth().height(if (strong) 136.dp else 152.dp),
                    )
                    if (strong) Box(Modifier.fillMaxWidth().height(4.dp).background(p.accent))
                }
                Column(
                    Modifier.padding(
                        horizontal = if (largeType) 16.dp else 24.dp,
                        vertical = 16.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        if (strong)
                            Modifier.border(1.dp, ink, RoundedCornerShape(8.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        else Modifier,
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Glyph(if (strong) R.drawable.ic_vibe else R.drawable.ic_bell, ink, 16)
                        Label(
                            if (event.headsUp) "Heads-up"
                            else if (strong) "Strong alert" else "Gentle alert",
                            14,
                            ink,
                            true,
                        )
                    }
                    Label(
                        if (event.name == "Knock") "Someone’s\nknocking." else event.headline,
                        if (largeType) 36 else 56,
                        ink,
                        serif = true,
                    )
                    if (!largeType) Gap(0)
                }
            }
            Column(Modifier.fillMaxWidth().background(p.bg)) {
                if (largeType)
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Evidence("Heard", event.evidence)
                        Evidence("Just now", eventTime(event.at))
                    }
                else
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Box(Modifier.weight(1f)) { Evidence("Heard", event.evidence) }
                        Box(Modifier.width(1.dp).height(54.dp).background(p.line))
                        Box(Modifier.weight(1f).padding(start = 24.dp)) {
                            Evidence("Just now", eventTime(event.at))
                        }
                    }
                Gap(8)
                Line()
            }
            Row(
                Modifier.fillMaxWidth().background(p.bg).semantics {
                    liveRegion = LiveRegionMode.Polite
                },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(
                    if (answer.isEmpty()) soundIcon(event.name) else R.drawable.ic_check,
                    p.accent,
                    20,
                )
                Label(
                    when (answer) {
                        "Yes" ->
                            if (event.name in listOf("Knock", "Doorbell")) "Marked as your door"
                            else "Marked correct"
                        "No" -> "Marked as a false alert"
                        else ->
                            if (event.stillHearing) "Still hearing it…"
                            else if (event.name == "Knock") "Knocking has stopped"
                            else if (interrupted) "The sound has stopped"
                            else "Heard: ${event.name}"
                    },
                    16,
                    p.accent,
                    true,
                )
            }
            Label(
                if (event.headsUp)
                    if (playing) "Quiet tick · Media keeps playing" else "Quiet tick"
                else if (strong) "Screen pulse · Long vibration"
                else
                    when {
                        playback == "Vibrate only" -> "Vibration only"
                        !interrupted -> "Headphone chime"
                        playback == "Lower volume + chime" -> "Volume lowered · Headphone chime"
                        else -> "Movie paused · Headphone chime"
                    },
                14,
                p.muted,
                mod = Modifier.background(p.bg),
            )
        }
    }
}

private fun Modifier.drawBehindPulse(
    enabled: Boolean,
    anim: Animatable<Float, AnimationVector1D>,
    paper: Paper,
) =
    this.then(
        if (enabled) Modifier.background(paper.bg).then(Modifier.drawPulse(anim)) else Modifier
    )

private fun Modifier.drawPulse(anim: Animatable<Float, AnimationVector1D>) =
    this.drawBehind {
        val t = anim.value
        if (t < 1f)
            drawRect(
                lerp(hex(0x204BEB), Color.White, (t / .52f).coerceAtMost(1f)),
                alpha = if (t <= .52f) .82f else .82f * (1 - t) / .48f,
            )
    }

@Composable
private fun Evidence(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Label(label, 14, p.muted)
        Label(value, 24, bold = true)
    }
}
