package com.littyl.listenfor

import org.junit.Assert.*
import org.junit.Test

class ExperienceTest {
    @Test
    fun fullScreenStepAppearsOnlyForStrongAlertsOnAndroid14() {
        assertTrue(SetupStep.FullScreen in setupSteps(strong = true, sdk = 34))
        assertFalse(SetupStep.FullScreen in setupSteps(strong = false, sdk = 37))
        assertFalse(SetupStep.FullScreen in setupSteps(strong = true, sdk = 33))
    }

    @Test
    fun stepsWalkForwardsAndBack() {
        val steps = setupSteps(strong = false, sdk = 37)
        assertEquals(SetupStep.Battery, stepAfter(SetupStep.Alerts, steps))
        assertEquals(SetupStep.Alerts, stepBefore(SetupStep.Battery, steps))
        assertEquals(SetupStep.Done, stepAfter(SetupStep.Done, steps))
        assertNull(stepBefore(SetupStep.Welcome, steps))
    }

    @Test
    fun setupResumesWhereItWasLeft() {
        val plain = setupSteps(strong = false, sdk = 37)
        assertEquals(SetupStep.Spot, resumeStep("Spot", plain))
        assertEquals(SetupStep.Welcome, resumeStep(null, plain))
        assertEquals(SetupStep.Welcome, resumeStep("Gone", plain))
        // Strong alerts were turned off since the step was saved.
        assertEquals(SetupStep.Alerts, resumeStep("FullScreen", plain))
    }

    private val nothing =
        Allowed(
            mic = false,
            notifications = false,
            fullScreen = false,
            battery = false,
            taught = false,
        )

    @Test
    fun skippedStepsBecomeRemindersWhileStillUndone() {
        val skipped = setOf(SetupStep.Battery, SetupStep.Teach, SetupStep.Microphone)
        assertEquals(
            listOf(
                HealthIssue.MicPermissionMissing,
                HealthIssue.NotificationsBlocked,
                HealthIssue.BatteryRestricted,
                HealthIssue.NoDoorSoundTaught,
            ),
            cardIssues(emptyList(), skipped, nothing, strong = false),
        )
        assertEquals(emptyList<HealthIssue>(), cardIssues(emptyList(), skipped, Allowed(), false))
        // Mic and notifications show even when no step was skipped; nothing else does.
        assertEquals(
            listOf(HealthIssue.MicPermissionMissing, HealthIssue.NotificationsBlocked),
            cardIssues(emptyList(), emptySet(), nothing, false),
        )
    }

    @Test
    fun blockingProblemsComeFirstAndCannotBeSnoozed() {
        val reported =
            listOf(
                HealthIssue.StorageLow,
                HealthIssue.BatteryRestricted,
                HealthIssue.StoppedBySystem,
            )
        assertEquals(
            listOf(HealthIssue.StoppedBySystem, HealthIssue.StorageLow),
            cardIssues(
                reported,
                setOf(SetupStep.Battery),
                nothing.copy(mic = true, notifications = true),
                strong = false,
                snoozed = setOf(HealthIssue.BatteryRestricted, HealthIssue.StoppedBySystem),
            ),
        )
    }

    @Test
    fun everyIssueHasPlainCopyAndAFix() {
        for (issue in HealthIssue.entries) {
            val text = issueText(issue)
            assertTrue(text.title.isNotBlank() && text.why.isNotBlank() && text.fix.isNotBlank())
        }
    }

    @Test
    fun everyHapticHasASystemConstantOrABalancedPattern() {
        for (haptic in Haptic.entries) {
            val wave = wave(haptic)
            if (wave == null) {
                assertTrue("$haptic has nothing to play", beats(haptic).isEmpty())
                continue
            }
            assertEquals("$haptic", wave.timings.size, wave.amplitudes.size)
            assertTrue("$haptic", beats(haptic).isNotEmpty())
            assertTrue("$haptic", wave.amplitudes.all { it in 0..255 })
            assertTrue("$haptic", beats(haptic).all { it.scale in 0f..1f && it.delayMs >= 0 })
        }
    }

