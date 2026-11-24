package com.littyl.listenfor

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class PipelineTest {
    @Test
    fun ringKeepsOnlyNewestSamplesAndFreezesSnapshots() {
        val ring = PcmRing(5)
        ring.append(shortArrayOf(1, 2, 3), 3)
        val frozen = ring.snapshot()
        ring.append(shortArrayOf(4, 5, 6), 3)
        assertArrayEquals(shortArrayOf(2, 3, 4, 5, 6), ring.snapshot())
        ring.append(shortArrayOf(7, 8, 9, 10, 11, 12), 6)
        assertArrayEquals(shortArrayOf(8, 9, 10, 11, 12), ring.snapshot())
        assertArrayEquals(shortArrayOf(1, 2, 3), frozen)
    }

    @Test
    fun conversionCarriesInterpolationAcrossArbitraryReads() {
        for (rate in listOf(44100, 48000, 16000, 8000)) {
            val input = ShortArray(rate) { (it % 4000).toShort() }
            val expected = Resampler(rate).convert(input, input.size)
            val stream = Resampler(rate)
            val actual =
                input.asList().chunked(481).flatMap {
                    stream.convert(it.toShortArray(), it.size).asList()
                }
            assertArrayEquals(expected, actual.toShortArray())
            assertTrue(kotlin.math.abs(RATE - actual.size) <= 1)
        }
    }

    @Test
    fun downsamplingRejectsOutOfBandEnergy() {
        fun tone(hz: Int) =
            ShortArray(48000) {
                (12000 * kotlin.math.sin(2 * Math.PI * hz * it / 48000)).toInt().toShort()
            }
        val wanted = Resampler(48000).convert(tone(1000), 48000)
        val ultrasonic = Resampler(48000).convert(tone(14500), 48000)
        assertTrue(rms(ultrasonic) < rms(wanted) * .02)
    }

    @Test
    fun exampleQualityRequiresEnoughAudioAndASignal() {
        assertFalse(acceptableExample(ShortArray(RATE)))
        assertFalse(acceptableExample(ShortArray(50) { 2500 }))
        assertTrue(acceptableExample(ShortArray(RATE) { if (it % 200 < 20) 1600 else 3 }))
    }

    @Test
    fun wavHeaderAndPayloadAreLittleEndianMono16k() {
        val file = Files.createTempFile("listen-for-test", ".wav").toFile()
        try {
            saveWav(file, shortArrayOf(-1234, 2345))
            val bytes = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(48, bytes.capacity())
            assertEquals(RATE, bytes.getInt(24))
            assertEquals(1, bytes.getShort(22).toInt())
            assertEquals(4, bytes.getInt(40))
            assertEquals(-1234, bytes.getShort(44).toInt())
        } finally {
            file.delete()
        }
    }

    @Test
    fun continuousEvidenceUpdatesOneIdentityAndRearmsAfterSilence() {
        val episodes = Episodes(1000)
        val received = mutableListOf<SoundEvent>()
        fun frame(end: Long, present: Boolean, fire: Boolean = false) {
            val hits =
                if (present) listOf(Detection("Knock", end - 1000, end, 2, .9f, fire))
                else emptyList()
            episodes.advance(
                Decision(end, floatArrayOf(), Evidence(emptyList(), false, 0f), hits),
                { true },
                received::add,
            )
        }
        frame(20000, true, true)
        for (i in 1..10) frame(20000L + i * HOP, true, i == 9)
        frame(80000, false)
        frame(100000, true, true)
        assertEquals(2, received.count { !it.update })
        assertEquals(1, received.count { !it.stillHearing })
        assertEquals(2, received.distinctBy { it.id }.size)
        assertTrue(received.last().at > received.first().lastAt)
    }
}
