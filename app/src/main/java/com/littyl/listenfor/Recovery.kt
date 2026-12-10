package com.littyl.listenfor

import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.min
import kotlinx.coroutines.delay

/** Retry schedule for a capture that failed while the owner still wants it. */
internal class Backoff(
    private val steps: LongArray =
        longArrayOf(250, 500, 1_000, 2_000, 4_000, 8_000, 15_000, 30_000),
    private val healthyMs: Long = 30_000,
) {
    var attempt = 0
        private set

    /** [ranMs] is how long the failed capture lasted. A healthy run restarts the schedule. */
    fun next(ranMs: Long): Long {
        if (ranMs >= healthyMs) attempt = 0
        return steps[min(attempt++, steps.lastIndex)]
    }
}

private const val TAKEN_AFTER_ATTEMPTS = 5

internal fun pauseFor(fault: CaptureFault, attempt: Int): Pause =
    when {
        fault == CaptureFault.Call -> Pause.Call
        fault == CaptureFault.Silenced -> Pause.MicTaken
        // Several failed opens in a row almost always mean another app owns the input.
        fault == CaptureFault.CannotOpen && attempt >= TAKEN_AFTER_ATTEMPTS -> Pause.MicTaken
        else -> Pause.Reconnecting
    }

/**
 * Runs [capture] until it returns, retrying every failure the phone can recover from by itself.
 * Returns the failure only the owner can fix, or null when the session ended normally.
 */
internal suspend fun superviseCapture(
    wanted: () -> Boolean,
    clock: () -> Long,
    capture: suspend () -> Unit,
    inCall: () -> Boolean,
    paused: (Pause, CaptureFault, Exception) -> Unit,
    wait: suspend (Long) -> Unit = { delay(it) },
    backoff: Backoff = Backoff(),
): CaptureException? {
    while (wanted()) {
        val began = clock()
        try {
            capture()
            return null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!wanted()) return null
            val fault = (e as? CaptureException)?.fault ?: CaptureFault.Other
            if (fault == CaptureFault.Permission) return e as CaptureException
            val pause = backoff.next(clock() - began)
            paused(pauseFor(fault, backoff.attempt), fault, e)
            wait(pause)
            // A call lasts as long as it lasts; do not spend retries on it.
            while (wanted() && inCall()) wait(1_000)
        }
    }
    return null
}
