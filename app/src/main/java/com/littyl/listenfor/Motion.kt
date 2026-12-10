@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.littyl.listenfor

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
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
import androidx.compose.ui.platform.InfiniteAnimationPolicy
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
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
    ListenOn,
    ListenOff,
}

val Touch.haptic: Haptic
    get() =
        when (this) {
            Touch.Tap -> Haptic.Press
            Touch.On -> Haptic.ToggleOn
            Touch.Off -> Haptic.ToggleOff
            Touch.Confirm -> Haptic.Confirm
            Touch.Reject -> Haptic.Reject
            Touch.ListenOn -> Haptic.ListenOn
            Touch.ListenOff -> Haptic.ListenOff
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

/**
 * The one picture frame carried from step to step: its bounds morph while the pictures cross-fade,
 * so only the words slide past.
 */
fun Modifier.sharedHero(): Modifier = composed {
    val scopes = LocalTitles.current
    if (scopes == null || Reduced.current) return@composed this
    with(scopes.shared) {
        this@composed.sharedBounds(
            rememberSharedContentState("setup-hero"),
            scopes.page,
            enter = fadeIn(tween(260)),
            exit = fadeOut(tween(180)),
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
            Haptics.play(view, kind.haptic)
            click()
        }
    }

/**
 * Page transitions with predictive back. While the back gesture is held, the transition to
 * `previous` is scrubbed under the finger; letting go finishes it, cancelling springs back.
 */
@Composable
fun <T> MovingPage(
    value: T,
    depth: (T) -> Int,
    alert: (T) -> Boolean = { false },
    previous: T? = null,
    onBack: (() -> Unit)? = null,
    /** Steps of one flow: both pages move together along x, as one strip. */
    axis: Boolean = false,
    content: @Composable (T) -> Unit,
) {
    val reduced = Reduced.current
    val edge = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val state = remember { SeekableTransitionState(value) }
    val scope = rememberCoroutineScope()
    val current by rememberUpdatedState(value)
    val under by rememberUpdatedState(previous)
    val back by rememberUpdatedState(onBack)
    // Bumped after a committed gesture, so a back that stays on the same page still settles.
    var settled by remember { mutableIntStateOf(0) }
    PredictiveBackHandler(onBack != null) { events ->
        try {
            events.collect { event ->
                val to = under
                if (!reduced && to != null && to != current) state.seekTo(event.progress, to)
            }
            back?.invoke()
            settled++
        } catch (cancelled: CancellationException) {
            scope.launch { state.animateTo(current) }
            throw cancelled
        }
    }
    LaunchedEffect(value, settled, reduced) {
        if (reduced) state.snapTo(value) else state.animateTo(value)
    }
    val transition = rememberTransition(state, label = "screen")
    SharedTransitionLayout {
        val shared = this
        transition.AnimatedContent(
            transitionSpec = {
                if (reduced) EnterTransition.None togetherWith ExitTransition.None
                else if (axis) {
                    // Shared axis: the same short travel for both, fading through the middle.
                    val way = if (depth(targetState) < depth(initialState)) -edge else edge
                    (slideInHorizontally(Motion.smooth()) { way * it / 5 } +
                        fadeIn(tween(220, delayMillis = 70))) togetherWith
                        (slideOutHorizontally(Motion.smooth()) { -way * it / 5 } +
                            fadeOut(tween(100)))
                } else if (depth(targetState) < depth(initialState)) {
                    // Going back: the page underneath comes forward as this one leaves.
                    ((slideInHorizontally(Motion.smooth()) { -edge * it / 4 } +
                            scaleIn(Motion.smooth(), .94f) +
                            fadeIn(tween(220), .3f)) togetherWith
                            (slideOutHorizontally(Motion.smooth()) { edge * it }))
                        .apply { targetContentZIndex = -1f }
                } else {
                    val entrance =
                        if (alert(targetState))
                            scaleIn(Motion.lively(), .94f) +
                                slideInVertically(Motion.lively()) { it / 16 }
                        else slideInHorizontally(Motion.smooth()) { edge * it / 8 }
                    (entrance + fadeIn(tween(180))) togetherWith
                        (fadeOut(tween(180)) +
                            scaleOut(Motion.smooth(), .96f) +
                            slideOutHorizontally(Motion.smooth()) { -edge * it / 16 })
                }
            }
        ) { page ->
            // A page coming back is already familiar, so it doesn't cascade in again.
            val returning = remember { depth(page) < depth(state.currentState) }
            CompositionLocalProvider(
                LocalTitles provides TitleScopes(shared, this),
                LocalEntrance provides remember { if (returning) null else Entrance() },
            ) {
                content(page)
            }
        }
    }
}

/** Ambient motion ticks this often. Slow breathing and a level meter need no more. */
private const val BEAT_MS = 50L

/** Run [tick] on the shared beat, so separate ambient things redraw in the same frame. */
private suspend fun everyBeat(tick: () -> Unit) {
    suspend fun run(): Nothing {
        while (true) {
            tick()
            delay(BEAT_MS - SystemClock.uptimeMillis() % BEAT_MS)
        }
    }
    // Tests cancel endless animations through this policy; honour it like Compose's own do.
    currentCoroutineContext()[InfiniteAnimationPolicy]?.onInfiniteOperation { run() } ?: run()
}

/** A 0 to 1 phase for slow, endless motion. Still when not visible or with animations removed. */
@Composable
internal fun ambient(moving: Boolean, period: Int): State<Float> {
    val phase = remember { mutableFloatStateOf(0f) }
    val owner = LocalLifecycleOwner.current
    val on = moving && !Reduced.current
    LaunchedEffect(on, owner) {
        if (!on) phase.floatValue = 0f
        else
            owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                everyBeat { phase.floatValue = SystemClock.uptimeMillis() % period / period.toFloat() }
            }
    }
    return phase
}

/** The room level for a meter, read on the beat and passed on only when it visibly changes. */
@Composable
internal fun rememberLevel(level: Flow<Float>, start: Float): State<Float> {
    val shown = remember { mutableFloatStateOf((level as? StateFlow<Float>)?.value ?: start) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(level, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var latest = shown.floatValue
            val live = level as? StateFlow<Float>
            if (live == null) launch { level.collect { latest = it } }
            everyBeat { shown.floatValue = ((live?.value ?: latest) * 48).roundToInt() / 48f }
        }
    }
    return shown
}
