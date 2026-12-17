package com.littyl.listenfor

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.filters.SdkSuppress
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.*
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import java.util.regex.Pattern

/** Refusing both permissions. Run on a freshly cleared app: `pm clear com.littyl.listenfor`. */
@SdkSuppress(minSdkVersion = 33)
class SetupDeniedTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun refuse() {
        val device = UiDevice.getInstance(instrumentation)
        val button =
            device.wait(Until.findObject(By.text(Pattern.compile("Don.t allow"))), 8000)
        checkNotNull(button) { "No permission dialog appeared." }.click()
        device.waitForIdle()
    }

    @Test
    fun refusalsAreExplainedSkippableAndShownLaterOnHome() {
        assumeFalse("Needs a cleared app", Access.mic(testApp))
        firstRun()
        launch().use {
            compose.await("Hear your door while you wear headphones.")
            compose.tap("Start listening")
            // The two system dialogs come one after the other, with nothing in between.
            refuse()
            refuse()
            compose.await("Vinu can’t hear your door without the microphone.")
            compose.await("Allow microphone")
            compose.tap("Not now")
            compose.await("Does your door sound like most doors?")
            compose.tap("Yes, a normal knock or doorbell")
            // Nothing to listen with, so it doesn't start; Home says what is missing.
            compose.await("Not ready yet.")
            compose.await("Needs attention")
            compose.await("Microphone is off")
            compose.await("Notifications are off")
            assertNull(testApp.listening.session.value)
            assertTrue(testApp.preferences.getBoolean("onboarded", false))
        }
    }
}
