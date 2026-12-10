package com.littyl.listenfor

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import kotlin.math.*

enum class Engraving {
    Idle,
    Live,
    Alert,
}

private val doorway =
    listOf(
            "M155 168V88a38 38 0 0 1 76 0v80Z",
            "M156 168V88q0-29 28-36l22 17v112Z",
            "m163 87 35 7v77l-35-10Z",
            "m166 95 28 6v31l-28-6Z",
            "m206 181 25-13 90 31H167Z",
            "M36 168h119m76 0h135",
            "m240 87 10-7m-8 16h15m-16 10 11 5",
        )
        .map { PathParser().parsePathString(it).toPath() }
private val arches =
    List(24) { i ->
        val x = 26 + i * 6.4f
        val y = 166 - i * .9f
        val rx = 172 - i * 6.4f
        Path().apply {
            moveTo(x, 199f)
            lineTo(x, y)
            arcTo(
                Rect(x, y - (143 - i * 4.6f), x + 2 * rx, y + (143 - i * 4.6f)),
                180f,
                180f,
                false,
            )
            relativeLineTo(0f, 36f)
        }
    }

/** The breathing arches move as this many staggered groups. */
private const val BREATHS = 3

/** Kept as a texture and redrawn only when its own contents change. */
private fun Modifier.cached() = graphicsLayer {
    compositingStrategy = CompositingStrategy.Offscreen
}

@Composable
fun Door(
    kind: Engraving,
    modifier: Modifier = Modifier.fillMaxWidth().aspectRatio(400f / 199f),
    knocks: Int = 0,
) {
    val dark = p.dark
    // Rings spread from the door each time the count goes up.
    val ripple = remember { Animatable(1f) }
    var rung by remember { mutableIntStateOf(knocks) }
    val reduced = Reduced.current
    LaunchedEffect(knocks) {
        if (knocks != rung) {
            rung = knocks
            if (!reduced) {
                ripple.snapTo(0f)
                ripple.animateTo(1f, tween(1100, easing = LinearOutSlowInEasing))
            }
        }
    }
    val palette =
        when (kind) {
            Engraving.Live -> listOf(0x234BE0, 0xD1DBFF, 0x101F50, 0xFFFFFF)
            Engraving.Alert -> listOf(0x1532A6, 0xB2C6FF, 0x081947, 0xFFFFFF)
            Engraving.Idle ->
                if (dark) listOf(0x27344E, 0x97B0E5, 0x101A32, 0xA6BEFF)
                else listOf(0xDDE6F8, 0x5272BB, 0x173777, 0xFFFFFF)
        }
    val colors =
        palette.map {
            animateColorAsState(
                hex(it),
                if (Reduced.current) snap() else tween(220),
                label = "door ink",
            )
        }
    val moving = kind == Engraving.Live && !Reduced.current
    val pulse = ambient(moving, 4800)
    // The art is 400 x 199 and each layer places it the same way.
    fun DrawScope.placed(art: DrawScope.() -> Unit) =
        withTransform({
            if (kind == Engraving.Alert) {
                val zoom = max(size.width / 400f, size.height / 199f)
                translate((size.width - 400 * zoom) / 2, (size.height - 199 * zoom) / 2)
                scale(zoom, zoom, Offset.Zero)
            } else {
                // A wider plate than the art crops around the door instead of squashing it.
                val across = size.width / 400f
                val down = max(size.height / 199f, across)
                translate(0f, doorShift(size.height, down))
                scale(across, down, Offset.Zero)
            }
        }, art)
    fun DrawScope.arch(i: Int, path: Path) =
        drawPath(
            path,
            colors[1].value,
            alpha = .24f + i * .016f,
            style = Stroke(if (i % 4 == 0) 2f else 1f),
        )
    fun DrawScope.front() {
        val (field, arch, leaf, light) = colors.map { it.value }
        drawPath(doorway[0], light)
        drawPath(doorway[0], leaf, style = Stroke(3f))
        drawPath(doorway[1], leaf)
        drawPath(doorway[2], field, style = Stroke(1f))
        drawPath(doorway[3], field, style = Stroke(1f))
        drawCircle(light, 2.7f, Offset(197f, 141f))
        drawPath(doorway[4], light)
        repeat(8) { i ->
            val start = Offset(210 + i * 2.7f, 180 - i * 1.4f)
            drawLine(field, start, start + Offset(-30f + i * 13, 19 + i * 1.4f), .8f)
        }
        drawPath(doorway[5], arch, alpha = .45f, style = Stroke(1f))
        val spread = ripple.value
        if (spread < 1f)
            repeat(3) { i ->
                val r = (spread * 1.4f - i * .2f).coerceIn(0f, 1f)
                if (r > 0f && r < 1f)
                    drawCircle(
                        if (kind == Engraving.Idle) arch else light,
                        34f + r * 150f,
                        Offset(193f, 120f),
                        alpha = (1f - r) * .9f,
                        style = Stroke(4f * (1f - r) + 1f),
                    )
            }
        if (kind == Engraving.Alert)
            drawPath(doorway[6], light, style = Stroke(3f, cap = StrokeCap.Round))
    }
    if (!moving)
        Canvas(modifier.clipToBounds()) {
            drawRect(colors[0].value)
            placed {
                arches.forEachIndexed { i, path -> arch(i, path) }
                front()
            }
        }
    else
        // Nothing here is redrawn as it breathes: each part is a texture, and only the opacity and
        // size of the three breathing ones change.
        Box(modifier.clipToBounds()) {
            Canvas(Modifier.fillMaxSize().cached()) {
                drawRect(colors[0].value)
                placed { arches.forEachIndexed { i, path -> if (i % 4 != 0) arch(i, path) } }
            }
            repeat(BREATHS) { group ->
                Canvas(
                    Modifier.fillMaxSize().graphicsLayer {
                        val phase = pulse.value + group / BREATHS.toFloat()
                        val t = (.5 - .5 * cos(2 * PI * phase)).toFloat()
                        val down = max(size.height / 199f, size.width / 400f)
                        compositingStrategy = CompositingStrategy.Offscreen
                        alpha = .28f + .63f * t
                        scaleX = .98f + .045f * t
                        scaleY = scaleX
                        transformOrigin =
                            TransformOrigin(
                                194f / 400f,
                                (doorShift(size.height, down) + 167f * down) / size.height,
                            )
                    }
                ) {
                    placed {
                        for (i in group * 4 until arches.size step BREATHS * 4)
                            drawPath(arches[i], colors[1].value, style = Stroke(2f))
                    }
                }
            }
            Canvas(Modifier.fillMaxSize().cached()) { placed { front() } }
        }
}

