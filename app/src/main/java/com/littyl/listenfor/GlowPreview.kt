package com.littyl.listenfor

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

private const val LOOP_MS = 5_600f

/** The real light at the size of a card, over and over: three knocks, then the pill. */
@Composable
internal fun GlowPreview(modifier: Modifier) {
    val still = Reduced.current
    val density = LocalDensity.current.density
    val owner = LocalLifecycleOwner.current
    var light by remember { mutableStateOf<LightView?>(null) }
    var settled by remember { mutableStateOf(false) }
    val pill by animateFloatAsState(if (settled) 1f else 0f, tween(240), label = "preview pill")
    LaunchedEffect(light, still, owner) {
        val view = light ?: return@LaunchedEffect
        val frame = view.frame
        fun aim() {
            frame.pillX = view.width / 2f
            frame.pillY = 34 * density
            frame.pillHalfW = 118 * density
            frame.pillHalfH = 17 * density
        }
        if (still) {
            aim()
            frame.gather = 1f
            frame.halo = .75f
            frame.rim = .4f
            settled = true
            view.invalidate()
            return@LaunchedEffect
        }
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val start = withInfiniteAnimationFrameNanos { it }
            while (true) {
                val t = withInfiniteAnimationFrameNanos { ((it - start) / 1_000_000f) % LOOP_MS }
                val left = 1 - ease((t - LOOP_MS + 700) / 500f)
                val gather = ease((t - GATHER_MS) / GATHER_FOR_MS)
                val rise = ease(t / 450f)
                aim()
                frame.time = t / 1000f
                frame.gather = gather
                frame.bloom = rise * (1 - ease((t - GATHER_MS - 150) / 500f))
                frame.shape =
                    ease((t - GATHER_MS) / 220f) * (1 - ease((t - PILL_MS - 260) / 240f))
                frame.halo = .75f * gather * left
                frame.rim = rise * (1 - .62f * gather) * left
                repeat(3) { i ->
                    val at = FIRST_PULSE_MS + i * 270L
                    frame.ages[i] = if (t >= at) (t - at) / 1000f else -1f
                }
                settled = t >= PILL_MS && left > .5f
                view.invalidate()
            }
        }
    }
    Box(
        modifier.clip(corner).background(Color(0xFF05070B)).clearAndSetSemantics {
            contentDescription = "Preview of the light over a film"
        },
        contentAlignment = Alignment.TopCenter,
    ) {
        AndroidView(
            { context -> LightView(context).also { it.dress(Cobalt, false); light = it } },
            Modifier.fillMaxSize(),
        )
        Row(
            Modifier.padding(top = 14.dp)
                .size(236.dp, 40.dp)
                .graphicsLayer { alpha = pill }
                .background(Color(0xFF121722), CircleShape)
                .padding(start = 14.dp, end = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Label("Someone’s knocking", 13, Color.White, true)
            Box(
                Modifier.background(Color(0xFF89A6FF), CircleShape)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Label("Resume", 12, Color(0xFF101A36), true)
            }
        }
    }
}
