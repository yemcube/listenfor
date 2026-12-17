package com.littyl.listenfor

import android.Manifest
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Setup with the microphone and notifications already allowed, so no system dialog appears. */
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

    @After
    fun stop() {
        stopListening()
        // Leave the app finished, as the other test classes expect to find it: Home, not setup.
        testApp.preferences
            .edit()
            .putBoolean("onboarded", true)
            .remove(SETUP_STEP)
            .remove(SETUP_V2)
            .remove(SETUP_SKIPPED)
            .commit()
    }

    private fun awaitListening() {
        compose.waitUntil(15_000) { testApp.listening.session.value != null }
        compose.await("Listening.")
    }

    /** First launch to listening, as the owner counts it: start, one answer, and Home is live. */
    @Test
    fun aNormalDoorIsThreeScreensToListening() {
        firstRun()
        launch().use {
            compose.await("Hear your door while you wear headphones.")
            compose.await(OFFLINE_TITLE)
            compose.tap("Start listening")
            compose.await("Does your door sound like most doors?")
            compose.await("Leave your phone where you sit.")
            compose.tap("Yes, a normal knock or doorbell")
            awaitListening()
            compose.await("Vinu is listening.")
            assertTrue(testApp.preferences.getBoolean("onboarded", false))
            assertTrue(testApp.preferences.getBoolean(SETUP_V2, false))
            assertNull(testApp.preferences.getString(SETUP_STEP, null))
            // A normal door leaves nothing for later.
            assertFalse(Later.Teach in testApp.preferences.leftForLater())
        }
    }

    @Test
    fun notSureStartsTheSameAndLeavesTeachingForLater() {
        firstRun()
        launch().use {
            compose.tap("Start listening")
            compose.tap("Not sure")
            awaitListening()
            assertTrue(Later.Teach in testApp.preferences.leftForLater())
            assertTrue(testApp.preferences.getBoolean("onboarded", false))
        }
    }

    @Test
    fun anUnusualDoorGoesToQuickTeachAndSkippingStillListens() {
        firstRun()
        launch().use {
            compose.tap("Start listening")
            compose.tap("No, it’s different")
            compose.await("Name your sound.")
            // Quick teach comes with the name filled in, and a way out.
            compose.await("Skip, teach later")
            compose.tap("Skip, teach later")
            awaitListening()
            assertTrue(Later.Teach in testApp.preferences.leftForLater())
            assertTrue(testApp.preferences.getBoolean("onboarded", false))
        }
    }

    @Test
    fun backFromQuickTeachReturnsToTheQuestion() {
        firstRun()
        launch().use { activity ->
            compose.tap("Start listening")
            compose.tap("No, it’s different")
            compose.await("Name your sound.")
            activity.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.await("Does your door sound like most doors?")
            assertFalse(testApp.preferences.getBoolean("onboarded", false))
        }
    }

    @Test
    fun resumesAfterTheActivityIsRecreated() {
        firstRun()
        launch().use { activity ->
            compose.tap("Start listening")
            compose.await("Does your door sound like most doors?")
            activity.recreate()
            compose.await("Does your door sound like most doors?")
            assertEquals("Door", testApp.preferences.getString(SETUP_STEP, ""))
        }
        launch().use { compose.await("Does your door sound like most doors?") }
    }

    @Test
    fun backGoesFromTheQuestionToTheWelcome() {
        firstRun(SetupStep.Door)
        launch().use { activity ->
            compose.await("Does your door sound like most doors?")
            activity.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.await("Hear your door while you wear headphones.")
            compose.tap("Start listening")
            compose.await("Does your door sound like most doors?")
            compose.onNodeWithContentDescription("Back").performClick()
            compose.await("Hear your door while you wear headphones.")
        }
    }

    @Test
    fun skipSetupGoesHomeNotListeningAndRemembersTeaching() {
        firstRun()
        launch().use {
            compose.tap("Skip setup")
            compose.await("Ready to listen.")
            assertNull(testApp.listening.session.value)
            assertTrue(Later.Teach in testApp.preferences.leftForLater())
            assertTrue(testApp.preferences.getBoolean("onboarded", false))
        }
    }

    /** Someone who already finished the longer setup goes straight to Home, with their things kept. */
    @Test
    fun aPhoneThatFinishedBeforeNeverSeesSetup() {
        firstRun()
        testApp.preferences
            .edit()
            .putBoolean("onboarded", true)
            .putStringSet(SETUP_SKIPPED, setOf("Battery", "Glow", "Microphone"))
            .remove(SETUP_STEP)
            .commit()
        launch().use {
            compose.await("Ready to listen.")
            compose.onNodeWithText("Hear your door while you wear headphones.").assertDoesNotExist()
            compose.onNodeWithText("Does your door sound like most doors?").assertDoesNotExist()
            // Nothing is offered that the longer setup never promised.
            compose.onNodeWithText("Try it now").assertDoesNotExist()
            assertFalse(testApp.preferences.getBoolean(SETUP_V2, false))
            // What they left for later is still read.
            assertTrue(Later.Battery in testApp.preferences.leftForLater())
        }
    }

    /** Someone who stopped half way through the longer setup lands on the new question. */
    @Test
    fun aPhoneMidwayThroughTheLongerSetupLandsOnTheQuestion() {
        firstRun(saved = "Spot")
        launch().use {
            compose.await("Does your door sound like most doors?")
            compose.tap("Yes, a normal knock or doorbell")
            awaitListening()
            assertTrue(testApp.preferences.getBoolean("onboarded", false))
        }
    }

    @Test
    fun theTryItCardOnHomeOpensItAndGoesBack() {
        firstRun()
        launch().use {
            compose.tap("Skip setup")
            compose.await("Ready to listen.")
            compose.tap("Try it now")
            compose.await("Try it now.")
            compose.tap("Not now")
            compose.await("Ready to listen.")
        }
    }

    @Test
    fun replayFromSettingsReturnsToSettings() {
        firstRun()
        testApp.preferences.edit().putBoolean("onboarded", true).commit()
        launch().use { activity ->
            compose.tap("Settings")
            compose.tap("Getting started")
            compose.await("Hear your door while you wear headphones.")
            activity.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.await("Settings.")
        }
    }
}
