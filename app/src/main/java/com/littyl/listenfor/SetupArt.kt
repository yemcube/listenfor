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

/** A cobalt disc inside breathing rings, the same rhythm as the door arches. */
@Composable
internal fun Emblem(icon: Int) {
    val reduced = Reduced.current
    val accent = p.accent
    val phase =
        if (!reduced)
            rememberInfiniteTransition(label = "emblem")
                .animateFloat(
                    0f,
                    1f,
                    infiniteRepeatable(tween(4800, easing = LinearEasing)),
                    label = "breath",
                )
        else remember { mutableFloatStateOf(.25f) }
    val height = if (largeType || compactHeight) 128.dp else 196.dp
    Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val base = size.height / 2
            repeat(3) { i ->
                val wave = .5f - .5f * cos(2 * PI.toFloat() * (phase.value - i * .14f))
                drawCircle(
                    accent,
                    base * (.58f + i * .17f) + wave * 5.dp.toPx(),
                    center,
                    alpha = .34f - i * .1f,
                    style = Stroke(1.5.dp.toPx()),
                )
            }
        }
        Box(
            Modifier.size(if (largeType || compactHeight) 72.dp else 96.dp)
                .background(discBrush(), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Glyph(icon, p.ink, 44)
        }
    }
}

/** A short celebration over the emblem: two rings and a crown of strokes. */
@Composable
internal fun Burst(fire: Int, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    if (fire == 0 || Reduced.current) return
    val t = remember(fire) { Animatable(0f) }
    LaunchedEffect(fire) { t.animateTo(1f, tween(900, easing = LinearOutSlowInEasing)) }
    val accent = if (color == Color.Unspecified) p.accent else color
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
        Art.stroke,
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
    val door = remember { archway(308f, 56f, 72f, 196f) }
    Canvas(modifier) {
        drawRect(Art.field)
        val zoom = min(size.width / 400f, size.height / 220f)
        withTransform({
            translate((size.width - 400 * zoom) / 2, (size.height - 220 * zoom) / 2)
            scale(zoom, zoom, Offset.Zero)
        }) {
            val now = t()
            glow(Offset(40f, -10f), 220f, .38f)
            floor(196f)
            // Sofa
            slab(26f, 128f, 124f, 52f)
            slab(16f, 150f, 24f, 44f)
            slab(138f, 150f, 24f, 44f)
            // The person watching, wearing headphones
            val head = Offset(82f, 96f)
            drawRoundRect(Art.white, Offset(60f, 118f), Size(46f, 52f), CornerRadius(22f), alpha = .92f)
            val glowing = window(now, .66f, .78f) * (1f - window(now, .9f, 1f))
            if (glowing > 0f) {
                glow(head, 70f, glowing)
                ring(Art.white, head, 40f, glowing, 200f, 40f)
                ring(Art.white, head, 50f, glowing * .6f, 205f, 30f)
            }
            drawCircle(Art.white, 19f, head, alpha = .92f)
            drawArc(
                Art.soft,
                180f,
                180f,
                false,
                Offset(head.x - 25f, head.y - 27f),
                Size(50f, 54f),
                style = Art.stroke,
            )
            for (x in listOf(head.x - 29f, head.x + 18f)) {
                drawRoundRect(Art.deep, Offset(x, head.y - 6f), Size(11f, 22f), CornerRadius(5f))
                drawRoundRect(Art.soft, Offset(x, head.y - 6f), Size(11f, 22f), CornerRadius(5f), style = Art.stroke)
            }
            // Side table and phone
            drawLine(Art.white, Offset(178f, 166f), Offset(232f, 166f), Art.LINE, StrokeCap.Round)
            drawLine(Art.white, Offset(186f, 166f), Offset(186f, 196f), Art.LINE, StrokeCap.Round)
            drawLine(Art.white, Offset(224f, 166f), Offset(224f, 196f), Art.LINE, StrokeCap.Round)
            val lit = window(now, .36f, .46f) * (1f - window(now, .9f, 1f))
            glow(Offset(207f, 138f), 62f, lit)
            drawRoundRect(Art.deep, Offset(193f, 112f), Size(28f, 52f), CornerRadius(8f))
            drawRoundRect(Art.white, Offset(193f, 112f), Size(28f, 52f), CornerRadius(8f), style = Art.stroke)
            if (lit > 0f)
                repeat(5) { i ->
                    val h = (5f + 9f * abs(sin(i * 1.3f + now * 40f))) * lit
                    val x = 200f + i * 3.6f
                    drawLine(Art.white, Offset(x, 138f - h / 2), Offset(x, 138f + h / 2), 2f, StrokeCap.Round)
                }
            // Door
            val knock =
                max(
                    1f - abs(now - .07f) / .035f,
                    1f - abs(now - .17f) / .035f,
                ).coerceAtLeast(0f)
            glow(Offset(344f, 122f), 84f, .45f + knock * .55f)
            translate(-knock * 2.5f, 0f) {
                drawPath(door, hex(0x1B38B0))
                drawPath(door, Art.glass)
                drawPath(door, Art.white, style = Art.stroke)
                slab(320f, 92f, 48f, 40f, CornerRadius(8f))
                slab(320f, 142f, 48f, 44f, CornerRadius(8f))
                drawCircle(Art.white, 4f, Offset(318f, 140f))
            }
            // Knock rings travel from the door to the phone
            for (start in listOf(.07f, .17f)) {
                val r = window(now, start, start + .34f)
                if (r > 0f && r < 1f)
                    ring(Art.soft, Offset(318f, 122f), 14f + r * 92f, 1f - r * .75f, 138f, 84f)
            }
            // The tick travels back to the headphones
            val send = window(now, .54f, .68f)
            if (send > 0f && send < 1f) {
                val from = Offset(207f, 108f)
                val peak = Offset(150f, 30f)
                val to = Offset(104f, 82f)
                fun at(s: Float) =
                    from * ((1 - s) * (1 - s)) + peak * (2 * (1 - s) * s) + to * (s * s)
                glow(at(send), 22f)
                repeat(4) { i ->
                    val s = (send - i * .07f).coerceAtLeast(0f)
                    drawCircle(Art.white, 6f - i, at(s), alpha = 1f - i * .24f)
                }
            }
        }
    }
}
