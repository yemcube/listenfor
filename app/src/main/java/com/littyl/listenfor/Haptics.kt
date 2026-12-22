package com.littyl.listenfor

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
import android.view.HapticFeedbackConstants as H
import android.view.View

/** Every haptic the app can play, by the moment it belongs to. See docs/haptics.md. */
enum class Haptic {
    Press,
    ToggleOn,
    ToggleOff,
    Confirm,
    Reject,
    ListenOn,
    ListenOff,
    Captured,
    Accepted,
    Success,
    Error,
    Knock,
    MaybeTick,
    Flourish,
}

/** One composition primitive: its kind, strength and the pause before it. */
internal data class Beat(val primitive: Int, val scale: Float, val delayMs: Int = 0)

/** Fallback waveform. Amplitude 0 is a pause. */
internal data class Wave(val timings: LongArray, val amplitudes: IntArray)

// Primitive ids, spelled out so the table loads on API 26. Same values as VibrationEffect.Composition.
internal object Primitive {
    const val CLICK = 1
    const val THUD = 2
    const val SPIN = 3
    const val QUICK_RISE = 4
    const val SLOW_RISE = 5
    const val QUICK_FALL = 6
    const val TICK = 7
    const val LOW_TICK = 8
}

/** The knock-knock the notification channels use for a door alert. Off, on, off, on… in ms. */
internal val knockPattern = longArrayOf(0, 45, 90, 45, 260, 45, 90, 45)
internal val strongKnockPattern =
    longArrayOf(0, 180, 110, 180, 360, 180, 110, 180, 600, 180, 110, 180, 360, 180, 110, 180)

internal fun beats(haptic: Haptic): List<Beat> =
    with(Primitive) {
        when (haptic) {
            Haptic.ListenOn -> listOf(Beat(QUICK_RISE, .7f), Beat(CLICK, 1f, 40))
            Haptic.ListenOff -> listOf(Beat(QUICK_FALL, .6f), Beat(LOW_TICK, .8f, 40))
            Haptic.Captured -> listOf(Beat(TICK, .8f), Beat(TICK, 1f, 70))
            Haptic.Accepted -> listOf(Beat(QUICK_RISE, .5f), Beat(CLICK, .8f, 30))
            Haptic.Success ->
                listOf(Beat(QUICK_RISE, .6f), Beat(CLICK, 1f, 60), Beat(TICK, .6f, 110))
            Haptic.Error -> listOf(Beat(THUD, .8f), Beat(THUD, .6f, 90))
            Haptic.Knock ->
                listOf(
                    Beat(CLICK, 1f),
                    Beat(CLICK, .8f, 110),
                    Beat(CLICK, 1f, 260),
                    Beat(CLICK, .8f, 110),
                )
            Haptic.MaybeTick -> listOf(Beat(LOW_TICK, .8f), Beat(LOW_TICK, .5f, 120))
            Haptic.Flourish ->
                listOf(
                    Beat(SLOW_RISE, .7f),
                    Beat(SPIN, .6f, 40),
                    Beat(CLICK, 1f, 80),
                    Beat(TICK, .6f, 90),
                )
            else -> emptyList()
        }
    }

internal fun wave(haptic: Haptic): Wave? =
    when (haptic) {
        Haptic.ListenOn -> Wave(longArrayOf(0, 20, 20, 30), intArrayOf(0, 60, 0, 180))
        Haptic.ListenOff -> Wave(longArrayOf(0, 30, 30, 15), intArrayOf(0, 140, 0, 60))
        Haptic.Captured -> Wave(longArrayOf(0, 12, 60, 18), intArrayOf(0, 120, 0, 180))
        Haptic.Accepted -> Wave(longArrayOf(0, 15, 25, 24), intArrayOf(0, 80, 0, 170))
        Haptic.Success -> Wave(longArrayOf(0, 18, 50, 30, 100, 12), intArrayOf(0, 90, 0, 220, 0, 100))
        Haptic.Error -> Wave(longArrayOf(0, 45, 80, 45), intArrayOf(0, 200, 0, 150))
        Haptic.Knock ->
            Wave(
                longArrayOf(0, 35, 100, 30, 240, 35, 100, 30),
                intArrayOf(0, 255, 0, 190, 0, 255, 0, 190),
            )
        Haptic.MaybeTick -> Wave(longArrayOf(0, 14, 110, 12), intArrayOf(0, 90, 0, 60))
        Haptic.Flourish ->
            Wave(
                longArrayOf(0, 40, 20, 40, 20, 40, 70, 30, 90, 14),
                intArrayOf(0, 40, 0, 90, 0, 150, 0, 255, 0, 110),
            )
        else -> null
    }

/** The system's own constant, for plain interface feedback. */
internal fun viewConstant(haptic: Haptic): Int? =
    when (haptic) {
        Haptic.Press -> H.CLOCK_TICK
        Haptic.ToggleOn -> if (Build.VERSION.SDK_INT >= 34) H.TOGGLE_ON else H.CONTEXT_CLICK
        Haptic.ToggleOff -> if (Build.VERSION.SDK_INT >= 34) H.TOGGLE_OFF else H.CONTEXT_CLICK
        Haptic.Confirm -> if (Build.VERSION.SDK_INT >= 30) H.CONFIRM else H.VIRTUAL_KEY
        Haptic.Reject -> if (Build.VERSION.SDK_INT >= 30) H.REJECT else H.LONG_PRESS
        else -> null
    }

object Haptics {
    private const val TAG = "ListenForHaptics"

