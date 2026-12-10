package com.littyl.listenfor

import android.app.NotificationManager
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class NotificationTest {
    private fun yesButton(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.text?.startsWith("Yes, that") == true) return node
        for (i in 0 until node.childCount) yesButton(node.getChild(i))?.let {
            return it
        }
        return null
    }

    @Test
    fun openRejectResumeAndFullScreenEligibility() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.engine
        val manager = app.getSystemService(NotificationManager::class.java)
        val strong = app.preferences.getBoolean("strong", false)
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            try {
                for (useStrong in listOf(false, true)) {
                    val event = SoundEvent("Knock", 3)
                    runBlocking {
                        app.history.insert(Entry(event.id, event.name, event.at, "Unanswered"))
                    }
                    activity.onActivity {
                        app.preferences.edit().putBoolean("strong", useStrong).apply()
                        app.presenter.present(event)
                    }
                    val notice = runBlocking {
                        withTimeout(4000) {
                            val channel = if (useStrong) STRONG else GENTLE
                            var current: android.service.notification.StatusBarNotification?
                            do {
                                current =
                                    manager.activeNotifications.firstOrNull {
                                        it.id == 102 && it.notification.channelId == channel
                                    }
                                if (current == null) delay(50)
                            } while (current == null)
                            current.notification
                        }
                    }
                    assertEquals(if (useStrong) STRONG else GENTLE, notice.channelId)
                    assertEquals(
                        // Nothing is playing in a test, so there is nothing to resume.
                        listOf("Open", "Not a knock", "Done"),
                        notice.actions.map { it.title.toString() },
                    )
                    assertEquals(
                        useStrong &&
                            (Build.VERSION.SDK_INT < 34 || manager.canUseFullScreenIntent()),
                        notice.fullScreenIntent != null,
                    )
                    if (useStrong) {
                        notice.contentIntent.send()
                        runBlocking {
                            withTimeout(6000) {
                                while (true) {
                                    val automation = instrumentation.uiAutomation
                                    automation.serviceInfo =
                                        automation.serviceInfo.apply {
                                            flags =
                                                flags or
                                                    android.accessibilityservice
                                                        .AccessibilityServiceInfo
                                                        .FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                                        }
                                    var yes =
                                        automation.windows
                                            .asSequence()
                                            .mapNotNull { yesButton(it.root) }
                                            .firstOrNull()
                                    while (yes != null && !yes.isClickable) yes = yes.parent
                                    if (
                                        yes?.performAction(AccessibilityNodeInfo.ACTION_CLICK) ==
                                            true
                                    )
                                        break
                                    delay(100)
                                }
                                app.history.records.first { rows ->
                                    rows.any {
                                        it.id == event.id && it.at == event.at && it.answer == "Yes"
                                    }
                                }
                            }
                        }
                    }
                    notice.actions[if (useStrong) 2 else 1].actionIntent.send()
                    runBlocking {
                        withTimeout(4000) {
                            app.presenter.active.first { it == null }
                            if (!useStrong)
                                app.history.records.first { rows ->
                                    rows.any {
                                        it.id == event.id && it.at == event.at && it.answer == "No"
                                    }
                                }
                        }
                    }
                }
            } finally {
                instrumentation.runOnMainSync {
                    app.presenter.dismiss()
                    app.preferences.edit().putBoolean("strong", strong).apply()
                }
            }
        }
    }
}
