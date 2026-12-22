package com.littyl.listenfor

import android.Manifest
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The card shows what HealthBus reports and each button leads to its fix. */
class HealthCardTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Before
    fun home() {
        instrumentation.uiAutomation.grantRuntimePermission(
            instrumentation.targetContext.packageName,
            Manifest.permission.RECORD_AUDIO,
        )
        firstRun()
        testApp.preferences.edit().apply {
            putBoolean("onboarded", true)
            HealthIssue.entries.forEach { remove("snooze-${it.name}") }
        }.commit()
    }

    @After
    fun clear() {
        testApp.reliability.probe = null
        testApp.reliability.userStopped()
        testApp.listening.error.value = ""
    }

    // Through the publisher, which otherwise replaces the bus with the real phone's state on resume.
    private fun report(vararg issues: HealthIssue) {
        testApp.reliability.probe = issues.toList()
        testApp.reliability.refresh()
        HealthBus.publish(ListeningHealth(false, issues.toList()))
    }

    @Test
    fun aRealStopReachesTheCardAndDismissForgetsIt() {
        testApp.reliability.stoppedBySystem(StopCause.Restarted)
        launch().use {
            compose.await("Stopped listening.")
            compose.await(StopCause.Restarted.title)
            compose.await("Resume")
            compose.onNodeWithContentDescription("Dismiss: ${StopCause.Restarted.title}")
                .performScrollTo()
                .performClick()
            compose.waitUntil(8000) {
                compose.onAllNodes(hasText(StopCause.Restarted.title)).fetchSemanticsNodes().isEmpty()
            }
        }
        assertEquals(null, testApp.reliability.stopped)
    }

    @Test
    fun teachFixOpensTeaching() {
        report(HealthIssue.NoDoorSoundTaught)
        launch().use {
            compose.await("Worth a look")
            compose.tap("Teach my door")
            compose.await("Name your sound.")
        }
    }

    @Test
    fun batteryFixShowsTheStepsForThisPhone() {
        report(HealthIssue.BatteryRestricted)
        launch().use {
            compose.tap("Fix battery setting")
            compose.await("On ", substring = true)
            compose.await("Open settings")
            compose.tap("Close")
        }
    }

    @Test
    fun notNowHidesAProblemThatDoesNotStopListening() {
        report(HealthIssue.StorageLow)
        launch().use {
            compose.await("Your phone is nearly full")
            compose.onNodeWithContentDescription("Not now: Your phone is nearly full")
                .performScrollTo()
                .performClick()
            compose.waitForIdle()
            compose.onNodeWithText("Your phone is nearly full").assertDoesNotExist()
        }
    }

    @Test
    fun blockingProblemsLeadAndTheRestFoldAway() {
        report(
            HealthIssue.StorageLow,
            HealthIssue.NoDoorSoundTaught,
            HealthIssue.StoppedBySystem,
        )
        launch().use {
            compose.await("Needs attention")
            compose.await("Listening stopped")
            compose.await("1 more")
            compose.onNodeWithText("Your phone is nearly full").assertDoesNotExist()
            compose.tap("1 more")
            compose.await("Your phone is nearly full")
        }
    }

    @Test
    fun aStopShowsItsReasonAndCanBeDismissed() {
        testApp.listening.error.value = "Phone restarted. Tap Start listening."
        report(HealthIssue.StoppedBySystem)
        launch().use {
            compose.await("Stopped listening.")
            compose.await("Phone restarted")
            // Said once, by the card.
            compose.onNodeWithText("Phone restarted. Tap Start listening.").assertDoesNotExist()
            compose.onNodeWithContentDescription("Dismiss: Phone restarted")
                .performScrollTo()
                .performClick()
            compose.waitForIdle()
            assertEquals("", testApp.listening.error.value)
        }
    }

    @Test
    fun theLastAlertWaitsOnHomeForAnAnswer() {
        val event = SoundEvent("Knock", 3)
        runBlocking { testApp.history.insert(Entry(event.id, event.name, event.at, "Unanswered")) }
        launch().use {
            compose.await("· Right?", substring = true)
            compose.tap("Not a knock")
            compose.waitUntil(8000) {
                compose.onAllNodes(hasText("· Right?", substring = true))
                    .fetchSemanticsNodes()
                    .isEmpty()
            }
        }
        assertEquals("No", runBlocking { testApp.history.records.first() }.first { it.id == event.id }.answer)
    }
}
