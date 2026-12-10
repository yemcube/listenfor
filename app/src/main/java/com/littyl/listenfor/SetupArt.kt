package com.littyl.listenfor

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlin.math.*

/**
 * A step's picture: a cobalt disc inside breathing rings, the same rhythm as the door arches.
 * `level` pushes the rings out while the microphone hears something.
 */
@Composable
internal fun Emblem(
    icon: Int,
    done: Boolean = false,
    breathe: Boolean = true,
    level: () -> Float = { 0f },
) {
    val reduced = Reduced.current
    val accent = p.accent
    val phase =
        if (breathe && !reduced)
            rememberInfiniteTransition(label = "emblem")
                .animateFloat(
                    0f,
                    1f,
                    infiniteRepeatable(tween(4800, easing = LinearEasing)),
                    label = "breath",
                )
        else remember { mutableFloatStateOf(.25f) }
    val pop = remember { Animatable(1f) }
    var wasDone by remember { mutableStateOf(done) }
    LaunchedEffect(done) {
        if (done && !wasDone && !reduced) {
            pop.snapTo(.7f)
            pop.animateTo(1f, Motion.lively())
        }
        wasDone = done
    }
    val height = if (largeType) 128.dp else 196.dp
    Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val base = size.height / 2
            val heard = level().coerceIn(0f, 1f)
            repeat(3) { i ->
                val wave = .5f - .5f * cos(2 * PI.toFloat() * (phase.value - i * .14f))
                val radius = base * (.58f + i * .17f) + wave * 5.dp.toPx() + heard * (i + 1) * 9.dp.toPx()
                drawCircle(
                    accent,
                    radius,
                    center,
                    alpha = (.34f - i * .1f) + heard * .2f,
                    style = Stroke(1.5.dp.toPx()),
                )
            }
        }
        Box(
            Modifier.size(if (largeType) 72.dp else 96.dp)
                .graphicsLayer {
                    scaleX = pop.value
                    scaleY = pop.value
                }
                .background(accent, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Glyph(if (done) R.drawable.ic_check else icon, p.ink, 44)
        }
    }
}

/** A short celebration over the emblem: two rings and a crown of strokes. */
@Composable
internal fun Burst(fire: Int, modifier: Modifier = Modifier) {
    if (fire == 0 || Reduced.current) return
    val t = remember(fire) { Animatable(0f) }
    LaunchedEffect(fire) { t.animateTo(1f, tween(900, easing = LinearOutSlowInEasing)) }
    val accent = p.accent
    Canvas(modifier) {
        val v = t.value
        if (v >= 1f) return@Canvas
        val base = size.height / 2
        repeat(2) { i ->
            val r = (v - i * .18f).coerceAtLeast(0f)
            if (r > 0f)
                drawCircle(
                    accent,
                    base * (.5f + r * .75f),
                    center,
                    alpha = (1f - r).coerceIn(0f, 1f) * .8f,
                    style = Stroke(3.dp.toPx() * (1f - r)),
                )
        }
        repeat(14) { i ->
            val angle = 2 * PI * i / 14 + if (i % 2 == 0) .0 else .11
            val from = base * (.58f + v * (if (i % 2 == 0) .55f else .38f))
            val length = base * .2f * (1f - v)
            val dir = Offset(cos(angle).toFloat(), sin(angle).toFloat())
            drawLine(
                accent,
                center + dir * from,
                center + dir * (from + length),
                3.dp.toPx(),
                StrokeCap.Round,
                alpha = 1f - v,
            )
        }
    }
}

private fun DrawScope.ring(color: Color, at: Offset, radius: Float, alpha: Float, from: Float, sweep: Float) {
    drawArc(
        color,
        from,
        sweep,
        false,
        Offset(at.x - radius, at.y - radius),
        Size(radius * 2, radius * 2),
        alpha.coerceIn(0f, 1f),
        Stroke(3f, cap = StrokeCap.Round),
    )
}

private fun window(t: Float, start: Float, end: Float) = ((t - start) / (end - start)).coerceIn(0f, 1f)

/** Which of the three captions the scene is showing at `t`. */
internal fun scenePhase(t: Float) = if (t < .34f) 0 else if (t < .64f) 1 else 2

/**
 * Someone knocks, the phone beside the sofa hears it, and the headphones tick. Drawn in a 400 × 220
 * space; `t` runs from 0 to 1 and is read only while drawing.
 */
