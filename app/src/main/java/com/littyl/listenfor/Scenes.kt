package com.littyl.listenfor

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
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
 * One system: a cobalt field lit from the top left, white doorlight line-art in a single stroke
 * weight and corner radius, and the overlay's soft living light. Brushes are made once. Clocks and
 * levels are read only while drawing, so a moving picture never recomposes its page, and with Remove
 * animations on every one of them is a still drawing of the same thing.
 */

internal object Art {
    val white = Color.White
    val soft = hex(0xD1DBFF)
    val light = hex(0x9DB8FF)
    val deep = hex(0x101F50)
    val night = hex(0x081232)
    const val LINE = 3f
    const val CORNER = 12f
    val round = CornerRadius(CORNER)
    val stroke = Stroke(LINE, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val field =
        Brush.linearGradient(
            0f to hex(0x2E5BF0),
            .45f to hex(0x234BE0),
            1f to hex(0x122A86),
        )
    /** Everything solid is lit from the same corner. */
    val glass =
        Brush.linearGradient(
            listOf(Color.White.copy(alpha = .3f), Color.White.copy(alpha = .05f)),
            start = Offset.Zero,
            end = Offset(400f, 220f),
        )
    val halo =
        Brush.radialGradient(
            0f to hex(0xC4D4FF).copy(alpha = .85f),
            .4f to hex(0x8FADFF).copy(alpha = .35f),
            1f to Color.Transparent,
            center = Offset.Zero,
            radius = 100f,
        )
}

/** The living light: one soft radial brush, placed and sized by the layer transform. */
internal fun DrawScope.glow(at: Offset, radius: Float, alpha: Float = 1f) {
    if (alpha <= 0f || radius <= 0f) return
    withTransform({
        translate(at.x, at.y)
        scale(radius / 100f, radius / 100f, Offset.Zero)
    }) {
        drawCircle(Art.halo, 100f, Offset.Zero, alpha = alpha.coerceAtMost(1f))
    }
}

/** A solid object: glass fill and the one outline. */
internal fun DrawScope.slab(
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    corner: CornerRadius = Art.round,
    alpha: Float = 1f,
) {
    drawRoundRect(Art.glass, Offset(left, top), Size(width, height), corner, alpha = alpha)
    drawRoundRect(Art.white, Offset(left, top), Size(width, height), corner, alpha = alpha, style = Art.stroke)
}

internal fun DrawScope.floor(y: Float, from: Float = 24f, to: Float = 376f) =
    drawLine(Art.soft, Offset(from, y), Offset(to, y), Art.LINE, StrokeCap.Round, alpha = .4f)

/** A thin line of light that tapers to nothing at both ends. `path` is reused between frames. */
internal fun DrawScope.wave(
    path: Path,
    from: Float,
    to: Float,
    y: Float,
    height: Float,
    phase: Float,
    alpha: Float,
    color: Color = Art.light,
) {
    path.rewind()
    for (i in 0..64) {
        val u = i / 64f
        val dy = height * sin(PI.toFloat() * u) * sin(2 * PI.toFloat() * (u * 3f - phase))
        if (i == 0) path.moveTo(from, y + dy) else path.lineTo(from + (to - from) * u, y + dy)
    }
    drawPath(path, color, alpha.coerceIn(0f, 1f), Art.stroke)
}

/** An arched doorway, the shape of the Welcome picture's door. */
internal fun archway(left: Float, top: Float, width: Float, bottom: Float): Path =
    Path().apply {
        moveTo(left, bottom)
        lineTo(left, top + width / 2)
        arcTo(Rect(left, top, left + width, top + width), 180f, 180f, false)
        lineTo(left + width, bottom)
        close()
    }

/** The frame every setup picture sits in. `tall` is the height of its 400-wide drawing space. */
@Composable
internal fun Hero(
    description: String,
    modifier: Modifier = Modifier,
    tall: Float = 220f,
    draw: DrawScope.() -> Unit,
) {
    val size =
        if (largeType || compactHeight) Modifier.height(120.dp) else Modifier.aspectRatio(400f / tall)
    Canvas(
        modifier
            .sharedHero()
            .fillMaxWidth()
            .then(size)
            .clip(corner)
            .semantics { contentDescription = description }
    ) {
        drawRect(Art.field)
        val zoom = min(this.size.width / 400f, this.size.height / tall)
        withTransform({
            translate((this.size.width - 400 * zoom) / 2, (this.size.height - tall * zoom) / 2)
            scale(zoom, zoom, Offset.Zero)
        }) {
            glow(Offset(40f, -10f), 220f, .38f)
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
        Art.stroke,
    )
}

/** Sound leaving `at` to both sides. */
private fun DrawScope.sides(color: Color, at: Offset, radius: Float, alpha: Float) {
    arc(color, at, radius, 150f, 60f, alpha)
    arc(color, at, radius, -30f, 60f, alpha)
}

/** Done: a white disc, then the tick is drawn into it. */
private fun DrawScope.badge(at: Offset, grow: Float) {
    if (grow <= 0f) return
    drawCircle(Art.white, 17f * grow.coerceAtMost(1.15f), at)
    val first = span(grow, .35f, .65f)
    val second = span(grow, .65f, 1f)
    val start = at + Offset(-7f, 0f)
    val elbow = at + Offset(-2f, 5f)
    val end = at + Offset(8f, -5f)
    val ink = hex(0x234BE0)
    if (first > 0f)
        drawLine(ink, start, start + (elbow - start) * first, Art.LINE + 1f, StrokeCap.Round)
    if (second > 0f)
        drawLine(ink, elbow, elbow + (end - elbow) * second, Art.LINE + 1f, StrokeCap.Round)
}

@Composable
private fun appear(on: Boolean): State<Float> =
    animateFloatAsState(
        if (on) 1f else 0f,
        if (Reduced.current) snap() else Motion.lively(),
        label = "badge",
    )

private fun DrawScope.phone(left: Float, top: Float, width: Float, height: Float, screen: Color = Art.deep) {
    val corner = CornerRadius(width * .2f)
    drawRoundRect(screen, Offset(left, top), Size(width, height), corner)
    drawRoundRect(Art.glass, Offset(left, top), Size(width, height), corner, alpha = .6f)
    drawRoundRect(Art.white, Offset(left, top), Size(width, height), corner, style = Art.stroke)
    drawLine(
        Art.white,
        Offset(left + width * .4f, top + 9f),
        Offset(left + width * .6f, top + 9f),
        Art.LINE,
        StrokeCap.Round,
    )
}

private fun bellShape() =
    Path().apply {
        moveTo(-8f, 4f)
        cubicTo(-5f, 2f, -6f, -2f, -6f, -4f)
        cubicTo(-5f, -11f, 5f, -11f, 6f, -4f)
        cubicTo(6f, -2f, 5f, 2f, 8f, 4f)
        close()
    }

private fun DrawScope.microphone(color: Color, at: Offset, size: Float) {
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
        style = Art.stroke,
    )
    drawLine(color, Offset(at.x, at.y + size * .28f), Offset(at.x, at.y + size * .5f), Art.LINE, StrokeCap.Round)
}

/** The phone by the sofa, listening. Once the mic is allowed, its light moves with the room. */
@Composable
internal fun MicScene(allowed: Boolean, level: () -> Float, modifier: Modifier = Modifier) {
    val clock = loop(3600, .25f)
    val check = appear(allowed)
    Hero(
        if (allowed) "The phone microphone, allowed and hearing the room."
        else "The phone microphone, waiting to be allowed.",
        modifier,
    ) {
        val heard = if (allowed) level().coerceIn(0f, 1f) else 0f
        val middle = Offset(278f, 112f)
        glow(middle, 104f + heard * 60f, .7f + heard * .3f)
        floor(190f)
        // Sofa
        slab(44f, 104f, 128f, 62f)
        slab(44f, 146f, 128f, 32f)
        slab(30f, 128f, 24f, 52f)
        slab(162f, 128f, 24f, 52f)
        drawLine(Art.white, Offset(108f, 110f), Offset(108f, 140f), Art.LINE, StrokeCap.Round, alpha = .4f)
        for (x in listOf(48f, 168f))
            drawLine(Art.white, Offset(x, 180f), Offset(x, 190f), Art.LINE, StrokeCap.Round)
        // Side table
        drawLine(Art.white, Offset(236f, 162f), Offset(320f, 162f), Art.LINE, StrokeCap.Round)
        for (x in listOf(248f, 308f))
            drawLine(Art.white, Offset(x, 162f), Offset(x, 190f), Art.LINE, StrokeCap.Round)
        repeat(3) { i ->
            val breath = .5f - .5f * cos(2 * PI.toFloat() * (clock.value - i * .16f))
            sides(
                Art.soft,
                middle,
                46f + i * 22f + breath * 4f + heard * (i + 1) * 10f,
                (if (allowed) .8f else .45f) - i * .2f + heard * .3f,
            )
        }
        phone(254f, 70f, 48f, 88f)
        microphone(Art.white, middle, 32f)
        badge(Offset(306f, 66f), check.value)
    }
}

/** A notification pill forming out of the light, as the overlay does. */
@Composable
internal fun BellScene(allowed: Boolean, modifier: Modifier = Modifier) {
    val clock = loop(4200, .6f)
    val check = appear(allowed)
    val bell = remember { bellShape() }
    Hero(if (allowed) "A door notification, allowed." else "A door notification.", modifier) {
        val t = clock.value
        val bloom = FastOutSlowInEasing.transform(span(t, 0f, .3f))
        val form = FastOutSlowInEasing.transform(span(t, .18f, .44f))
        val fade = 1f - span(t, .9f, 1f)
        val middle = Offset(200f, 110f)
        // The light falls back with the pill, so the loop restarts without a jump.
        glow(middle, 70f + bloom * fade * 120f, .45f + bloom * fade * .55f)
        val ripple = span(t, .3f, .75f)
        if (ripple > 0f && ripple < 1f) sides(Art.soft, middle, 130f + ripple * 46f, 1f - ripple)
        val shown = form * fade
        val width = 56f + form * 184f
        val top = 82f + (1f - form) * 14f
        val left = 200f - width / 2
        // A soft shadow below, away from the light.
        drawRoundRect(Art.night, Offset(left + 4f, top + 8f), Size(width, 56f), CornerRadius(28f), alpha = .28f * shown)
        drawRoundRect(Art.white, Offset(left, top), Size(width, 56f), CornerRadius(28f), alpha = shown)
        val dot = Offset(left + 28f, top + 28f)
        drawCircle(hex(0x234BE0), 18f, dot, alpha = shown)
        translate(dot.x, dot.y + 1f) {
            drawPath(bell, Art.white, alpha = shown)
            drawCircle(Art.white, 2.4f, Offset(0f, 8f), alpha = shown)
        }
        val words = span(form, .6f, 1f) * fade
        drawRoundRect(Art.deep, Offset(left + 58f, top + 17f), Size(112f, 8f), CornerRadius(4f), alpha = words)
        drawRoundRect(Art.deep, Offset(left + 58f, top + 33f), Size(150f, 7f), CornerRadius(3.5f), alpha = words * .4f)
        badge(Offset(312f, 62f), check.value)
    }
}

/** Headphones that show the test tick arriving: two pulses, in step with the two haptic beats. */
@Composable
internal fun HeadphoneScene(connected: Boolean, ticks: Int, modifier: Modifier = Modifier) {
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
    val clock = loop(4000, .2f)
    val on =
        animateFloatAsState(if (connected) 1f else 0f, if (reduced) snap() else tween(280), label = "cups")
    val line = remember { Path() }
    Hero(if (connected) "Headphones, connected." else "Headphones, not connected yet.", modifier) {
        val beat = if (time.value < WAVE_MS) 1f - time.value / WAVE_MS else 0f
        glow(Offset(200f, 118f), 130f, .45f + on.value * .35f + beat * .2f)
        wave(line, 12f, 388f, 138f, 9f + beat * 18f, clock.value, .35f + on.value * .5f)
        for (radius in listOf(78f, 68f))
            arc(Art.white, Offset(200f, 118f), radius, 180f, 180f, 1f)
        for (left in listOf(114f, 252f)) {
            slab(left, 104f, 34f, 68f)
            drawRoundRect(Art.white, Offset(left, 104f), Size(34f, 68f), Art.round, alpha = on.value * .92f)
        }
        // The same gap as the haptic: the second beat lands 120 ms after the first.
        for (delayed in listOf(0f, 120f)) {
            val t = span(time.value - delayed, 0f, 620f)
            if (t > 0f && t < 1f) {
                arc(Art.white, Offset(131f, 138f), 26f + t * 70f, 145f, 70f, 1f - t)
                arc(Art.white, Offset(269f, 138f), 26f + t * 70f, -35f, 70f, 1f - t)
            }
        }
        badge(Offset(286f, 58f), on.value)
    }
}

private const val WAVE_MS = 800f

/** Where the phone sits on the room plan for each choice in [spots]. */
private val places =
    mapOf(
        "Sofa" to Offset(200f, 144f),
        "Bed" to Offset(86f, 114f),
        "Desk" to Offset(322f, 56f),
        "Other" to Offset(98f, 178f),
    )

/** The room from above. The phone's light travels to the place that was picked. */
@Composable
internal fun RoomScene(spot: String, modifier: Modifier = Modifier) {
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
    Hero("A room plan, with the phone $where.", modifier) {
        val t = hop.value
        val at = Offset(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t)
        // Walls and the doorway
        slab(28f, 18f, 344f, 184f, alpha = .8f)
        drawLine(Art.white, Offset(318f, 202f), Offset(318f, 166f), Art.LINE, StrokeCap.Round)
        arc(Art.soft, Offset(318f, 202f), 36f, 270f, 90f, .6f)
        // The screen being watched
        drawRoundRect(Art.white, Offset(152f, 30f), Size(96f, 8f), CornerRadius(4f))
        fun furniture(name: String, left: Float, top: Float, width: Float, height: Float) {
            if (spot == name)
                drawRoundRect(Art.white, Offset(left, top), Size(width, height), Art.round, alpha = .2f)
            slab(left, top, width, height, alpha = if (spot == name) 1f else .6f)
        }
        furniture("Sofa", 146f, 122f, 108f, 46f)
        drawLine(Art.white, Offset(158f, 156f), Offset(242f, 156f), Art.LINE, StrokeCap.Round, alpha = .6f)
        furniture("Bed", 48f, 52f, 76f, 100f)
        slab(60f, 62f, 52f, 20f, CornerRadius(8f), alpha = .7f)
        furniture("Desk", 288f, 38f, 68f, 36f)
        drawCircle(Art.white, 12f, Offset(322f, 94f), alpha = .6f, style = Art.stroke)
        furniture("Other", 70f, 166f, 56f, 24f)
        glow(at, 62f + 10f * sin(PI.toFloat() * t.coerceIn(0f, 1f)))
        repeat(2) { i ->
            val r = (clock.value + i * .5f) % 1f
            drawCircle(Art.white, 10f + r * 28f, at, alpha = (1f - r) * .65f, style = Art.stroke)
        }
        drawCircle(Art.white, 9f, at)
    }
}

/** Two knocks on a door, over and over; a tick lands once the app knows this door. */
@Composable
internal fun DoorScene(taught: Boolean, modifier: Modifier = Modifier) {
    val clock = loop(2600, .3f)
    val check = appear(taught)
    val door = remember { archway(156f, 36f, 88f, 196f) }
    val frame = remember { archway(146f, 26f, 108f, 196f) }
    Hero(if (taught) "Your door, learned." else "Two knocks on a door.", modifier) {
        val t = clock.value
        val knock = max(1f - abs(t - .08f) / .05f, 1f - abs(t - .24f) / .05f).coerceAtLeast(0f)
        val heart = Offset(200f, 118f)
        glow(heart, 120f + knock * 40f, .7f + knock * .3f)
        floor(196f, 48f, 352f)
        for (start in listOf(.08f, .24f)) {
            val r = span(t, start, start + .5f)
            if (r > 0f && r < 1f) {
                sides(Art.soft, heart, 66f + r * 100f, 1f - r)
                sides(Art.soft, heart, 66f + r * 70f, (1f - r) * .5f)
            }
        }
        drawPath(frame, Art.soft, alpha = .35f, style = Art.stroke)
        scale(1f + knock * .02f, 1f + knock * .008f, Offset(200f, 196f)) {
            drawPath(door, hex(0x1B38B0))
            drawPath(door, Art.glass)
            drawPath(door, Art.white, style = Art.stroke)
            slab(171f, 76f, 58f, 42f)
            slab(171f, 132f, 58f, 48f)
            drawCircle(Art.white, 4.5f, Offset(171f, 125f))
        }
        badge(Offset(252f, 48f), check.value)
    }
}

/** The centre light over a film frame: it blooms, then gathers into the pill. */
@Composable
internal fun GlowScene(modifier: Modifier = Modifier) {
    val clock = loop(4600, .62f)
    val film = remember { Path().apply { addRoundRect(RoundRect(52f, 28f, 348f, 192f, Art.round)) } }
    Hero("A soft light over your film that gathers into an alert.", modifier) {
        val t = clock.value
        val bloom = FastOutSlowInEasing.transform(span(t, .06f, .36f))
        val gather = FastOutSlowInEasing.transform(span(t, .4f, .66f))
        val fade = 1f - span(t, .88f, 1f)
        // The film
        drawRoundRect(Art.night, Offset(52f, 28f), Size(296f, 164f), Art.round)
        clipPath(film) {
            drawCircle(Art.soft, 14f, Offset(298f, 66f), alpha = .18f)
            drawOval(Art.light, Offset(20f, 144f), Size(230f, 120f), alpha = .14f)
            drawOval(Art.light, Offset(170f, 156f), Size(240f, 110f), alpha = .1f)
            glow(
                Offset(200f, 110f - gather * 50f),
                30f + bloom * 130f - gather * 80f,
                bloom * fade,
            )
        }
        drawRoundRect(Art.white, Offset(52f, 28f), Size(296f, 164f), Art.round, style = Art.stroke)
        val width = 22f + gather * 98f
        val height = 22f + gather * 4f
        val top = 99f - gather * 52f
        drawRoundRect(
            Art.white,
            Offset(200f - width / 2, top),
            Size(width, height),
            CornerRadius(height / 2),
            alpha = bloom * fade,
        )
        val words = span(gather, .7f, 1f) * fade
        drawCircle(hex(0x234BE0), 7f, Offset(200f - width / 2 + 14f, top + height / 2), alpha = words)
        drawRoundRect(Art.deep, Offset(200f - width / 2 + 28f, top + height / 2 - 3.5f), Size(70f, 7f), CornerRadius(3.5f), alpha = words)
    }
}

/**
 * The three ways it can tell you, left to right and quietest first: a tick, a pause with a chime,
 * and the strong alert. Each takes its turn; with motion off all three are lit together.
 */
@Composable
internal fun AlertsScene(modifier: Modifier = Modifier) {
    val reduced = Reduced.current
    val clock = loop(5400, 0f)
    val bell = remember { bellShape() }
    Hero(
        "Three alert levels: a quiet tick, a pause with a chime, and a strong full-screen alert.",
        modifier,
        tall = 144f,
    ) {
        val t = clock.value
        fun turn(i: Int) =
            if (reduced) 1f
            else span(t, i / 3f, i / 3f + .08f) * (1f - span(t, (i + 1) / 3f - .08f, (i + 1) / 3f))
        // How far through its turn, for the one-off movement inside it.
        fun part(i: Int) = if (reduced) .35f else span(t, i / 3f, (i + 1) / 3f)
        for (i in 0..2) {
            val on = turn(i)
            val x = 84f + i * 116f
            val middle = Offset(x, 70f)
            glow(middle, 66f + i * 12f, .2f + on * .7f)
            val shake =
                if (i == 2 && !reduced) sin(part(i) * 2 * PI.toFloat() * 9f) * 2.5f * on else 0f
            val show = .55f + on * .45f
            translate(shake, 0f) {
                drawRoundRect(Art.deep, Offset(x - 32f, 22f), Size(64f, 94f), CornerRadius(14f), alpha = .55f)
                slab(x - 32f, 22f, 64f, 94f, CornerRadius(14f), alpha = show)
                drawLine(Art.white, Offset(x - 7f, 31f), Offset(x + 7f, 31f), Art.LINE, StrokeCap.Round, alpha = show)
                when (i) {
                    0 -> {
                        drawCircle(Art.white, 5f, middle, alpha = show)
                        sides(Art.white, middle, 14f, show)
                    }
                    1 -> {
                        translate(x, 60f) {
                            scale(1.3f, 1.3f, Offset.Zero) {
                                drawPath(bell, Art.white, alpha = show)
                                drawCircle(Art.white, 2.2f, Offset(0f, 8f), alpha = show)
                            }
                        }
                        for (left in listOf(x - 9f, x + 3f))
                            drawRoundRect(Art.white, Offset(left, 80f), Size(6f, 18f), CornerRadius(3f), alpha = show)
                    }
                    else -> {
                        // The whole screen lights.
                        drawRoundRect(Art.white, Offset(x - 25f, 38f), Size(50f, 70f), CornerRadius(8f), alpha = .3f + on * .7f)
                        translate(x, 74f) {
                            scale(1.8f, 1.8f, Offset.Zero) {
                                drawPath(bell, hex(0x234BE0))
                                drawCircle(hex(0x234BE0), 2.2f, Offset(0f, 8f))
                            }
                        }
                    }
                }
            }
            when (i) {
                0, 1 -> {
                    // A single small ripple for the tick, two wider ones for the chime.
                    repeat(i + 1) { n ->
                        val r = span(part(i), .12f + n * .22f, .62f + n * .22f)
                        if (r > 0f && r < 1f)
                            sides(Art.soft, middle, 36f + r * (10f + i * 8f), (1f - r) * on)
                    }
                }
                else -> {
                    for (side in listOf(-1f, 1f)) {
                        val edge = x + side * 40f + shake
                        drawLine(Art.white, Offset(edge, 54f), Offset(edge, 86f), Art.LINE, StrokeCap.Round, alpha = on)
                        drawLine(Art.white, Offset(edge + side * 8f, 62f), Offset(edge + side * 8f, 78f), Art.LINE, StrokeCap.Round, alpha = on * .6f)
                    }
                    // The flash.
                    for (ray in listOf(-1f, 0f, 1f))
                        drawLine(
                            Art.white,
                            Offset(x + ray * 14f, 15f - (1f - abs(ray)) * 2f),
                            Offset(x + ray * 22f, 6f - (1f - abs(ray)) * 3f),
                            Art.LINE,
                            StrokeCap.Round,
                            alpha = on,
                        )
                }
            }
            // One, two, three: how much it asks of you.
            repeat(i + 1) { n ->
                drawCircle(Art.white, 4f, Offset(x - i * 7f + n * 14f, 130f), alpha = .4f + on * .6f)
            }
        }
    }
}

/** Nothing heard yet: a shut door and a line with hardly a ripple in it. */
@Composable
internal fun QuietScene(modifier: Modifier = Modifier) {
    val clock = loop(5200, .2f)
    val door = remember { archway(172f, 38f, 56f, 140f) }
    val line = remember { Path() }
    Hero("A shut door. Nothing heard yet.", modifier, tall = 172f) {
        glow(Offset(200f, 90f), 112f, .6f)
        wave(line, 16f, 384f, 104f, 4f, clock.value, .75f, Art.soft)
        floor(140f, 48f, 352f)
        drawPath(door, hex(0x1B38B0))
        drawPath(door, Art.glass)
        drawPath(door, Art.white, style = Art.stroke)
        slab(182f, 62f, 36f, 30f, CornerRadius(8f))
        slab(182f, 100f, 36f, 32f, CornerRadius(8f))
        drawCircle(Art.white, 3.5f, Offset(182f, 96f))
    }
}

/** The screen goes dark and the listening carries on. */
@Composable
internal fun ScreenOffScene(ready: Boolean, modifier: Modifier = Modifier) {
    val clock = loop(5200, .7f)
    val check = appear(ready)
    val line = remember { Path() }
    Hero("A phone with its screen off, still listening.", modifier) {
        val t = clock.value
        val off = span(t, .24f, .4f) * (1f - span(t, .9f, 1f))
        val phase = t * 3f
        glow(Offset(200f, 112f), 112f, .75f - off * .25f)
        wave(line, 16f, 384f, 128f, 16f, phase, .9f, Art.soft)
        phone(164f, 28f, 72f, 164f, lerp(hex(0x2E5BF0), Art.night, off))
        // What the lit screen shows, then a moon once it's off.
        repeat(3) { i ->
            drawRoundRect(
                Art.white,
                Offset(178f, 58f + i * 16f),
                Size(if (i == 2) 26f else 44f, 8f),
                CornerRadius(4f),
                alpha = (1f - off) * .8f,
            )
        }
        drawCircle(Art.soft, 13f, Offset(200f, 74f), alpha = off * .9f)
        drawCircle(Art.night, 12f, Offset(207f, 69f), alpha = off)
        clipRect(169f, 33f, 231f, 187f) {
            wave(line, 16f, 384f, 128f, 16f, phase, .55f + off * .35f)
        }
        badge(Offset(240f, 40f), check.value)
    }
}

/** A knock alert taking over the lock screen. */
@Composable
internal fun LockScreenScene(allowed: Boolean, modifier: Modifier = Modifier) {
    val clock = loop(2400, .5f)
    val check = appear(allowed)
    val door = remember { archway(184f, 70f, 32f, 120f) }
    Hero("A door alert filling the lock screen.", modifier) {
        val t = clock.value
        val rise = FastOutSlowInEasing.transform(span(t, .1f, .35f)) * (1f - span(t, .88f, 1f))
        glow(Offset(200f, 104f), 90f + rise * 60f, .4f + rise * .6f)
        sides(Art.soft, Offset(200f, 110f), 58f + t * 44f, rise * (1f - t))
        phone(160f, 18f, 80f, 184f)
        if (rise > 0f) {
            clipRect(164f, 34f, 236f, 198f) {
                glow(Offset(200f, 96f), 40f + rise * 70f, rise)
                translate(0f, (1f - rise) * 24f) {
                    drawPath(door, Art.white, alpha = rise)
                    drawCircle(hex(0x234BE0), 2.8f, Offset(190f, 100f), alpha = rise)
                    drawRoundRect(Art.white, Offset(178f, 138f), Size(44f, 8f), CornerRadius(4f), alpha = rise)
                    drawRoundRect(Art.white, Offset(186f, 154f), Size(28f, 7f), CornerRadius(3.5f), alpha = rise * .55f)
                }
            }
        }
        badge(Offset(244f, 38f), check.value)
    }
}

/** Setup is finished: the door stands ajar and the light comes through. */
@Composable
internal fun DoneScene(modifier: Modifier = Modifier) {
    val reduced = Reduced.current
    val open = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(reduced) {
        if (reduced) open.snapTo(1f)
        else open.animateTo(1f, tween(1100, delayMillis = 150, easing = FastOutSlowInEasing))
    }
    val frame = remember { archway(158f, 34f, 92f, 186f) }
    val leaf = remember { Path() }
    val spill = remember { Path() }
    Hero("A door standing open, with light coming through.", modifier) {
        val v = open.value
        glow(Offset(214f, 108f), 90f + v * 90f, .45f + v * .55f)
        floor(186f, 48f, 352f)
        spill.rewind()
        spill.moveTo(158f, 187f)
        spill.lineTo(250f, 187f)
        spill.lineTo(250f + v * 76f, 218f)
        spill.lineTo(158f + v * 22f, 218f)
        spill.close()
        drawPath(spill, Art.soft, alpha = .3f * v)
        drawPath(frame, Art.white, alpha = .35f + .6f * v)
        drawPath(frame, Art.white, style = Art.stroke)
        // The leaf swings on its left hinge.
        val edge = 250f - v * 52f
        leaf.rewind()
        leaf.moveTo(158f, 186f)
        leaf.lineTo(158f, 80f)
        leaf.cubicTo(158f, 52f, 180f, 36f - v * 2f, edge, 34f + v * 24f)
        leaf.lineTo(edge, 186f + v * 20f)
        leaf.close()
        drawPath(leaf, hex(0x1B38B0))
        drawPath(leaf, Art.glass)
        drawPath(leaf, Art.white, style = Art.stroke)
        drawCircle(Art.white, 4.5f, Offset(edge - 12f, 124f + v * 8f))
    }
}

/**
 * Try it's centrepiece, in the same card as the other pictures: rings that move with the room, and a
 * dot for each of the two knocks as it is heard.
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
    val clock = loop(4800, .25f)
    val small = largeType || compactHeight
    val across = if (small) 60.dp else 84.dp
    Column(
        modifier
            .sharedHero()
            .fillMaxWidth()
            .then(if (small) Modifier.height(176.dp) else Modifier.aspectRatio(400f / 256f))
            .clip(corner)
            .background(Art.field),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val heard = if (reduced) 0f else level().coerceIn(0f, 1f)
                glow(center, size.height * (.72f + heard * .3f), .55f + heard * .45f)
                repeat(4) { i ->
                    val breath =
                        if (live) .5f - .5f * cos(2 * PI.toFloat() * (clock.value - i * .12f)) else 0f
                    drawCircle(
                        Art.white,
                        across.toPx() / 2 + (i + 1) * 15.dp.toPx() + breath * 4.dp.toPx() +
                            heard * (i + 1) * 10.dp.toPx(),
                        alpha = (.48f - i * .11f + heard * .4f).coerceIn(0f, 1f),
                        style = Stroke(1.5.dp.toPx() + heard * 2.dp.toPx()),
                    )
                }
            }
            Box(
                Modifier.size(across).background(Art.white, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Glyph(
                    when {
                        done -> R.drawable.ic_check
                        live -> R.drawable.ic_ear
                        else -> R.drawable.ic_mic
                    },
                    hex(0x234BE0),
                    if (small) 30 else 40,
                )
            }
            Burst(burst, Modifier.matchParentSize(), Art.white)
        }
        Row(
            Modifier.padding(bottom = if (small) 8.dp else 14.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = "$knocks of 2 knocks heard"
                },
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            repeat(2) { KnockDot(it + 1, it < knocks) }
        }
    }
}

/** The accent, lit from the top left like the pictures. */
@Composable
internal fun discBrush(): Brush {
    val dark = p.dark
    return remember(dark) {
        Brush.linearGradient(
            if (dark) listOf(hex(0xADC1FF), hex(0x6C8CF4)) else listOf(hex(0x3B68F6), hex(0x173BC2))
        )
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
            .background(if (on) Art.white else hex(0x1B38B0), CircleShape)
            .border(1.5.dp, Art.white.copy(alpha = if (on) 1f else .65f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Label("$number", 16, if (on) hex(0x234BE0) else Art.white, true, Modifier.clearAndSetSemantics {})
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
