package com.littyl.listenfor

import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry

internal val instrumentation
    get() = InstrumentationRegistry.getInstrumentation()

internal val testApp: ListenFor
    get() = instrumentation.targetContext.engine

internal fun shell(command: String): String =
    ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(command)
        )
        .use { it.readBytes().decodeToString() }

/** A first run, or a first run resumed at `step`. */
internal fun firstRun(step: SetupStep? = null) {
    testApp.preferences
        .edit()
        .putBoolean("onboarded", false)
        .remove(SETUP_SKIPPED)
        .remove(ORB)
        .remove(ORB_GRANTED)
        .putBoolean("strong", false)
        .apply { if (step == null) remove(SETUP_STEP) else putString(SETUP_STEP, step.name) }
        .commit()
}

internal fun launch(): ActivityScenario<MainActivity> =
    ActivityScenario.launch(MainActivity::class.java)

@OptIn(ExperimentalTestApi::class)
internal fun ComposeTestRule.await(text: String, substring: Boolean = false, millis: Long = 8000) {
    waitUntilAtLeastOneExists(hasText(text, substring = substring), millis)
}

/** Scroll to a button or choice if the page needs it, then press it. */
internal fun ComposeTestRule.tap(text: String) {
    await(text)
    val node = onAllNodes(hasText(text) and hasClickAction()).onFirst()
    runCatching { node.performScrollTo() }
    node.performClick()
    waitForIdle()
}
