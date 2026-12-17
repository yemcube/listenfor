package com.littyl.listenfor

import android.content.SharedPreferences

/**
 * First run is two screens: a welcome that asks for the microphone and notifications, then one
 * question about the door. Everything else the older setup asked for lives on Home and in Settings.
 */
enum class SetupStep {
    Welcome,
    Door,
}

internal fun stepBefore(step: SetupStep): SetupStep? = SetupStep.entries.getOrNull(step.ordinal - 1)

/**
 * Things the owner left for later. The names are the ones the longer setup stored under
 * [SETUP_SKIPPED], so a phone that already finished it keeps its reminders.
 */
enum class Later {
    Teach,
    FullScreen,
    Battery,
}

/**
 * The step names the longer setup saved. Anyone who was on one of these has seen the welcome, so
 * they continue at the question once the microphone is allowed.
 */
private val PAST_THE_WELCOME =
    setOf(
        "Microphone",
        "Notifications",
        "Headphones",
        "Spot",
        "Teach",
        "Alerts",
        "Glow",
        "FullScreen",
        "Battery",
        "TryIt",
        "Done",
    )

/** Where to resume. Anything unknown, and the old welcome pages, start again from the welcome. */
internal fun resumeStep(saved: String?, micAllowed: Boolean): SetupStep =
    when {
        saved == SetupStep.Door.name -> SetupStep.Door
        saved in PAST_THE_WELCOME && micAllowed -> SetupStep.Door
        else -> SetupStep.Welcome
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

/** Said the same way in setup and Settings. Keep these true to what the app really stores. */
internal const val OFFLINE_TITLE = "Works completely offline"
internal const val OFFLINE_LINE =
    "No internet access. Sound is checked on your phone and stays there unless you share it."
internal const val KEPT_TITLE = "Recordings stay on your phone"
internal const val KEPT_LINE = "Short clips are saved only when you ask or answer. Delete them any time."

/** Saved while setup is open, so a restart resumes where it was. Removed once setup is done. */
internal const val SETUP_STEP = "setup-step"

/** What the owner left for later. The key keeps its old name so earlier phones carry on. */
internal const val SETUP_SKIPPED = "setup-skipped"

/** Set when the shorter setup finished. Only these phones are offered Try it and the glow on Home. */
internal const val SETUP_V2 = "setup-v2"

/** Set once Try it heard a knock. */
internal const val TRIED = "tried-it"

internal fun SharedPreferences.leftForLater(): Set<Later> {
    val names = getStringSet(SETUP_SKIPPED, emptySet()).orEmpty()
    return Later.entries.filter { it.name in names }.toSet()
}

internal fun SharedPreferences.leave(item: Later, left: Boolean) {
    // Names this version doesn't know are kept as they are.
    val names = getStringSet(SETUP_SKIPPED, emptySet()).orEmpty().toMutableSet()
    if (left) names.add(item.name) else names.remove(item.name)
    edit().putStringSet(SETUP_SKIPPED, names).apply()
}

/** A phone that finished the older setup was never offered these, so it isn't now. */
internal fun tryItOffered(shortSetup: Boolean, tried: Boolean) = shortSetup && !tried

/** The glow is offered until the owner has chosen either way. */
internal fun glowOffered(shortSetup: Boolean, chosen: Boolean) = shortSetup && !chosen

/**
 * How far up to move the art so the door stays in view on a plate shorter than the drawing. Rounding
 * can leave `height - 199 * down` a hair above zero, so the lower bound is held at zero or below.
 */
internal fun doorShift(height: Float, down: Float) =
    (height / 2 - 115 * down).coerceIn(minOf(height - 199 * down, 0f), 0f)
