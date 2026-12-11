package com.littyl.listenfor

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.flow.Flow

/**
 * A very thin line under the headline. While listening it ripples with the room and lifts for a
 * knock; otherwise it lies flat and grey. With reduce motion it never moves. It redraws only its own
 * layer.
 */
@Composable
internal fun ListeningWave(live: Boolean, level: Flow<Float>, knocks: Int) {
    val still = Reduced.current
    val moving = live && !still
    val room = if (moving) rememberLevel(level, 0f) else null
    val phase = ambient(moving, 2400)
    val breath = ambient(moving, 4800)
    val lift = remember { Animatable(0f) }
    val before = remember { knocks }
    LaunchedEffect(knocks) {
        if (knocks != before && moving) {
            lift.snapTo(1f)
            lift.animateTo(0f, tween(800))
        }
    }
    val settle by
        animateFloatAsState(
            if (moving) 1f else 0f,
            if (still) snap() else tween(600),
            label = "wave settle",
        )
    val colour by
        animateColorAsState(
            if (live) p.accent else p.muted.copy(alpha = .45f),
            if (still) snap() else tween(600),
            label = "wave colour",
        )
    val path = remember { Path() }
    // Pulled up so it sits just under the words, like a drawn underline.
    Canvas(
        Modifier.fillMaxWidth()
            .height(12.dp)
            .offset(y = (-4).dp)
            .graphicsLayer()
            .clearAndSetSemantics {}
    ) {
        val idle = .9f + .5f * sin(breath.value * 2 * PI).toFloat()
        val loud = room?.value?.coerceIn(0f, 1f) ?: 0f
        val height = settle * minOf(idle + 3.2f * loud + 3f * lift.value, 5f) * 1.dp.toPx()
        val wave = 30.dp.toPx()
        val step = 2.dp.toPx()
        val mid = size.height / 2
        path.rewind()
        path.moveTo(0f, mid)
        var x = step
        while (x < size.width) {
            // Pinned at both ends, so it reads as one drawn stroke.
            val taper = sin(PI * x / size.width).toFloat()
            val turn = 2 * PI * (x / wave - phase.value)
            path.lineTo(x, mid + height * taper * sin(turn).toFloat())
            x += step
        }
        path.lineTo(size.width, mid)
        val line = Stroke(1.25.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(path, colour, style = line)
    }
}
