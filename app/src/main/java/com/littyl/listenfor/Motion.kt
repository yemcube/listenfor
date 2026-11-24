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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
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

fun Modifier.touch(kind: Touch = Touch.Tap, role: Role = Role.Button, click: () -> Unit): Modifier =
    composed {
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        val view = LocalView.current
        val scale =
            animateFloatAsState(
                if (pressed && !Reduced.current) .965f else 1f,
                Motion.quick(),
                label = "press",
            )
        graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .clickable(interactionSource = interaction, indication = ripple(), role = role) {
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
        content(it)
    }
}
