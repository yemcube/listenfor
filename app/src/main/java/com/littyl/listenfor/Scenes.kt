package com.littyl.listenfor

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.graphicsLayer
import android.util.Log
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.coroutines.coroutineContext
import kotlin.math.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.job

/*
 * The setup pictures, one per step, all drawn in a 400 × 220 space like the How it works scene.
 * Clocks and levels are read only while drawing, so a moving picture never recomposes its page, and
 * with Remove animations on every one of them is a still drawing of the same thing.
 */

private class Paint(val ink: Color, val accent: Color, val soft: Color, val light: Color)

@Composable
private fun paint(): Paint =
    Paint(
        p.fg,
        p.accent,
        if (p.dark) hex(0x27344E) else hex(0xDDE6F8),
        if (p.dark) hex(0x101A32) else Color.White,
    )

/** The frame every setup picture sits in. */
@Composable
internal fun Hero(description: String, modifier: Modifier = Modifier, draw: DrawScope.() -> Unit) {
    val panel = p.panel
    val size =
        if (largeType || compactHeight) Modifier.height(120.dp) else Modifier.aspectRatio(400f / 220f)
    Canvas(
        modifier
            .sharedHero()
            .fillMaxWidth()
            .then(size)
            .clip(corner)
            .background(panel)
            .semantics { contentDescription = description }
    ) {
        val zoom = min(this.size.width / 400f, this.size.height / 220f)
        withTransform({
            translate((this.size.width - 400 * zoom) / 2, (this.size.height - 220 * zoom) / 2)
            scale(zoom, zoom, Offset.Zero)
        }) {
            draw()
        }
    }
}

/** A repeating 0..1 clock, or the single frame `still` when motion is off. */
@Composable
private fun loop(period: Int, still: Float): State<Float> {
    if (Reduced.current) return remember { mutableFloatStateOf(still) }
    return rememberInfiniteTransition(label = "scene")
        .animateFloat(
            0f,
            1f,
            infiniteRepeatable(tween(period, easing = LinearEasing)),
            label = "scene clock",
        )
}

private fun span(t: Float, start: Float, end: Float) = ((t - start) / (end - start)).coerceIn(0f, 1f)

private fun DrawScope.arc(
    color: Color,
    at: Offset,
    radius: Float,
    from: Float,
    sweep: Float,
    alpha: Float,
    width: Float = 3f,
) {
    if (alpha <= 0f) return
    drawArc(
        color,
        from,
        sweep,
        false,
        Offset(at.x - radius, at.y - radius),
        Size(radius * 2, radius * 2),
        alpha.coerceAtMost(1f),
        Stroke(width, cap = StrokeCap.Round),
    )
}

/** Sound leaving `at` to both sides. */
private fun DrawScope.sides(color: Color, at: Offset, radius: Float, alpha: Float) {
    arc(color, at, radius, 150f, 60f, alpha)
    arc(color, at, radius, -30f, 60f, alpha)
}

