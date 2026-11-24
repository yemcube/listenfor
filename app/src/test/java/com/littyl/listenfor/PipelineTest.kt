package com.littyl.listenfor

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class PipelineTest {
    @Test
    fun rearmRequiresThreeConsecutiveStrictlyQuietHopsAndInclusiveCooldown() {
        val state = AlertState()
        assertTrue(state.update(16000, 1f, 1.0))
        for (end in listOf(19000L, 22000L)) assertFalse(state.update(end, 0f, 1.0))
        assertFalse(state.update(25000, .4f, 1.0))
        for (end in listOf(28000L, 31000L)) assertFalse(state.update(end, 0f, 1.0))
        assertFalse(state.update(48000, 1f, 1.0))
        for (end in listOf(51000L, 54000L, 57000L)) assertFalse(state.update(end, 0f, 1.0))
        assertTrue(state.update(60000, 1f, 1.0))
        for (end in listOf(63000L, 66000L, 69000L)) assertFalse(state.update(end, 0f, 1.0))
        assertFalse(state.update(91999, 1f, 1.0))
        assertTrue(state.update(92000, 1f, 1.0))
    }

    @Test
    fun marksFreezeMatchingSamplesAndFramesAcrossWraps() {
        val window = CaptureWindow(Session(0, 1000))
        val route = CaptureRoute("mic", "VOICE_RECOGNITION", 48000, false)
        fun row(end: Long) = TraceRow(end, 1000, "Knock", .6f, .65, .8f, "candidate", 1, true, null)
        assertNull(window.mark("real-knock", route, 1))
        window.append(shortArrayOf(7, 8), listOf(row(1), row(2)))
        val first = window.mark("real-knock", route, 1)!!
        window.append(ShortArray(RATE * 30) { 9 }, listOf(row(3), row(480002)))
        val second = window.mark("wrong-alert", route, 0)!!
        assertArrayEquals(shortArrayOf(7, 8), first.pcm)
        assertEquals(480002L, second.end)
        assertEquals(480000, second.pcm.size)
        assertEquals(listOf(3L, 480002L), second.trace.map { it.end })
        assertEquals(listOf(1L, 2L), first.trace.map { it.end })
    }

    @Test
    fun journalUsesFinalClassScoresAndRetainsGatedCandidatesAndCooldown() {
        val thresholds = doubleArrayOf(.65, .8)
        val frame =
            Decision(
                32000,
                FloatArray(10).apply { this[1] = .8f },
                listOf(Detection("Knock", .82f, false)),
                floatArrayOf(.82f, .71f),
                thresholds,
                1,
            )
        val rows = frame.trace(1000, emptySet(), emptyList())
        assertEquals(listOf("suppressed", "candidate"), rows.map { it.kind })
        assertEquals(0f, rows[1].physicalScore, 0f)
        assertEquals(3000L, rows[1].timeMs)
        assertEquals("disarmed", frame.trace(1000, setOf("Knock"), emptyList())[0].kind)
        val event = SoundEvent("Knock", 2, id = "1")
        val hit = frame.trace(1000, emptySet(), listOf(event))[0]
        assertEquals("alert", hit.kind)
        assertEquals("1", hit.eventId)
        assertEquals(.8f, hit.physicalScore, 0f)
        assertEquals(
            "below",
            frame
                .copy(scores = floatArrayOf(.54f, .69f), heard = emptyList())
                .trace(1000, emptySet(), emptyList())[1]
                .kind,
        )
    }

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
    fun continuationsShareIdentityUntilTheDetectorEmitsAgain() {
        val episodes = Episodes(1000)
        val received = mutableListOf<SoundEvent>()
        fun frame(end: Long, present: Boolean, fire: Boolean = false) {
            val hits = if (present) listOf(Detection("Knock", .9f, fire)) else emptyList()
            episodes.advance(
                Decision(end, floatArrayOf(), hits, floatArrayOf(), doubleArrayOf(), 1),
                { true },
                received::add,
            )
        }
        frame(20000, true, true)
        for (i in 1..10) frame(20000L + i * HOP, true, false)
        // Three quiet hops rearm v2 before the one-second UI episode timeout.
        for (i in 11..13) frame(20000L + i * HOP, false)
        frame(20000L + 14 * HOP, true, true)
        assertEquals(2, received.count { !it.update })
        assertEquals(1, received.count { !it.stillHearing })
        assertEquals(2, received.distinctBy { it.id }.size)
        assertTrue(received.last().at > received.first().lastAt)
    }
}
