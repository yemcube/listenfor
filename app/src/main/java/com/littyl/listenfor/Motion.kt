@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.littyl.listenfor

import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.HapticFeedbackConstants as H
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

object Motion {
    fun <T> quick() = spring<T>(.8f, 700f)

    fun <T> smooth() = spring<T>(.92f, 400f)

    fun <T> lively() = spring<T>(.58f, 420f)
}

val Reduced = staticCompositionLocalOf { false }

@Composable
fun MotionProvider(content: @Composable () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    fun reduced() =
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    var reduce by remember { mutableStateOf(reduced()) }
    DisposableEffect(resolver) {
        val observer =
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    reduce = reduced()
                }
            }
        resolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            observer,
        )
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    CompositionLocalProvider(Reduced provides reduce, content = content)
}

enum class Touch {
    Tap,
    On,
    Off,
    Confirm,
    Reject,
}

fun Touch.pattern(): Int =
    when (this) {
        Touch.Tap -> H.CLOCK_TICK
        Touch.On -> if (Build.VERSION.SDK_INT >= 34) H.TOGGLE_ON else H.CONTEXT_CLICK
        Touch.Off -> if (Build.VERSION.SDK_INT >= 34) H.TOGGLE_OFF else H.CONTEXT_CLICK
        Touch.Confirm -> if (Build.VERSION.SDK_INT >= 30) H.CONFIRM else H.VIRTUAL_KEY
        Touch.Reject -> if (Build.VERSION.SDK_INT >= 30) H.REJECT else H.LONG_PRESS
    }

private data class TitleScopes(val shared: SharedTransitionScope, val page: AnimatedVisibilityScope)

private val LocalTitles = staticCompositionLocalOf<TitleScopes?> { null }

fun Modifier.sharedTitle(key: String?): Modifier = composed {
    val scopes = LocalTitles.current
    if (scopes == null || key == null || Reduced.current) return@composed this
    with(scopes.shared) {
        this@composed.sharedBounds(
            rememberSharedContentState("title:$key"),
            scopes.page,
            boundsTransform = { _, _ -> Motion.smooth() },
            resizeMode = SharedTransitionScope.ResizeMode.ScaleToBounds(),
        )
    }
}

private class Entrance {
    private val born = android.os.SystemClock.uptimeMillis()
    private var count = 0

    fun next() = if (android.os.SystemClock.uptimeMillis() - born > 450) -1 else count++
}

private val LocalEntrance = staticCompositionLocalOf<Entrance?> { null }

fun Modifier.entrance(): Modifier = composed {
    val entrance = LocalEntrance.current
    val reduced = Reduced.current
    val position = remember(entrance, reduced) { if (reduced) -1 else entrance?.next() ?: -1 }
    if (position < 0) return@composed this
    val progress = remember { Animatable(0f) }
    LaunchedEffect(progress) {
        kotlinx.coroutines.delay(40L + 38L * position.coerceAtMost(8))
        progress.animateTo(1f, Motion.smooth())
    }
    graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 18.dp.toPx()
    }
}

// Observe down before a scroll container decides whether the gesture is a tap.
fun Modifier.pressFeedback(): Modifier = composed {
    var down by remember { mutableStateOf(false) }
    val reduced = Reduced.current
    val ink = p.fg.copy(alpha = .09f)
    val scale =
        animateFloatAsState(
            if (down && !reduced) .965f else 1f,
            if (reduced) snap() else Motion.quick(),
            label = "press",
        )
    pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                down = true
                try {
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Final)
                    } while (
                        event.changes.any { it.pressed } &&
                            event.changes.none {
                                it.isConsumed && it.position != it.previousPosition
                            }
                    )
                } finally {
                    down = false
                }
            }
        }
        .graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        }
        .drawWithContent {
            drawContent()
            if (down) drawRect(ink)
        }
}

fun Modifier.touch(kind: Touch = Touch.Tap, role: Role = Role.Button, click: () -> Unit): Modifier =
    composed {
        val interaction = remember { MutableInteractionSource() }
        val view = LocalView.current
        pressFeedback().clickable(
            interactionSource = interaction,
            indication = ripple(),
            role = role,
        ) {
            view.performHapticFeedback(kind.pattern())
            click()
        }
    }

@Composable
fun backGesture(enabled: Boolean, onBack: () -> Unit): Modifier {
    val progress = remember { Animatable(0f) }
    val reduced = Reduced.current
    val scope = rememberCoroutineScope()
    var edge by remember { mutableFloatStateOf(1f) }
    PredictiveBackHandler(enabled) { events ->
        try {
            events.collect { event ->
                edge = if (event.swipeEdge == 0) 1f else -1f
                if (!reduced) progress.snapTo(event.progress)
            }
            onBack()
            progress.snapTo(0f)
        } catch (cancelled: CancellationException) {
            scope.launch { progress.animateTo(0f, Motion.quick()) }
            throw cancelled
        }
    }
    return Modifier.graphicsLayer {
        scaleX = 1f - .06f * progress.value
        scaleY = scaleX
        translationX = edge * progress.value * 18.dp.toPx()
    }
}

@Composable
fun <T> MovingPage(
    value: T,
    depth: (T) -> Int,
    alert: (T) -> Boolean = { false },
    content: @Composable (T) -> Unit,
) {
    val reduced = Reduced.current
    val edge = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    SharedTransitionLayout {
        val shared = this
        AnimatedContent(
            value,
            transitionSpec = {
                if (reduced) EnterTransition.None togetherWith ExitTransition.None
                else {
                    val direction = if (depth(targetState) >= depth(initialState)) edge else -edge
                    val entrance =
                        if (alert(targetState))
                            scaleIn(Motion.lively(), .94f) +
                                slideInVertically(Motion.lively()) { it / 16 }
                        else slideInHorizontally(Motion.smooth()) { direction * it / 8 }
                    (entrance + fadeIn(tween(180))) togetherWith
                        (fadeOut(tween(110)) +
                            slideOutHorizontally(Motion.smooth()) { -direction * it / 16 })
                }
            },
            label = "screen",
        ) {
            CompositionLocalProvider(
                LocalTitles provides TitleScopes(shared, this),
                LocalEntrance provides remember { Entrance() },
            ) {
                content(it)
            }
        }
    }
}