@Composable
internal fun SetupScene(t: () -> Float, modifier: Modifier = Modifier) {
    val ink = p.fg
    val accent = p.accent
    val soft = if (p.dark) hex(0x27344E) else hex(0xDDE6F8)
    val light = if (p.dark) hex(0x101A32) else Color.White
    Canvas(modifier) {
        val zoom = min(size.width / 400f, size.height / 220f)
        withTransform({
            translate((size.width - 400 * zoom) / 2, (size.height - 220 * zoom) / 2)
            scale(zoom, zoom, Offset.Zero)
        }) {
            val now = t()
            val line = Stroke(3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            // Floor
            drawLine(ink, Offset(12f, 198f), Offset(388f, 198f), 2f, StrokeCap.Round, alpha = .35f)
            // Sofa
            drawRoundRect(soft, Offset(22f, 128f), Size(132f, 52f), CornerRadius(18f))
            drawRoundRect(soft, Offset(14f, 150f), Size(26f, 42f), CornerRadius(12f))
            drawRoundRect(soft, Offset(136f, 150f), Size(26f, 42f), CornerRadius(12f))
            drawRoundRect(accent, Offset(34f, 164f), Size(108f, 24f), CornerRadius(10f), alpha = .35f)
            // The person watching, wearing headphones
            val head = Offset(82f, 96f)
            drawRoundRect(ink, Offset(60f, 118f), Size(46f, 52f), CornerRadius(22f), alpha = .85f)
            drawCircle(ink, 19f, head, alpha = .85f)
            val glow = window(now, .66f, .78f) * (1f - window(now, .9f, 1f))
            if (glow > 0f) {
                drawCircle(accent, 30f + glow * 10f, head, alpha = .18f * glow)
                ring(accent, head, 38f, glow, 200f, 40f)
                ring(accent, head, 48f, glow * .6f, 205f, 30f)
            }
            drawArc(
                accent,
                180f,
                180f,
                false,
                Offset(head.x - 25f, head.y - 27f),
                Size(50f, 54f),
                style = Stroke(5f, cap = StrokeCap.Round),
            )
            drawRoundRect(accent, Offset(head.x - 30f, head.y - 6f), Size(11f, 22f), CornerRadius(5f))
            drawRoundRect(accent, Offset(head.x + 19f, head.y - 6f), Size(11f, 22f), CornerRadius(5f))
            // Side table and phone
            drawLine(ink, Offset(178f, 164f), Offset(232f, 164f), 4f, StrokeCap.Round)
            drawLine(ink, Offset(186f, 164f), Offset(186f, 196f), 3f, StrokeCap.Round)
            drawLine(ink, Offset(224f, 164f), Offset(224f, 196f), 3f, StrokeCap.Round)
            val lit = window(now, .36f, .46f) * (1f - window(now, .9f, 1f))
            drawRoundRect(light, Offset(193f, 112f), Size(28f, 52f), CornerRadius(6f))
            drawRoundRect(accent, Offset(196f, 115f), Size(22f, 46f), CornerRadius(4f), alpha = lit)
            drawRoundRect(ink, Offset(193f, 112f), Size(28f, 52f), CornerRadius(6f), style = line)
            if (lit > 0f)
                repeat(5) { i ->
                    val h = (5f + 9f * abs(sin(i * 1.3f + now * 40f))) * lit
                    val x = 200f + i * 3.6f
                    drawLine(light, Offset(x, 138f - h / 2), Offset(x, 138f + h / 2), 2f, StrokeCap.Round)
                }
            // Door
            val knock =
                max(
                    1f - abs(now - .07f) / .035f,
                    1f - abs(now - .17f) / .035f,
                ).coerceAtLeast(0f)
            val door =
                Path().apply {
                    moveTo(308f, 198f)
                    lineTo(308f, 92f)
                    arcTo(Rect(308f, 56f, 380f, 128f), 180f, 180f, false)
                    lineTo(380f, 198f)
                    close()
                }
            translate(-knock * 2.5f, 0f) {
                drawPath(door, soft)
                drawPath(door, ink, style = line)
                drawRoundRect(accent, Offset(320f, 92f), Size(48f, 40f), CornerRadius(8f), alpha = .28f)
                drawRoundRect(accent, Offset(320f, 142f), Size(48f, 44f), CornerRadius(8f), alpha = .28f)
                drawCircle(ink, 4f, Offset(318f, 140f))
            }
            // Knock rings travel from the door to the phone
            for (start in listOf(.07f, .17f)) {
                val r = window(now, start, start + .34f)
                if (r > 0f && r < 1f)
                    ring(accent, Offset(318f, 122f), 14f + r * 92f, 1f - r * .75f, 138f, 84f)
            }
            // The tick travels back to the headphones
            val send = window(now, .54f, .68f)
            if (send > 0f && send < 1f) {
                val from = Offset(207f, 108f)
                val peak = Offset(150f, 30f)
                val to = Offset(104f, 82f)
                fun at(s: Float) =
                    from * ((1 - s) * (1 - s)) + peak * (2 * (1 - s) * s) + to * (s * s)
                repeat(4) { i ->
                    val s = (send - i * .07f).coerceAtLeast(0f)
                    drawCircle(accent, 6f - i, at(s), alpha = 1f - i * .24f)
                }
            }
        }
    }
}
