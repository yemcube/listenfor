package com.littyl.listenfor

import android.content.SharedPreferences

/** First-run steps, in order. One idea per screen. */
enum class SetupStep {
    Welcome,
    How,
    Microphone,
    Notifications,
    Headphones,
    Spot,
    Teach,
    Alerts,
    /** Optional: the light over other apps. */
    Glow,
    FullScreen,
    Battery,
    TryIt,
    Done,
}

/** Full-screen access only matters for strong alerts, and only Android 14+ can take it away. */
internal fun setupSteps(strong: Boolean, sdk: Int): List<SetupStep> =
    SetupStep.entries.filter { it != SetupStep.FullScreen || (strong && sdk >= 34) }

internal fun stepAfter(step: SetupStep, steps: List<SetupStep>): SetupStep =
    steps.firstOrNull { it.ordinal > step.ordinal } ?: SetupStep.Done

internal fun stepBefore(step: SetupStep, steps: List<SetupStep>): SetupStep? =
    steps.lastOrNull { it.ordinal < step.ordinal }

/**
 * "3 of 10". Welcome isn't counted, and the total is the number of steps this run has, so it only
 * changes when the user adds the full-screen step by turning Strong alerts on.
 */
internal fun progressOf(step: SetupStep, steps: List<SetupStep>): Pair<Int, Int> {
    val shown = steps.filter { it != SetupStep.Welcome }
    return (shown.indexOf(step) + 1).coerceAtLeast(1) to shown.size
}

/**
 * Picks single knocks out of the room level, for the two dots on Try it. A knock is a sharp jump up
 * from the packet before; the ring-out of the last one only falls, so it never counts again. It only
 * drives the picture; the detector decides what was a knock.
 */
internal class Impacts(
    private val rise: Float = .18f,
    private val jump: Float = .12f,
    private val gapMs: Long = 150,
) {
    private var before = 0f
    private var last = Long.MIN_VALUE / 2

    fun heard(aboveFloor: Float, nowMs: Long): Boolean {
        val sharp = aboveFloor > rise && aboveFloor - before > jump && nowMs - last >= gapMs
        before = aboveFloor
        if (sharp) last = nowMs
        return sharp
    }
}

/** Where to resume. A saved step that no longer applies falls back to the one before it. */
internal fun resumeStep(saved: String?, steps: List<SetupStep>): SetupStep {
    val step = SetupStep.entries.firstOrNull { it.name == saved } ?: return SetupStep.Welcome
    return if (step in steps) step else stepBefore(step, steps) ?: SetupStep.Welcome
}

/** Said the same way in setup and Settings. Keep these true to what the app really stores. */
internal const val OFFLINE_TITLE = "Works completely offline"
internal const val OFFLINE_LINE =
    "No internet access. Sound is checked on your phone and stays there unless you share it."
internal const val KEPT_TITLE = "Recordings stay on your phone"
internal const val KEPT_LINE = "Short clips are saved only when you ask or answer. Delete them any time."

internal const val SETUP_STEP = "setup-step"
internal const val SETUP_SKIPPED = "setup-skipped"

internal fun SharedPreferences.skippedSteps(): Set<SetupStep> {
    val names = getStringSet(SETUP_SKIPPED, emptySet()).orEmpty()
    return SetupStep.entries.filter { it.name in names }.toSet()
}

internal fun SharedPreferences.markStep(step: SetupStep, skipped: Boolean) {
    val names = getStringSet(SETUP_SKIPPED, emptySet()).orEmpty().toMutableSet()
    if (skipped) names.add(step.name) else names.remove(step.name)
    edit().putStringSet(SETUP_SKIPPED, names).apply()
}

/**
 * How far up to move the art so the door stays in view on a plate shorter than the drawing. Rounding
 * can leave `height - 199 * down` a hair above zero, so the lower bound is held at zero or below.
 */
internal fun doorShift(height: Float, down: Float) =
    (height / 2 - 115 * down).coerceIn(minOf(height - 199 * down, 0f), 0f)
