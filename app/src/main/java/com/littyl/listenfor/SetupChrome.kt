package com.littyl.listenfor

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Setup progress: a thin bar with one continuous fill. `filled` is read only while drawing. */
@Composable
internal fun SetupBar(filled: () -> Float, total: Int, description: String, modifier: Modifier = Modifier) {
    val track = p.fg.copy(alpha = .1f)
    val dark = p.dark
    Box(
        modifier
            .height(4.dp)
            .clearAndSetSemantics { contentDescription = description }
            .drawWithCache {
                val fill =
                    Brush.horizontalGradient(
                        if (dark) listOf(hex(0x6C8CF4), hex(0xADC1FF))
                        else listOf(hex(0x173BC2), hex(0x3B68F6))
                    )
                val radius = CornerRadius(size.height / 2)
                onDrawBehind {
                    drawRoundRect(track, cornerRadius = radius)
                    val width = size.width * (filled() / total).coerceIn(0f, 1f)
                    if (width > 0f)
                        drawRoundRect(fill, size = Size(width, size.height), cornerRadius = radius)
                }
            }
    )
}

/** A bullet's icon: the same lit cobalt and corner as the setup pictures. */
@Composable
internal fun FactIcon(icon: Int) {
    Box(
        Modifier.size(40.dp).background(discBrush(), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Glyph(icon, p.ink, 22)
    }
}

/** A checklist mark. When the item is done the disc fills and the tick is drawn into it. */
@Composable
internal fun DrawnTick(done: Boolean) {
    val reduced = Reduced.current
    val shown = remember { Animatable(if (reduced && done) 1f else 0f) }
    LaunchedEffect(done, reduced) {
        val to = if (done) 1f else 0f
        if (reduced) shown.snapTo(to)
        else {
            delay(260)
            shown.animateTo(to, tween(480, easing = FastOutSlowInEasing))
        }
    }
    val fill = discBrush()
    val ink = p.ink
    val ring = p.line
    Canvas(Modifier.size(24.dp)) {
        val v = shown.value
        val radius = size.minDimension / 2
        val line = 2.dp.toPx()
        if (v < 1f)
            drawCircle(ring, radius - line, alpha = 1f - v, style = Stroke(1.5.dp.toPx()))
        val grow = (v * 2f).coerceAtMost(1f)
        if (grow > 0f) drawCircle(fill, radius * grow)
        fun at(x: Float, y: Float) = Offset(size.width * x, size.height * y)
        fun stroke(from: Offset, to: Offset, part: Float) {
            if (part > 0f) drawLine(ink, from, from + (to - from) * part, line, StrokeCap.Round)
        }
        stroke(at(.29f, .52f), at(.44f, .67f), ((v - .4f) / .25f).coerceIn(0f, 1f))
        stroke(at(.44f, .67f), at(.72f, .36f), ((v - .65f) / .35f).coerceIn(0f, 1f))
    }
}
