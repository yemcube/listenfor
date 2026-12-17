package com.littyl.listenfor

import android.os.SystemClock
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow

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
    issues: List<HealthIssue>,
    events: Flow<SoundEvent>,
    tryIt: () -> Unit = {},
    /** The phone finished the shorter setup and hasn't yet heard a knock in Try it. */
    tryOffered: Boolean = false,
    /** Setup just started listening, so say so for a moment. */
    welcome: Boolean = false,
    welcomed: () -> Unit = {},
) {
    val view = LocalView.current
    var knocks by remember { mutableIntStateOf(0) }
    LaunchedEffect(events) { events.collect { if (!it.update) knocks++ } }
    val urgent = issues.any { it.blocking }
    // Stopped is the one problem with nothing to repair: it only needs starting again.
    val stopped = issues.filter { it.blocking } == listOf(HealthIssue.StoppedBySystem)
    val attention = @Composable { AttentionCard(issues, toggle, teach) }
    val updating by
        androidx.compose.ui.platform.LocalContext.current.engine.doors.progress
            .collectAsStateWithLifecycle()
    val live = session != null
    LaunchedEffect(welcome, live) {
        if (welcome && live) {
            delay(8000)
            welcomed()
        }
    }
    val held by
        androidx.compose.ui.platform.LocalContext.current.engine.reliability.pause
            .collectAsStateWithLifecycle()
    // These two end without the owner doing anything.
    val waiting = live && (held == Pause.Call || held == Pause.MicTaken)
    // Read while measuring, so the plate resizes without recomposing the page each frame.
    val ratio =
        animateFloatAsState(
            // A shorter plate while something blocks listening, so Start stays on screen.
            if (live) 400f / 199f else if (urgent) 2.7f else 1.6f,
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
            when {
                updating.isNotEmpty() -> updating
                live && held == Pause.Reconnecting -> "Reconnecting."
                // Never claim to be ready or listening while something stops it.
                stopped && !live -> "Stopped listening."
                urgent -> if (live) "Can’t hear right now." else "Not ready yet."
                live -> "Listening."
                else -> "Ready to listen."
            },
            when {
                stopped && !live -> "Resume when you’re ready."
                live && held == Pause.Reconnecting -> Pause.Reconnecting.detail
                waiting && issues.count { it.blocking } == 1 -> "It starts again by itself."
                urgent -> "Fix this and you’re set."
                live -> "Your phone is listening for your sounds."
                else -> "Start before your movie or music."
            },
            56,
            under = { ListeningWave(live && !urgent && !waiting, level, knocks) },
        )
        if (urgent) attention()
        if (welcome && live && !urgent) StatusNote(true, "Vinu is listening.")
        val listenButton =
            @Composable {
                Action(
                    if (live) "Stop listening" else "Start listening",
                    if (live) R.drawable.ic_stop else R.drawable.ic_play,
                    kind = if (live) Touch.ListenOff else Touch.ListenOn,
                    click = toggle,
                )
            }
        // On a short screen the button comes before the picture, so it never needs a scroll.
        if (compactHeight) listenButton()
        Column(
            Modifier.entrance()
                .fillMaxWidth()
                .clip(corner)
                .background(if (live) p.accent else p.panel)
        ) {
            Door(
                if (live) Engraving.Live else Engraving.Idle,
                (if (largeType || compactHeight) Modifier.fillMaxWidth().height(96.dp)
                    else Modifier.fillMaxWidth().aspect { ratio.value })
                    // A little delight: tap the door to see and feel a knock.
                    .clickable(
                        interactionSource = null,
                        indication = null,
                        onClickLabel = "Feel the knock alert",
                    ) {
                        knocks++
                        Haptics.play(view, Haptic.Knock)
                    }
                    .semantics { contentDescription = "Your door" },
                knocks,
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
                    Glyph(R.drawable.ic_mic, ink, 20)
                    Label("Phone microphone", 14, ink)
                }
                if (session != null) Elapsed(session, ink) else Label("Off", 14, ink, true)
            }
        }
        if (!compactHeight) listenButton()
        // The card already says why it stopped.
        val said =
            HealthIssue.StoppedBySystem in issues && message.endsWith(STOP_HINT) ||
                // While paused the card or the headline gives the reason in the same words.
                message == held?.detail
        if (message.isNotEmpty() && !said) Label(message, color = p.accent)
        LastHeard()
        if (!urgent) attention()
        if (tryOffered) TileCard("Try it now", R.drawable.ic_knock, tryIt)
        TileCard("Hearing check", R.drawable.ic_ear, hearing)
        TileCard("Train at your seat", R.drawable.ic_mic, room)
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

/** `aspectRatio`, with the ratio read during measurement. */
private fun Modifier.aspect(ratio: () -> Float) = layout { measurable, constraints ->
    val width = constraints.maxWidth
    val height = (width / ratio()).roundToInt().coerceAtMost(constraints.maxHeight)
    val placeable = measurable.measure(Constraints.fixed(width, height))
    layout(width, height) { placeable.place(0, 0) }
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
