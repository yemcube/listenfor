package com.littyl.listenfor

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class TeachCaptureTest {
    @Test
    fun lateTonalEventSelectedFromSoloRecording() {
        val pcm = ShortArray(60 * RATE)
        val onset = 47 * RATE
        repeat(RATE) { i ->
            pcm[onset + i] = (7000 * sin(i * 2 * PI * 710 / RATE)).toInt().toShort()
        }
        val found = locateSound(pcm, false)
        assertEquals(SampleQuality.Good, found.quality)
        assertTrue(found.start in (onset - RATE / 4)..onset)
        assertTrue(found.end in (onset + RATE)..(onset + RATE * 3 / 2))
    }

    @Test
    fun findsTonalChangeUnderTheEnergyGate() {
        val random = java.util.Random(7)
        val pcm =
            ShortArray(5 * RATE) { i ->
                val tone =
                    if (i in 3 * RATE until 4 * RATE) 900 * sin(2 * PI * i * 813 / RATE) else 0.0
                (random.nextGaussian() * 750 + tone).toInt().toShort()
            }
        val found = locateSound(pcm, false)
        assertEquals(SampleQuality.Good, found.quality)
        assertTrue(found.start in 2 * RATE..3 * RATE + 1000)
    }

    @Test
    fun silenceEarlyFinishAndStationaryNoiseCanBeRetried() {
        assertEquals(SampleQuality.Quiet, locateSound(ShortArray(200) { 100 }, false).quality)
        assertEquals(SampleQuality.Quiet, locateSound(ShortArray(RATE), false).quality)
        val r = java.util.Random(42)
        val noise = ShortArray(2 * RATE) { (r.nextGaussian() * 700).toInt().toShort() }
        assertEquals(SampleQuality.Noise, locateSound(noise, false).quality)
    }
}