@Composable
fun Meter(large: Boolean, quality: SampleQuality, ink: Color, level: () -> Float = { 1f }) {
    val phase = ambient(quality == SampleQuality.Recording, 4800)
    val n = if (large) 27 else 16
    Canvas(
        (if (large) Modifier.fillMaxWidth().height(90.dp) else Modifier.size(90.dp, 26.dp))
            .graphicsLayer()
    ) {
        val pitch = minOf(size.width / n, (if (large) 11 else 6).dp.toPx())
        val stroke = pitch * .53f
        repeat(n) { i ->
            val base =
                (if (large) 12 + 58 * abs(sin(i * .83) * cos(i * .24))
                    else 4 + 16 * abs(sin(i * .83) * cos(i * .24)))
                    .toFloat()
            val h =
                when (quality) {
                        SampleQuality.Unavailable,
                        SampleQuality.Ready -> 3f
                        SampleQuality.Noise, SampleQuality.Quiet -> base * .18f
                        SampleQuality.Recording ->
                            base *
                                level() *
                                (.775f + .225f * cos((phase.value * 2 * PI + i * .21)).toFloat())
                        SampleQuality.Good -> base * level().coerceIn(0f, 1f)
                    }
                    .dp
                    .toPx()
            val x = size.width / 2 + (i - (n - 1) / 2f) * pitch
            drawLine(
                ink,
                Offset(x, center.y - max(0f, h - stroke) / 2),
                Offset(x, center.y + max(.1f, h - stroke) / 2),
                stroke,
                StrokeCap.Round,
            )
        }
    }
}
