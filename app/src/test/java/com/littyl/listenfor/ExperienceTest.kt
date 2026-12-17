package com.littyl.listenfor

import org.junit.Assert.*
import org.junit.Test

class ExperienceTest {
    @Test
    fun firstRunIsTwoScreens() {
        assertEquals(listOf(SetupStep.Welcome, SetupStep.Door), SetupStep.entries.toList())
        assertNull(stepBefore(SetupStep.Welcome))
        assertEquals(SetupStep.Welcome, stepBefore(SetupStep.Door))
    }

    @Test
    fun setupResumesWhereItWasLeft() {
        assertEquals(SetupStep.Door, resumeStep("Door", micAllowed = false))
        assertEquals(SetupStep.Welcome, resumeStep("Welcome", micAllowed = true))
        assertEquals(SetupStep.Welcome, resumeStep(null, micAllowed = true))
        assertEquals(SetupStep.Welcome, resumeStep("Gone", micAllowed = true))
    }

    @Test
    fun aPhoneMidwayThroughTheLongerSetupLandsOnTheQuestion() {
        // Every step name the longer setup could have saved after its welcome pages.
        for (old in
            listOf("Microphone", "Notifications", "Headphones", "Spot", "Teach", "Alerts", "Glow",
                "FullScreen", "Battery", "TryIt", "Done")) {
            assertEquals(old, SetupStep.Door, resumeStep(old, micAllowed = true))
            // Without the microphone the welcome comes first, because it asks for it.
            assertEquals(old, SetupStep.Welcome, resumeStep(old, micAllowed = false))
        }
        assertEquals(SetupStep.Welcome, resumeStep("How", micAllowed = true))
    }

    @Test
    fun whatTheLongerSetupLeftForLaterStillMeansTheSame() {
        // These are the names it stored; renaming one would drop a reminder on an upgraded phone.
        assertEquals(setOf("Teach", "FullScreen", "Battery"), Later.entries.map { it.name }.toSet())
    }

    @Test
    fun tryItAndTheGlowAreOnlyOfferedAfterTheShorterSetup() {
        assertTrue(tryItOffered(shortSetup = true, tried = false))
        assertFalse(tryItOffered(shortSetup = true, tried = true))
        assertFalse(tryItOffered(shortSetup = false, tried = false))
        assertTrue(glowOffered(shortSetup = true, chosen = false))
        assertFalse(glowOffered(shortSetup = true, chosen = true))
        assertFalse(glowOffered(shortSetup = false, chosen = false))
    }

    @Test
    fun theGlowIsAnOfferAtTheEndOfTheCardNeverAFault() {
        assertFalse(HealthIssue.GlowOffer.blocking)
        val shown =
            cardIssues(emptyList(), emptySet(), Allowed(), strong = false, glowOffer = true)
        assertEquals(listOf(HealthIssue.GlowOffer), shown)
        // A real problem comes before it.
        assertEquals(
            listOf(HealthIssue.StorageLow, HealthIssue.GlowOffer),
            cardIssues(
                listOf(HealthIssue.StorageLow),
                emptySet(),
                Allowed(),
                strong = false,
                glowOffer = true,
            ),
        )
        // Once chosen either way it isn't added.
        assertEquals(emptyList<HealthIssue>(), cardIssues(emptyList(), emptySet(), Allowed(), false))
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
        val skipped = setOf(Later.Battery, Later.Teach)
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
                setOf(Later.Battery),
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
