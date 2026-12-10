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

/** Where to resume. A saved step that no longer applies falls back to the one before it. */
internal fun resumeStep(saved: String?, steps: List<SetupStep>): SetupStep {
    val step = SetupStep.entries.firstOrNull { it.name == saved } ?: return SetupStep.Welcome
    return if (step in steps) step else stepBefore(step, steps) ?: SetupStep.Welcome
}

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
