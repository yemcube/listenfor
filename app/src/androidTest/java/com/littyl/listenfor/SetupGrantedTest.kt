package com.littyl.listenfor

import android.Manifest
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Setup with every permission already allowed. */
class SetupGrantedTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Before
    fun grant() {
        val permissions = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (android.os.Build.VERSION.SDK_INT >= 33)
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        for (permission in permissions)
            instrumentation.uiAutomation.grantRuntimePermission(
                instrumentation.targetContext.packageName,
                permission,
            )
    }

    @Test
    fun walksEveryStepToHome() {
        firstRun()
        launch().use {
            compose.tap("Get started")
            compose.await("How it works")
            compose.tap("Next")
            compose.await("Microphone is allowed")
            compose.tap("Next")
            compose.await("Notifications are allowed")
            compose.tap("Next")
            compose.await("Wear your headphones.")
            compose.tap("Next")
            compose.tap("Bed")
            compose.tap("Next")
            assertEquals("Bed", testApp.preferences.getString("spot", ""))
            compose.tap("Use built-in knock for now")
            compose.await("How should it tell you?")
            compose.tap("Next")
            compose.await("See it over your film.")
            // Android grants this outside the app, so the test takes whichever way the phone allows.
            val overlay = Access.overlay(instrumentation.targetContext)
            if (overlay) {
                compose.tap("Allow")
                compose.await("The light is on")
                compose.tap("Next")
            } else compose.tap("Skip for now")
            compose.await("Keep listening, screen off.")
            assertEquals(!overlay, SetupStep.Glow in testApp.preferences.skippedSteps())
            compose.tap("Skip for now")
            compose.await("Try it now.")
            compose.tap("Skip for now")
            compose.await("You’re all set.")
            compose.tap("Not now")
            compose.await("Ready to listen.")
            assertTrue(testApp.preferences.getBoolean("onboarded", false))
            assertTrue(SetupStep.Battery in testApp.preferences.skippedSteps())
        }
    }

    @Test
    fun resumesAfterTheActivityIsRecreated() {
        firstRun()
        launch().use { activity ->
            compose.tap("Get started")
            compose.tap("Next")
            compose.await("Let your phone listen.")
            activity.recreate()
            compose.await("Let your phone listen.")
            assertEquals("Microphone", testApp.preferences.getString(SETUP_STEP, ""))
        }
        launch().use { compose.await("Let your phone listen.") }
    }

    @Test
    fun backGoesToThePreviousStep() {
        firstRun(SetupStep.Spot)
        launch().use { activity ->
            compose.await("Where do you watch?")
            activity.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.await("Wear your headphones.")
            compose.onNodeWithContentDescription("Back").performClick()
            compose.await("Know when someone’s at the door.")
        }
    }

    @Test
    fun skipSetupGoesHomeAndRemembersWhatWasSkipped() {
        firstRun()
        launch().use {
            compose.tap("Skip setup")
            compose.await("Ready to listen.")
            assertTrue(SetupStep.Teach in testApp.preferences.skippedSteps())
        }
    }

    @Test
    fun strongAlertsAddTheFullScreenStep() {
        firstRun(SetupStep.Alerts)
        launch().use {
            compose.tap("Strong alerts")
            compose.tap("Next")
            compose.await("See it over your film.")
            // The test phone may already allow drawing over apps, with the light left off.
            compose.tap("Skip for now")
            if (android.os.Build.VERSION.SDK_INT >= 34)
                compose.await("Show it over the lock screen.")
            else compose.await("Keep listening, screen off.")
        }
    }

    @Test
    fun replayFromSettingsReturnsToSettings() {
        firstRun()
        testApp.preferences.edit().putBoolean("onboarded", true).commit()
        launch().use { activity ->
            compose.tap("Settings")
            compose.tap("Getting started")
            compose.await("Get started")
            activity.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.await("Settings.")
        }
    }
}
