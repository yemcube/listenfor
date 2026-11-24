package com.littyl.listenfor

import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class SeatCaptureTest {
    @Test
    fun threeMinuteSnapshotHasExactOffsetsAndRemainsFrozen() {
        val window = CaptureWindow(Session(1, 1))
        val cap = RATE * 180
        window.append(ShortArray(cap + 11) { (it % 32749).toShort() }, emptyList())
        val held = window.freeze()
        window.append(shortArrayOf(0, 0), emptyList())
        assertEquals(11L, held.start)
        assertEquals(cap, held.pcm.size)
        assertEquals(11, held.pcm.first().toInt())
        assertEquals((cap + 10) % 32749, held.pcm.last().toInt())
        assertEquals(13L, window.freeze().start)
    }

    @Test
    fun roomScriptPreservesOrderCountsAndReturnLimit() {
        val both = roomScript(true, true)
        assertEquals((1..16).toList(), both.map { it.number })
        assertEquals(
            listOf(25, 15, 10, 8, 8, 8, 10, 8, 12, 14, 10, 10, 60, 8, 8, 20),
            both.map { it.responseSeconds(false) },
        )
        assertEquals(60, both.single { it.kind == "return" }.responseSeconds(true))
        assertEquals(12, both[3].responseSeconds(true))
        assertEquals(
            listOf(0, 2, 5, 3, 3, 0),
            roomScript(true, false).filter { it.kind == "knock" }.map { it.count },
        )
        assertEquals(
            listOf(1, 2),
            roomScript(false, true).filter { it.kind == "bell" }.map { it.presses },
        )
        assertFalse(roomScript(false, true).any { it.kind == "knock" })
        assertFalse(roomScript(true, false).any { it.kind == "bell" })
    }

    @Test
    fun finderShowsSeparatedQuietTonesAndOnsetsInTimeOrder() {
        val pcm = ShortArray(12 * RATE)
        for (t in 0 until RATE / 2) pcm[2 * RATE + t] =
            (400 * sin(2 * PI * 650 * t / RATE)).toInt().toShort()
        for (t in 0 until RATE / 12) pcm[8 * RATE + t] =
            (850 * sin(2 * PI * 180 * t / RATE)).toInt().toShort()
        val ranges = missedCandidates(pcm)
        assertEquals(2, ranges.size)
        assertTrue(2 * RATE in ranges[0])
        assertTrue(8 * RATE in ranges[1])
        assertTrue(missedCandidates(ShortArray(RATE)).isEmpty())
    }
}
