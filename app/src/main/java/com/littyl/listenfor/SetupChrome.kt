package com.littyl.listenfor

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

private val tile = RoundedCornerShape(12.dp)

/**
 * The app's one icon tile: the same lit cobalt and corner as the setup pictures. Not `on` is the
 * quiet version, for something that is off or not its turn yet.
 */
@Composable
internal fun FactIcon(icon: Int, on: Boolean = true) {
    Box(
        Modifier.size(40.dp)
            .then(
                if (on) Modifier.background(discBrush(), tile)
                else Modifier.background(p.panel, tile).border(1.dp, p.line.copy(alpha = .5f), tile)
            ),
        contentAlignment = Alignment.Center,
    ) {
        Glyph(icon, if (on) p.ink else p.accent, 22)
    }
}

/** A way into another screen: tile, name, chevron. */
@Composable
internal fun TileCard(title: String, icon: Int, click: () -> Unit) {
    Row(
        Modifier.entrance()
            .fillMaxWidth()
            .clip(corner)
            .background(p.panel)
            .border(1.dp, p.line, corner)
            .touch(click = click)
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FactIcon(icon)
        Label(title, 17, bold = true, mod = Modifier.weight(1f))
        Glyph(R.drawable.ic_chev, p.muted, 16)
    }
}

internal data class TrailStep(val icon: Int, val text: String)

/** The picture that goes with one of a maker's battery steps. */
internal fun guideIcon(step: String) =
    when {
        "Open settings" in step -> R.drawable.ic_settings
        step.startsWith("Choose") || "urn on" in step -> R.drawable.ic_check
        "attery" in step -> R.drawable.ic_battery
        else -> R.drawable.ic_arrow
    }

/**
 * Steps in order: numbered nodes on one thin cobalt line, each with its small picture. `active`
 * lights one of them; with `follow` the others step back until their turn. Nothing changes size.
 */
@Composable
internal fun StepTrail(steps: List<TrailStep>, active: Int = -1, follow: Boolean = false) {
    // Grows with the text size, so large fonts aren't clipped.
    val across = with(LocalDensity.current) { 32.sp.toDp() }.coerceAtLeast(32.dp)
    val rail = p.accent.copy(alpha = .45f)
    Column(Modifier.fillMaxWidth()) {
        steps.forEachIndexed { i, step ->
            val on = active == i
            Row(
                Modifier.entrance()
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {}
                    .drawBehind {
                        val x = across.toPx() / 2
                        val clear = x + 3.dp.toPx()
                        val middle = size.height / 2
                        fun line(from: Float, to: Float) =
                            drawLine(rail, Offset(x, from), Offset(x, to), 2.dp.toPx())
                        if (i > 0) line(0f, middle - clear)
                        if (i < steps.lastIndex) line(middle + clear, size.height)
                    }
                    .heightIn(min = 56.dp)
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(across)
                        .background(if (on) p.accent else Color.Transparent, CircleShape)
                        .border(2.dp, p.accent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Label("${i + 1}", 14, if (on) p.ink else p.accent, true)
                }
                Label(step.text, 16, if (on || !follow) p.fg else p.muted, mod = Modifier.weight(1f))
                FactIcon(step.icon, on)
            }
        }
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