    @Test
    fun eachMakerGuideStartsAtTheSettingsButton() {
        for (maker in listOf("samsung", "Xiaomi", "oneplus", "OPPO", "vivo", "HUAWEI", "Google", "x")) {
            val guide = makerGuide(maker)
            assertTrue(guide.steps.size >= 3)
            assertTrue(guide.steps.first().contains("Open settings"))
        }
    }

    @Test
    fun theStepCountHoldsWithGentleAlerts() {
        val steps = setupSteps(strong = false, sdk = 37)
        val shown = steps.drop(1).map { progressOf(it, steps) }
        assertEquals((1..10).toList(), shown.map { it.first })
        assertEquals(setOf(10), shown.map { it.second }.toSet())
    }

    @Test
    fun theStepCountHoldsWithStrongAlerts() {
        val steps = setupSteps(strong = true, sdk = 37)
        val shown = steps.drop(1).map { progressOf(it, steps) }
        assertEquals((1..11).toList(), shown.map { it.first })
        assertEquals(setOf(11), shown.map { it.second }.toSet())
        assertEquals(8 to 11, progressOf(SetupStep.FullScreen, steps))
        assertEquals(9 to 11, progressOf(SetupStep.Battery, steps))
    }


    @Test
    fun twoSeparateKnocksFillTwoDots() {
        val impacts = Impacts()
        val levels = listOf(0f, .5f, .3f, .05f, 0f, 0f, .5f, .02f)
        assertEquals(2, levels.withIndex().count { impacts.heard(it.value, it.index * 50L) })
    }

    @Test
    fun oneLongSoundIsOneImpact() {
        val impacts = Impacts()
        assertEquals(1, (0..40).count { impacts.heard(.4f, it * 50L) })
    }


    @Test
    fun knocksStillRingingOutAreCountedByTheirAttack() {
        val impacts = Impacts()
        val levels = listOf(0f, .9f, .6f, .45f, .35f, .92f, .6f, .4f)
        assertEquals(2, levels.withIndex().count { impacts.heard(it.value, it.index * 50L) })
    }

    @Test
    fun doorArtNeverAsksForAnImpossibleShift() {
        // Float rounding once made the lower bound a hair above zero, which crashed Home.
        for (w in 200..1600) for (h in 60..1200 step 7) {
            val down = maxOf(h / 199f, w / 400f)
            assertTrue(doorShift(h.toFloat(), down) <= 0f)
        }
    }

    private fun heard(at: Long, answer: String = "Unanswered", held: Int = -1) =
        Entry("id$at", "Knock", at, answer, heldSeconds = held)

    @Test
    fun theLastAlertStaysOnHomeUntilAnsweredOrTwelveHoursOld() {
        val now = 100 * LAST_HEARD_MS
        assertEquals("id${now - 5}", lastHeard(listOf(heard(now - 9), heard(now - 5)), now)?.id)
        // Once the newest is answered, an older one doesn't come back.
        assertNull(lastHeard(listOf(heard(now - 9), heard(now - 5, "Yes")), now))
        assertNull(lastHeard(listOf(heard(now - LAST_HEARD_MS)), now))
        // Saved missed sounds are not alerts.
        assertNull(lastHeard(listOf(heard(now - 5, held = 8)), now))
    }

    @Test
    fun theSoundIsOnlySaidToHaveStoppedAfterSomethingWasPaused() {
        val ended = SoundEvent("Doorbell", 1, stillHearing = false, update = true)
        assertEquals("The sound has stopped", alertDetail(ended, interrupted = true))
        assertEquals("Doorbell", alertDetail(ended, interrupted = false))
        assertEquals("Still hearing it…", alertDetail(ended.copy(stillHearing = true), false))
        assertEquals("Resume", closeLabel(interrupted = true))
        assertEquals("Done", closeLabel(interrupted = false))
    }

    @Test
    fun theStopReasonIsTheCardsHeadline() {
        val text = issueText(HealthIssue.StoppedBySystem, "Phone restarted. Tap Start listening.")
        assertEquals("Phone restarted", text.title)
        assertEquals("Resume", text.fix)
        assertEquals(
            "Listening stopped",
            issueText(HealthIssue.StoppedBySystem, "Could not save alert history.").title,
        )
    }
}
