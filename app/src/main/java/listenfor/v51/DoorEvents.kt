package listenfor.v51

internal enum class Tier { HeadsUp, Alert }

/** Impacts of a taught knock pair up when no more than this many 10 ms hops apart. */
internal const val PAIR_HOPS = 300

/** A lone impact has to be this much stronger than a pair before it is worth a tick. */
internal const val LONE = 1.25

/** After a full alert the visit lasts until this long passes with no crossing. */
private const val VISIT_QUIET = 15 * 16000L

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

internal class DoorEvents(windowSeconds: Int) {
    private val window = windowSeconds * 16000L
    private var last = -32000L
    private var pending: Long? = null
    private var full = false

    fun cross(end: Long, hard: Boolean): Tier? {
        val quiet = end - last
        val fresh = quiet >= 32000L
        last = end
        // One full alert a visit: knocking that carries on says nothing new.
        if (full && quiet < VISIT_QUIET) return null
        full = false
        if (hard || (fresh && pending?.let { end - it <= window } == true)) {
            full = true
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