private fun DrawScope.badge(paint: Paint, at: Offset, grow: Float) {
    if (grow <= 0f) return
    drawCircle(paint.accent, 18f * grow, at)
    val tick =
        Path().apply {
            moveTo(at.x - 8f * grow, at.y)
            lineTo(at.x - 2f * grow, at.y + 6f * grow)
            lineTo(at.x + 9f * grow, at.y - 6f * grow)
        }
    drawPath(tick, paint.light, style = Stroke(3.5f * grow, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

@Composable
private fun appear(on: Boolean): State<Float> =
    animateFloatAsState(
        if (on) 1f else 0f,
        if (Reduced.current) snap() else Motion.lively(),
        label = "badge",
    )

private fun DrawScope.phone(paint: Paint, left: Float, top: Float, width: Float, height: Float, screen: Color) {
    val corner = CornerRadius(width * .18f)
    drawRoundRect(paint.light, Offset(left, top), Size(width, height), corner)
    drawRoundRect(
        screen,
        Offset(left + 5f, top + 5f),
        Size(width - 10f, height - 10f),
        CornerRadius(width * .13f),
    )
    drawRoundRect(paint.ink, Offset(left, top), Size(width, height), corner, style = Stroke(3.5f))
    drawLine(
        paint.ink,
        Offset(left + width * .4f, top + 11f),
        Offset(left + width * .6f, top + 11f),
        3f,
        StrokeCap.Round,
    )
}

private fun DrawScope.microphone(color: Color, at: Offset, size: Float) {
    val line = Stroke(size * .11f, cap = StrokeCap.Round)
    drawRoundRect(
        color,
        Offset(at.x - size * .18f, at.y - size * .5f),
        Size(size * .36f, size * .62f),
        CornerRadius(size * .18f),
    )
    drawArc(
        color,
        0f,
        180f,
        false,
        Offset(at.x - size * .33f, at.y - size * .3f),
        Size(size * .66f, size * .58f),
        style = line,
    )
    drawLine(color, Offset(at.x, at.y + size * .28f), Offset(at.x, at.y + size * .5f), line.width, StrokeCap.Round)
}

/** The phone listening. Once the mic is allowed, the rings move with what it actually hears. */
@Composable
internal fun MicScene(allowed: Boolean, level: () -> Float, modifier: Modifier = Modifier) {
    val paint = paint()
    val clock = loop(3600, .25f)
    val check = appear(allowed)
    Hero(
        if (allowed) "The phone microphone, allowed and hearing the room."
        else "The phone microphone, waiting to be allowed.",
        modifier,
    ) {
        val heard = if (allowed) level().coerceIn(0f, 1f) else 0f
        val middle = Offset(200f, 110f)
        repeat(3) { i ->
            val breath = .5f - .5f * cos(2 * PI.toFloat() * (clock.value - i * .16f))
            sides(
                paint.accent,
                middle,
                62f + i * 28f + breath * 4f + heard * (i + 1) * 14f,
                if (allowed) .22f + heard * 1.1f - i * .05f else .28f - i * .07f,
            )
        }
        phone(paint, 166f, 42f, 68f, 136f, paint.soft)
        drawCircle(paint.accent, 22f + heard * 7f, middle, alpha = .16f + heard * .2f)
        microphone(paint.accent, middle, 40f)
        badge(paint, Offset(238f, 48f), check.value)
    }
}

/** A bell that gives a little ring now and then. */
@Composable
internal fun BellScene(allowed: Boolean, modifier: Modifier = Modifier) {
    val paint = paint()
    val clock = loop(3200, .9f)
    val check = appear(allowed)
    val bell = remember {
        Path().apply {
            moveTo(142f, 158f)
            cubicTo(164f, 144f, 160f, 118f, 162f, 100f)
            cubicTo(164f, 70f, 180f, 56f, 200f, 56f)
            cubicTo(220f, 56f, 236f, 70f, 238f, 100f)
            cubicTo(240f, 118f, 236f, 144f, 258f, 158f)
            close()
        }
    }
    Hero(if (allowed) "A notification bell, allowed." else "A notification bell.", modifier) {
        val ringing = span(clock.value, 0f, .42f)
        val swing = if (ringing < 1f) sin(ringing * PI.toFloat() * 6f) * (1f - ringing) else 0f
        rotate(swing * 14f, Offset(200f, 50f)) {
            drawCircle(paint.ink, 7f, Offset(200f, 51f))
            drawCircle(paint.accent, 12f, Offset(200f - swing * 14f, 166f))
            drawPath(bell, paint.accent)
            drawPath(bell, paint.ink, style = Stroke(3.5f, join = StrokeJoin.Round))
            arc(paint.light, Offset(200f, 100f), 24f, 190f, 60f, .85f, 5f)
        }
        val ripple = span(clock.value, .02f, .5f)
        if (ripple > 0f && ripple < 1f) {
            sides(paint.accent, Offset(200f, 106f), 66f + ripple * 46f, 1f - ripple)
            sides(paint.accent, Offset(200f, 106f), 50f + ripple * 46f, (1f - ripple) * .6f)
        }
        badge(paint, Offset(250f, 60f), check.value)
    }
}

/** Headphones that show the test tick arriving: two pulses, in step with the two haptic beats. */
@Composable
internal fun HeadphoneScene(connected: Boolean, ticks: Int, modifier: Modifier = Modifier) {
    val paint = paint()
    val reduced = Reduced.current
    val time = remember { Animatable(WAVE_MS) }
    LaunchedEffect(ticks) {
        if (ticks == 0) return@LaunchedEffect
        if (reduced) {
            time.snapTo(200f)
            kotlinx.coroutines.delay(700)
            time.snapTo(WAVE_MS)
        } else {
            time.snapTo(0f)
            time.animateTo(WAVE_MS, tween(WAVE_MS.toInt(), easing = LinearEasing))
        }
    }
    val fill by
        animateColorAsStateCompat(if (connected) paint.accent else paint.soft, reduced)
    Hero(if (connected) "Headphones, connected." else "Headphones, not connected yet.", modifier) {
        drawArc(
            paint.ink,
            180f,
            180f,
            false,
            Offset(130f, 42f),
            Size(140f, 150f),
            style = Stroke(9f, cap = StrokeCap.Round),
        )
        for (left in listOf(114f, 252f)) {
            drawRoundRect(fill, Offset(left, 104f), Size(34f, 68f), CornerRadius(16f))
            drawRoundRect(paint.ink, Offset(left, 104f), Size(34f, 68f), CornerRadius(16f), style = Stroke(3.5f))
        }
        // The same gap as the haptic: the second beat lands 120 ms after the first.
        for (delayed in listOf(0f, 120f)) {
            val t = span(time.value - delayed, 0f, 620f)
            if (t > 0f && t < 1f) {
                arc(paint.accent, Offset(131f, 138f), 26f + t * 70f, 145f, 70f, 1f - t, 4f)
                arc(paint.accent, Offset(269f, 138f), 26f + t * 70f, -35f, 70f, 1f - t, 4f)
            }
        }
    }
}

private const val WAVE_MS = 800f

@Composable
private fun animateColorAsStateCompat(color: Color, reduced: Boolean): State<Color> =
    androidx.compose.animation.animateColorAsState(
        color,
        if (reduced) snap() else tween(280),
        label = "cups",
    )

/** Where the phone sits in the little room for each choice in [spots]. */
private val places =
    mapOf(
        "Sofa" to Offset(80f, 148f),
        "Bed" to Offset(206f, 146f),
        "Desk" to Offset(312f, 112f),
        "Other" to Offset(368f, 176f),
    )

/** A tiny room. The phone hops to the place that was picked. */
@Composable
internal fun RoomScene(spot: String, modifier: Modifier = Modifier) {
    val paint = paint()
    val reduced = Reduced.current
    val target = places[spot] ?: places.getValue("Sofa")
    var from by remember { mutableStateOf(target) }
    var to by remember { mutableStateOf(target) }
    val hop = remember { Animatable(1f) }
    LaunchedEffect(target) {
        if (target == to) return@LaunchedEffect
        from = to
        to = target
        if (reduced) hop.snapTo(1f)
        else {
            hop.snapTo(0f)
            hop.animateTo(1f, Motion.smooth())
        }
    }
    val clock = loop(2800, .3f)
    val where = if (spot == "Other") "somewhere else" else "on the ${spot.lowercase()}"
    Hero("A room, with the phone $where.", modifier) {
        fun tint(name: String) = paint.accent.copy(alpha = if (spot == name) .55f else .22f)
        val line = Stroke(3f, join = StrokeJoin.Round, cap = StrokeCap.Round)
        fun block(color: Color, x: Float, y: Float, w: Float, h: Float, r: Float = 8f) {
            drawRoundRect(color, Offset(x, y), Size(w, h), CornerRadius(r))
        }
        drawLine(paint.ink, Offset(10f, 192f), Offset(390f, 192f), 2f, StrokeCap.Round, alpha = .35f)
        // Window
        drawRoundRect(paint.ink, Offset(150f, 30f), Size(70f, 54f), CornerRadius(8f), alpha = .25f, style = line)
        drawLine(paint.ink, Offset(185f, 30f), Offset(185f, 84f), 2f, alpha = .25f)
        // Sofa
        block(tint("Sofa"), 30f, 126f, 100f, 46f, 14f)
        block(tint("Sofa"), 18f, 146f, 24f, 42f, 10f)
        block(tint("Sofa"), 118f, 146f, 24f, 42f, 10f)
        block(tint("Sofa"), 40f, 160f, 80f, 22f)
        // Bed
        block(tint("Bed"), 158f, 108f, 14f, 84f, 6f)
        block(tint("Bed"), 170f, 154f, 82f, 24f)
        drawRoundRect(paint.ink, Offset(174f, 144f), Size(24f, 12f), CornerRadius(6f), alpha = .3f)
        drawLine(paint.ink, Offset(250f, 160f), Offset(250f, 190f), 3f, StrokeCap.Round, alpha = .5f)
        // Desk and lamp
        block(tint("Desk"), 274f, 128f, 74f, 9f, 4f)
        drawLine(paint.ink, Offset(280f, 137f), Offset(280f, 190f), 3f, StrokeCap.Round)
        drawLine(paint.ink, Offset(342f, 137f), Offset(342f, 190f), 3f, StrokeCap.Round)
        drawLine(paint.ink, Offset(338f, 128f), Offset(338f, 94f), 3f, StrokeCap.Round)
        drawArc(paint.ink, 180f, 180f, true, Offset(322f, 82f), Size(32f, 26f))
        // Anywhere else
        drawOval(
            if (spot == "Other") paint.accent else paint.ink,
            Offset(348f, 182f),
            Size(40f, 14f),
            alpha = if (spot == "Other") .6f else .2f,
        )
        val t = hop.value
        val at =
            Offset(
                from.x + (to.x - from.x) * t,
                from.y + (to.y - from.y) * t - 44f * sin(PI.toFloat() * t.coerceIn(0f, 1f)),
            )
        repeat(2) { i ->
            val r = (clock.value + i * .5f) % 1f
            arc(paint.accent, at, 16f + r * 30f, 200f, 140f, (1f - r) * .8f)
        }
        phone(paint, at.x - 11f, at.y - 18f, 22f, 36f, paint.accent)
    }
}

/** Two knocks on a door, over and over; a tick lands once the app knows this door. */
@Composable
internal fun DoorScene(taught: Boolean, modifier: Modifier = Modifier) {
    val paint = paint()
    val clock = loop(2600, .3f)
    val check = appear(taught)
    val door = remember {
        Path().apply {
            moveTo(158f, 196f)
            lineTo(158f, 80f)
            arcTo(androidx.compose.ui.geometry.Rect(158f, 38f, 242f, 122f), 180f, 180f, false)
            lineTo(242f, 196f)
            close()
        }
    }
    Hero(if (taught) "Your door, learned." else "Two knocks on a door.", modifier) {
        val t = clock.value
        val knock = max(1f - abs(t - .08f) / .05f, 1f - abs(t - .24f) / .05f).coerceAtLeast(0f)
        drawLine(paint.ink, Offset(60f, 197f), Offset(340f, 197f), 2f, StrokeCap.Round, alpha = .35f)
        for (start in listOf(.08f, .24f)) {
            val r = span(t, start, start + .46f)
            if (r > 0f && r < 1f) sides(paint.accent, Offset(200f, 118f), 52f + r * 96f, 1f - r)
        }
        scale(1f + knock * .025f, 1f + knock * .01f, Offset(200f, 196f)) {
            drawPath(door, paint.soft)
            drawPath(door, paint.ink, style = Stroke(3.5f, join = StrokeJoin.Round))
            drawRoundRect(paint.accent, Offset(172f, 76f), Size(56f, 44f), CornerRadius(9f), alpha = .3f)
            drawRoundRect(paint.accent, Offset(172f, 130f), Size(56f, 50f), CornerRadius(9f), alpha = .3f)
            drawCircle(paint.ink, 4.5f, Offset(172f, 126f))
        }
        badge(paint, Offset(242f, 52f), check.value)
    }
}

/** The screen goes dark and the listening carries on. */
@Composable
internal fun ScreenOffScene(ready: Boolean, modifier: Modifier = Modifier) {
    val paint = paint()
    val clock = loop(5200, .7f)
    val check = appear(ready)
    val night = if (p.dark) hex(0x070B16) else hex(0x101F50)
    Hero("A phone with its screen off, still listening.", modifier) {
        val t = clock.value
        val off = span(t, .24f, .4f) * (1f - span(t, .9f, 1f))
        val middle = Offset(200f, 110f)
        repeat(3) { i ->
            val r = (t * 3f + i / 3f) % 1f
            sides(paint.accent, middle, 52f + r * 100f, (1f - r) * .85f)
        }
        phone(paint, 166f, 42f, 68f, 136f, lerp(paint.soft, night, off))
        // What the lit screen shows, then a moon once it's off.
        repeat(3) { i ->
            drawRoundRect(
                paint.accent,
                Offset(180f, 74f + i * 16f),
                Size(if (i == 2) 24f else 40f, 8f),
                CornerRadius(4f),
                alpha = (1f - off) * .8f,
            )
        }
        drawCircle(Color.White, 15f, middle, alpha = off * .85f)
        drawCircle(night, 14f, middle + Offset(8f, -5f), alpha = off)
        drawCircle(paint.accent, 5f, Offset(200f, 160f), alpha = .5f + .5f * sin(t * 40f).absoluteValue)
        badge(paint, Offset(238f, 48f), check.value)
    }
}

/** A knock alert taking over the lock screen. */
@Composable
internal fun LockScreenScene(allowed: Boolean, modifier: Modifier = Modifier) {
    val paint = paint()
    val clock = loop(2400, .5f)
    val check = appear(allowed)
    Hero("A door alert filling the lock screen.", modifier) {
        val t = clock.value
        val rise = FastOutSlowInEasing.transform(span(t, .1f, .35f)) * (1f - span(t, .88f, 1f))
        phone(paint, 162f, 30f, 76f, 160f, paint.soft)
        if (rise > 0f) {
            val top = 40f + (1f - rise) * 60f
            drawRoundRect(paint.accent, Offset(169f, top), Size(62f, 140f - (top - 40f)), CornerRadius(8f), alpha = rise)
            val door =
                Path().apply {
                    moveTo(186f, top + 62f)
                    lineTo(186f, top + 36f)
                    arcTo(androidx.compose.ui.geometry.Rect(186f, top + 22f, 214f, top + 50f), 180f, 180f, false)
                    lineTo(214f, top + 62f)
                    close()
                }
            drawPath(door, paint.light, alpha = rise)
            drawCircle(paint.accent, 2.5f, Offset(192f, top + 46f), alpha = rise)
            drawRoundRect(paint.light, Offset(180f, top + 76f), Size(40f, 7f), CornerRadius(3.5f), alpha = rise)
            sides(paint.accent, Offset(200f, 110f), 54f + t * 40f, rise * (1f - t))
        }
        badge(paint, Offset(240f, 40f), check.value)
    }
}

/**
 * Try it's centrepiece: rings that move with the room, and a dot for each of the two knocks as it
 * is heard.
 */
@Composable
internal fun LiveRings(
    live: Boolean,
    done: Boolean,
    level: () -> Float,
    knocks: Int,
    burst: Int,
    modifier: Modifier = Modifier,
) {
    val reduced = Reduced.current
    val accent = p.accent
    val clock = loop(4800, .25f)
    val small = largeType || compactHeight
    Column(
        modifier.sharedHero().fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().height(if (small) 140.dp else 256.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val base = size.height / 2
                val heard = if (reduced) 0f else level().coerceIn(0f, 1f)
                repeat(4) { i ->
                    val breath =
                        if (live) .5f - .5f * cos(2 * PI.toFloat() * (clock.value - i * .12f)) else 0f
                    drawCircle(
                        accent,
                        base * (.46f + i * .15f) + breath * 5.dp.toPx() + heard * (i + 1) * 12.dp.toPx(),
                        alpha = (.38f - i * .08f + heard * .4f).coerceIn(0f, 1f),
                        style = Stroke(1.5.dp.toPx() + heard * 2.dp.toPx()),
                    )
                }
            }
            Box(
                Modifier.size(if (small) 72.dp else 104.dp).background(accent, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Glyph(
                    when {
                        done -> R.drawable.ic_check
                        live -> R.drawable.ic_ear
                        else -> R.drawable.ic_mic
                    },
                    p.ink,
                    if (small) 32 else 46,
                )
            }
            Burst(burst, Modifier.matchParentSize())
        }
        Row(
            Modifier.semantics(mergeDescendants = true) {
                contentDescription = "$knocks of 2 knocks heard"
            },
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            repeat(2) { KnockDot(it + 1, it < knocks) }
        }
    }
}

@Composable
private fun KnockDot(number: Int, on: Boolean) {
    val reduced = Reduced.current
    val pop = remember { Animatable(1f) }
    LaunchedEffect(on) {
        if (on && !reduced) {
            pop.snapTo(.6f)
            pop.animateTo(1f, Motion.lively())
        }
    }
    Box(
        Modifier.size(40.dp)
            .graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
            }
            .background(if (on) p.accent else p.panel, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Label("$number", 16, if (on) p.ink else p.muted, true, Modifier.clearAndSetSemantics {})
    }
}

/**
 * How loud the room is, 0..1 above its own floor, while the microphone step is on screen. Uses the
 * running session if there is one, otherwise opens the phone's mic just for the picture. Nothing is
 * kept.
 */
@Composable
internal fun rememberMicLevel(app: ListenFor, allowed: Boolean): () -> Float {
    val level = remember { mutableFloatStateOf(0f) }
    val owner = LocalLifecycleOwner.current
    val reduced = Reduced.current
    if (allowed && !reduced)
        LaunchedEffect(owner) {
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                var floor = -1f
                fun show(now: Float) {
                    floor = if (floor < 0f) now else floor + (now - floor) * (if (now < floor) .15f else .003f)
                    level.floatValue = ((now - floor) * 3f).coerceIn(0f, 1f)
                }
                if (app.listening.session.value != null) app.listening.roomLevel.collect(::show)
                else
                    try {
                        val job = coroutineContext.job
                        app.microphone.read(ready = {}) {
                            show(meterLevel(it))
                            job.isActive
                        }
                    } catch (stopped: CancellationException) {
                        throw stopped
                    } catch (e: Exception) {
                        // Another app has the mic. The picture just stays still.
                        Log.w("ListenForSetup", "Mic check unavailable: ${e.message}")
                    } finally {
                        level.floatValue = 0f
                    }
            }
        }
    return remember { { level.floatValue } }
}
