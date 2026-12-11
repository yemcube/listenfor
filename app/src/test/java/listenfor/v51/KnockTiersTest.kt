package listenfor.v51

import org.junit.Assert.assertEquals
import org.junit.Test

/** Fake impacts of one taught knock through the pairing and the two tiers. */
class KnockTiersTest {
    private val soft = .58
    private val hard = .6

    // Every impact has the same resonance, so a pair scores the weaker impact's value.
    private val shape = DoubleArray(262).also { it[128] = 1.0 }

    /** (seconds, tier) for impacts at [at] seconds, all scoring [value] on their own. */
    private fun hear(vararg at: Double, value: Double = .8, low: Boolean = true): List<Pair<Double, Tier>> {
        val pairing = Pairing()
        val events = DoorEvents(60)
        return at.toList().mapNotNull { seconds ->
            val hop = Math.round(seconds * 100)
            val pair = pairing.add(hop, value, shape)
            val level = severity(pair, value, soft, hard, true, low)
            if (level == 0) null
            else events.cross(512 + 160 * hop, level == 2)?.let { seconds to it }
        }
    }

    @Test
    fun singleIsATick() = assertEquals(listOf(1.0 to Tier.HeadsUp), hear(1.0))

    @Test
    fun aBurstOfAnyLengthStopsTheFilmWithinItsFirstBurst() {
        val expected = listOf(1.0 to Tier.HeadsUp, 1.25 to Tier.Alert)
        assertEquals(expected, hear(1.0, 1.25))
        assertEquals(expected, hear(1.0, 1.25, 1.5))
        assertEquals(expected, hear(1.0, 1.25, 1.5, 1.75, 2.0))
    }

    @Test
    fun slowKnocksPairAndAlertOnce() =
        assertEquals(
            listOf(1.0 to Tier.HeadsUp, 3.5 to Tier.Alert),
            hear(1.0, 3.5, 6.0, 8.5, 11.0),
        )

    @Test
    fun aBurstAfterTwentyQuietSecondsIsANewVisit() =
        assertEquals(
            listOf(1.0 to Tier.HeadsUp, 1.25 to Tier.Alert, 21.5 to Tier.HeadsUp, 21.75 to Tier.Alert),
            hear(1.0, 1.25, 1.5, 21.5, 21.75),
        )

    @Test
    fun constantKnockingCannotHideTheNextCallerForLong() {
        val everyTwoAndAHalf = DoubleArray(27) { 1.0 + 2.5 * it }
        assertEquals(
            listOf(1.0 to Tier.HeadsUp) + listOf(3.5, 33.5, 63.5).map { it to Tier.Alert },
            hear(*everyTwoAndAHalf),
        )
    }

    @Test
    fun aDoorbellStillRingsInsideAKnockVisit() {
        val events = DoorEvents(60)
        fun at(seconds: Int, bell: Boolean = false) = events.cross(seconds * 16000L, true, bell)
        assertEquals(Tier.Alert, at(1))
        assertEquals(null, at(4))
        assertEquals(Tier.Alert, at(5, bell = true))
        assertEquals(null, at(8))
        // A new ring alerts again; it is only knocking on knocking that is held back.
        assertEquals(Tier.Alert, at(9, bell = true))
    }

    @Test
    fun theStrikesOfARingAreNotAKnockAsWell() {
        val events = DoorEvents(60)
        assertEquals(Tier.Alert, events.cross(16000, true, true))
        assertEquals(null, events.cross(24000, true))
        assertEquals(Tier.Alert, events.cross(200000, true))
    }

    @Test
    fun ringingAgainAlertsAgainWithoutAnAnswer() {
        val events = DoorEvents(60)
        fun ring(seconds: Double, hard: Boolean = true) =
            events.cross((seconds * 16000).toLong(), hard, true)
        assertEquals(Tier.Alert, ring(1.0))
        assertEquals(null, ring(2.0))
        assertEquals(Tier.Alert, ring(7.0))
        // Even when the second ring only reaches the soft line.
        assertEquals(Tier.Alert, ring(13.0, hard = false))
        // A ring that never pauses is still news every four seconds.
        val held = (140..260).mapNotNull { ring(it / 10.0)?.let { tier -> it to tier } }
        assertEquals(listOf(170 to Tier.Alert, 210 to Tier.Alert, 250 to Tier.Alert), held)
    }

    @Test
    fun anAnswerEndsTheVisitAtOnce() {
        val events = DoorEvents(60)
        fun at(seconds: Double, bell: Boolean = false) =
            events.cross((seconds * 16000).toLong(), true, bell)
        assertEquals(Tier.Alert, at(1.0))
        assertEquals(null, at(6.0))
        events.answered()
        assertEquals(Tier.Alert, at(8.0))
        assertEquals(Tier.Alert, at(9.0, bell = true))
        // The tail of the ring being answered is not a new ring.
        events.answered()
        assertEquals(null, at(9.2, bell = true))
        assertEquals(Tier.Alert, at(10.0, bell = true))
    }

    @Test
    fun aSecondLoneKnockInTheWindowIsTheFullAlert() =
        assertEquals(listOf(1.0 to Tier.HeadsUp, 21.0 to Tier.Alert), hear(1.0, 21.0))

    @Test
    fun aWeakLoneImpactStaysQuietButAWeakPairDoesNot() {
        assertEquals(emptyList<Pair<Double, Tier>>(), hear(1.0, value = .7))
        assertEquals(listOf(1.3 to Tier.Alert), hear(1.0, 1.3, value = .7))
        // Over three seconds apart they are two lone impacts.
        assertEquals(emptyList<Pair<Double, Tier>>(), hear(1.0, 4.1, value = .7))
    }

    @Test
    fun withHeadsUpOffALoneImpactDoesNothing() {
        assertEquals(emptyList<Pair<Double, Tier>>(), hear(1.0, 21.0, low = false))
        assertEquals(listOf(1.3 to Tier.Alert), hear(1.0, 1.3, low = false))
    }

    @Test
    fun otherRoutesKeepBothOfTheirLines() {
        assertEquals(2, severity(.6, 0.0, soft, hard, false, true))
        assertEquals(1, severity(.59, 0.0, soft, hard, false, true))
        assertEquals(0, severity(.59, 0.9, soft, hard, false, false))
    }
}
