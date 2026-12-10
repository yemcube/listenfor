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
        firstRun(SetupStep.Microphone)
        launch().use {
            compose.tap("Allow microphone")
            refuse()
            compose.await("Listen For can’t hear your door without it.", substring = true)
            compose.tap("Skip for now")
            compose.tap("Allow notifications")
            refuse()
            compose.await("Without notifications", substring = true)
            compose.tap("Skip for now")
            compose.await("Wear your headphones.")
        }
        testApp.preferences.edit().putBoolean("onboarded", true).commit()
        launch().use {
            compose.await("Not ready yet.")
            compose.await("Needs attention")
            compose.await("Microphone is off")
            compose.await("Notifications are off")
        }
    }
}
