package listenfor.v51

internal enum class Tier { HeadsUp, Alert }

/** Impacts of a taught knock pair up when no more than this many 10 ms hops apart. */
internal const val PAIR_HOPS = 300

/** A lone impact has to be this much stronger than a pair before it is worth a tick. */
internal const val LONE = 1.25

/** A knock visit that has alerted ends after this long without a knock, */
private const val VISIT_QUIET = 15 * 16000L

/** or this long after its alert, so constant noise cannot hide the next caller. */
private const val VISIT_MAX = 30 * 16000L

/**
 * What one hop of one route is worth: 0 nothing, 1 a tick, 2 the full alert. On a route that
 * [pairs] impacts, a matching pair is already the whole visit, and a lone impact only ticks.
 */
internal fun severity(
    score: Double,
    single: Double,
    soft: Double,
    hard: Double,
    pairs: Boolean,
    low: Boolean,
): Int =
    when {
        pairs && score >= (if (low) soft else hard) -> 2
        !pairs && score >= hard -> 2
        !pairs && low && score >= soft -> 1
        pairs && low && single >= LONE * hard -> 1
        else -> 0
    }

/**
 * Turns crossings into ticks and alerts. A knock visit gets one full alert, until 15 s pass with no
 * knock or 30 s pass since that alert. A [bell] is its own news and is never hidden by knocking.
 */
internal class DoorEvents(windowSeconds: Int) {
    private val window = windowSeconds * 16000L
    private var lastKnock = -VISIT_QUIET
    private var lastBell = -32000L
    private var pending: Long? = null
    private var knocked: Long? = null
    private var rang = false

    fun cross(end: Long, hard: Boolean, bell: Boolean = false): Tier? {
        val quiet = end - if (bell) lastBell else lastKnock
        val fresh = end - maxOf(lastKnock, lastBell) >= 32000L
        if (bell) {
            lastBell = end
            if (quiet >= 32000L) rang = false
            if (rang) return null
        } else {
            lastKnock = end
            if (knocked?.let { quiet < VISIT_QUIET && end - it < VISIT_MAX } == true) return null
            knocked = null
            // The strikes of a ring that has just alerted are not a knock as well.
            if (rang && end - lastBell < 32000L) return null
        }
        if (hard || (fresh && pending?.let { end - it <= window } == true)) {
            if (bell) rang = true else knocked = end
            pending = null
            return Tier.Alert
        }
        if (fresh) {
            pending = end
            return Tier.HeadsUp
        }
        return null
    }
}