    /**
     * Sensor time (elapsedRealtimeNanos) of our own light tick. The motion gate ignores it, so the
     * tick for a first knock can't make the detector discard the second one as "phone was handled".
     */
    @Volatile internal var shakingFrom = 0L
    @Volatile internal var shakingUntil = 0L

    /** The tick for one knock being heard, while the microphone is listening. */
    fun impact(view: View) {
        shakingFrom = android.os.SystemClock.elapsedRealtimeNanos()
        shakingUntil = shakingFrom + 120_000_000L
        play(view, Haptic.Press)
    }

    fun enabled(context: Context) = context.engine.preferences.getBoolean("haptics", true)

    fun setEnabled(context: Context, value: Boolean) {
        context.engine.preferences.edit().putBoolean("haptics", value).apply()
    }

    /** Feedback for something the user just did or is looking at. */
    fun play(view: View, haptic: Haptic) {
        if (!enabled(view.context)) return log(haptic, "off in app")
        val constant = viewConstant(haptic)
        if (constant != null) {
            val done = view.performHapticFeedback(constant)
            return log(haptic, if (done) "view constant $constant" else "view constant refused")
        }
        vibrate(view.context.applicationContext, haptic, alert = false)
    }

    /** Feedback that has to reach the user with the app in the background. */
    fun alert(context: Context, haptic: Haptic) {
        if (!enabled(context)) return log(haptic, "off in app")
        vibrate(context.applicationContext, haptic, alert = true)
    }

    /** One tap for each impact of a visit, in the visit's own rhythm, as the glow replays it. */
    fun rhythm(context: Context, offsets: LongArray) {
        // This is the alert's own buzz, not touch feedback, so the in-app switch does not apply.
        val vibrator = vibrator(context)
        if (vibrator == null || !vibrator.hasVibrator()) return log(Haptic.Knock, "no vibrator")
        val timings = mutableListOf<Long>()
        val strengths = mutableListOf<Int>()
        var end = 0L
        for (at in offsets) {
            timings += (at - end).coerceAtLeast(0)
            strengths += 0
            timings += TAP_MS
            strengths += 255
            end = maxOf(at, end) + TAP_MS
        }
        // Our own buzz must not make the detector think the phone was picked up.
        shakingFrom = android.os.SystemClock.elapsedRealtimeNanos()
        shakingUntil = shakingFrom + (end + 120) * 1_000_000L
        val effect =
            if (vibrator.hasAmplitudeControl())
                VibrationEffect.createWaveform(timings.toLongArray(), strengths.toIntArray(), -1)
            else VibrationEffect.createWaveform(timings.toLongArray(), -1)
        play(vibrator, effect, alert = true)
        log(Haptic.Knock, "rhythm ${offsets.joinToString(",")}")
    }

    private const val TAP_MS = 38L

    private fun vibrator(context: Context): Vibrator? =
        if (Build.VERSION.SDK_INT >= 31)
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else context.getSystemService(Vibrator::class.java)

    private fun vibrate(context: Context, haptic: Haptic, alert: Boolean) {
        val vibrator = vibrator(context)
        if (vibrator == null || !vibrator.hasVibrator()) return log(haptic, "no vibrator")
        // Android 13 applies the touch setting to USAGE_TOUCH itself; older versions need the check.
        if (
            !alert &&
                Build.VERSION.SDK_INT < 33 &&
                Settings.System.getInt(
                    context.contentResolver,
                    Settings.System.HAPTIC_FEEDBACK_ENABLED,
                    1,
                ) == 0
        )
            return log(haptic, "off in system")
        val beats = beats(haptic)
        var route = "composition"
        var effect: VibrationEffect? = null
        if (
            Build.VERSION.SDK_INT >= 30 &&
                beats.isNotEmpty() &&
                (Build.VERSION.SDK_INT >= 31 ||
                    beats.none { it.primitive in setOf(Primitive.THUD, Primitive.SPIN, Primitive.LOW_TICK) }) &&
                vibrator.areAllPrimitivesSupported(
                    *beats.map { it.primitive }.distinct().toIntArray()
                )
        ) {
            val composition = VibrationEffect.startComposition()
            beats.forEach { composition.addPrimitive(it.primitive, it.scale, it.delayMs) }
            effect = composition.compose()
        }
        if (effect == null) {
            val wave = wave(haptic) ?: return log(haptic, "no pattern")
            route = "waveform"
            effect =
                if (vibrator.hasAmplitudeControl())
                    VibrationEffect.createWaveform(wave.timings, wave.amplitudes, -1)
                else VibrationEffect.createWaveform(wave.timings, -1)
        }
        play(vibrator, effect, alert)
        log(haptic, route)
    }

    private fun play(vibrator: Vibrator, effect: VibrationEffect, alert: Boolean) {
        if (Build.VERSION.SDK_INT >= 33)
            vibrator.vibrate(
                effect,
                VibrationAttributes.createForUsage(
                    if (alert) VibrationAttributes.USAGE_NOTIFICATION
                    else VibrationAttributes.USAGE_TOUCH
                ),
            )
        else
            @Suppress("DEPRECATION")
            vibrator.vibrate(
                effect,
                AudioAttributes.Builder()
                    .setUsage(
                        if (alert) AudioAttributes.USAGE_NOTIFICATION
                        else AudioAttributes.USAGE_ASSISTANCE_SONIFICATION
                    )
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
    }

    private fun log(haptic: Haptic, route: String) {
        if (BuildConfig.DEBUG) Log.d(TAG, "$haptic: $route")
    }
}
