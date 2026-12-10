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
                HealthIssue.BatteryRestricted,
                HealthIssue.NoDoorSoundTaught,
            ),
            cardIssues(emptyList(), skipped, nothing, strong = false),
        )
        assertEquals(emptyList<HealthIssue>(), cardIssues(emptyList(), skipped, Allowed(), false))
        assertEquals(emptyList<HealthIssue>(), cardIssues(emptyList(), emptySet(), nothing, false))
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
                nothing,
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
}
