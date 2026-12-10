package com.littyl.listenfor

import java.io.File
import java.nio.file.Files
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class RecoveryTest {
    /** A capture that fails with the scripted faults, then runs until asked to end. */
    private class Script(vararg faults: CaptureFault) {
        val left = faults.toMutableList()
        var now = 0L
        var runs = 0
        var ranFor = 0L
        var callPolls = 0
        val waits = mutableListOf<Long>()
        val pauses = mutableListOf<Pause>()
        var wanted = true

        fun supervise() = runBlocking {
            superviseCapture(
                wanted = { wanted },
                clock = { now },
                capture = {
                    runs++
                    now += ranFor
                    left.removeFirstOrNull()?.let { throw CaptureException(it, it.name) }
                },
                inCall = { callPolls > 0 },
                paused = { pause, _, _ -> pauses.add(pause) },
                wait = {
                    waits.add(it)
                    now += it
                    if (it == 1_000L && callPolls > 0) callPolls--
                },
            )
        }
    }

    @Test
    fun retriesWithBackoffUntilTheCaptureRunsAgain() {
        val script = Script(CaptureFault.Read, CaptureFault.Read, CaptureFault.Read)
        assertNull(script.supervise())
        assertEquals(4, script.runs)
        assertEquals(listOf(250L, 500L, 1_000L), script.waits)
        assertEquals(List(3) { Pause.Reconnecting }, script.pauses)
    }

    @Test
    fun backoffIsCappedAndRestartsAfterAHealthyRun() {
        val backoff = Backoff()
        val first = List(10) { backoff.next(0) }
        assertEquals(30_000L, first.last())
        assertEquals(30_000L, first[8])
        assertEquals(250L, backoff.next(60_000))
        assertEquals(500L, backoff.next(0))
    }

    @Test
    fun aCaptureThatKeepsFailingToOpenIsReportedAsTakenByAnotherApp() {
        val script = Script(*Array(6) { CaptureFault.CannotOpen })
        script.supervise()
        assertEquals(Pause.Reconnecting, script.pauses.first())
        assertEquals(Pause.MicTaken, script.pauses.last())
    }

    @Test
    fun theHomeCardOffersNoButtonWhilePaused() {
        // The card's button is the Home toggle, which would stop a session that is only paused.
        for (pause in Pause.entries) {
            val text = issueText(HealthIssue.MicInUseByAnotherApp, pause = pause)
            assertEquals(pause.title, text.title)
            assertEquals("", text.fix)
        }
        assertEquals("Try again", issueText(HealthIssue.MicInUseByAnotherApp).fix)
    }

    /** A microphone read in 50 ms pieces against a clock the test moves itself. */
    private class Mic {
        private val guard = PaceGuard(48000)
        private var nanos = 5_000_000_000L
        private var frames = 0L
        val trips = mutableListOf<Double>()

        fun read(count: Int, afterMs: Double) {
            nanos += (afterMs * 1e6).toLong()
            frames += count
            guard.observe(frames, nanos).takeIf { it > 0 }?.let(trips::add)
        }

        /** [seconds] of audio arriving at [speed] times real time. */
        fun run(seconds: Int, speed: Double) = repeat((seconds * 20 * speed).toInt()) {
            read(2400, 50 / speed)
        }
    }

    @Test
    fun steadyAndSlowAudioNeverTripsThePaceGuard() {
        for (speed in listOf(1.0, 1.05, 0.7, 0.3)) {
            val mic = Mic().apply { run(600, speed) }
            assertTrue("$speed", mic.trips.isEmpty())
        }
    }

    @Test
    fun fastAudioTripsThePaceGuardAfterAMinute() {
        for (speed in listOf(1.2, 2.0, 4.0)) {
            val early = Mic().apply { run(55, speed) }
            assertTrue("$speed tripped before a minute", early.trips.isEmpty())
            early.run(15, speed)
            assertEquals("$speed", 1, early.trips.size)
            assertEquals(speed, early.trips.single(), 0.02)
        }
    }

    @Test
    fun aBacklogDeliveredAfterAGapDoesNotTripThePaceGuard() {
        val mic = Mic()
        mic.run(30, 1.0)
        // Every few seconds the reader stalls or the processor sleeps, then drains what piled up.
        for (gapMs in List(40) { listOf(700.0, 3_000.0, 600_000.0)[it % 3] }) {
            mic.read(2400, gapMs)
            repeat(20) { mic.read(2400, 1.0) }
            mic.run(5, 1.0)
        }
        assertTrue(mic.trips.isEmpty())
    }

    @Test
    fun aShortFastSpellDoesNotAddUpToATrip() {
        val mic = Mic()
        repeat(10) {
            mic.run(40, 3.0)
            mic.run(20, 1.0)
        }
        assertTrue(mic.trips.isEmpty())
    }

    @Test
    fun onlyARemovedPermissionEndsTheSession() {
        for (fault in CaptureFault.entries) {
            val script = Script(fault)
            val fatal = script.supervise()
            if (fault == CaptureFault.Permission) {
                assertEquals(CaptureFault.Permission, fatal?.fault)
                assertEquals(1, script.runs)
            } else {
                assertNull("$fault must be retried", fatal)
                assertEquals(2, script.runs)
            }
        }
    }

    @Test
    fun aCallIsWaitedOutBeforeTheMicrophoneIsReopened() {
        val script = Script(CaptureFault.Call)
        script.callPolls = 40
        script.supervise()
        assertEquals(listOf(Pause.Call), script.pauses)
        assertEquals(250L + 40 * 1_000L, script.waits.sum())
        assertEquals(2, script.runs)
    }

    @Test
    fun unexpectedExceptionsAreRetriedAndCancellationIsNot() {
        var runs = 0
        runBlocking {
            superviseCapture(
                wanted = { true },
                clock = { 0 },
                capture = { if (runs++ == 0) throw ArrayIndexOutOfBoundsException() },
                inCall = { false },
                paused = { _, fault, _ -> assertEquals(CaptureFault.Other, fault) },
                wait = {},
            )
        }
        assertEquals(2, runs)
        assertThrows(CancellationException::class.java) {
            runBlocking {
                superviseCapture(
                    wanted = { true },
                    clock = { 0 },
                    capture = { throw CancellationException() },
                    inCall = { false },
                    paused = { _, _, _ -> fail("cancellation is not a fault") },
                    wait = {},
                )
            }
        }
    }

    @Test
    fun stoppingDuringARetryEndsTheLoop() {
        val script = Script(*Array(50) { CaptureFault.Read })
        runBlocking {
            superviseCapture(
                wanted = { script.waits.size < 3 },
                clock = { 0 },
                capture = { throw CaptureException(CaptureFault.Read, "x") },
                inCall = { false },
                paused = { _, _, _ -> },
                wait = { script.waits.add(it) },
            )
        }
        assertEquals(3, script.waits.size)
    }

    @Test
    fun oldAndOversizedJournalsArePrunedAndMarkedClipsStay() {
        val root = Files.createTempDirectory("journals").toFile()
        try {
            val now = 1_000_000_000_000L
            fun journal(name: String, ageDays: Int, bytes: Int) =
                File(root, name).apply {
                    writeBytes(ByteArray(bytes))
                    setLastModified(now - ageDays * 86_400_000L)
                }
            val newest = journal("session-3.jsonl", 0, 600)
            val big = journal("session-2.jsonl", 1, 600)
            val old = journal("session-1.jsonl", 4, 10)
            val other = journal("1-real-knock.json", 9, 5_000)
            pruneJournals(root, now, maxBytes = 1_000)
            assertTrue(newest.exists())
            assertFalse(big.exists())
            assertFalse(old.exists())
            assertTrue(other.exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
