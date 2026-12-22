package com.littyl.listenfor

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Nothing of a session may outlive its stop. */
class StopTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val app = context.engine
    // The app's own manager, as a post by the app would be.
    private val manager = SessionService.notices(context)

    @Before
    fun allow() {
        val automation = instrumentation.uiAutomation
        automation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33)
            automation.grantRuntimePermission(
                context.packageName,
                Manifest.permission.POST_NOTIFICATIONS,
            )
        main { changeSession(context, false) }
        await("a service from an earlier test is still running") { !SessionService.running }
        manager.cancelAll()
    }

    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun await(failure: String, done: () -> Boolean) {
        val limit = SystemClock.uptimeMillis() + 10_000
        while (!done()) {
            assertTrue(failure, SystemClock.uptimeMillis() < limit)
            Thread.sleep(25)
        }
    }

    private fun ours() = manager.activeNotifications.filter { it.id == SESSION_ID }

    private fun start() {
        main { changeSession(context, true) }
        await("listening never started") {
            app.listening.session.value != null && ours().isNotEmpty()
        }
    }

    private fun assertNothingLeft(after: String) {
        await("$after: the service is still running") { !SessionService.running }
        // Long enough for a late post, such as the one a health refresh used to make.
        Thread.sleep(700)
        assertEquals(
            after,
            emptyList<String>(),
            manager.activeNotifications.map {
                "${it.id} ${it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)}" +
                    " flags=${it.notification.flags} running=${SessionService.running}"
            },
        )
    }

    @Test
    fun noStopLeavesTheListeningNotification() {
        ActivityScenario.launch(MainActivity::class.java).use {
            repeat(15) { round ->
                start()
                Thread.sleep(300)
                main { changeSession(context, false) }
                assertNothingLeft("stop ${round + 1}")
            }
        }
    }

    @Test
    fun theNotificationsOwnStopLeavesNothing() {
        ActivityScenario.launch(MainActivity::class.java).use {
            repeat(5) { round ->
                start()
                ours().single().notification.actions.first { it.title == "Stop" }.actionIntent.send()
                assertNothingLeft("notification stop ${round + 1}")
            }
        }
    }

    @Test
    fun stoppingBeforeTheServiceHasStartedDoesNotCrash() {
        ActivityScenario.launch(MainActivity::class.java).use {
            repeat(15) {
                main {
                    changeSession(context, true)
                    changeSession(context, false)
                }
                Thread.sleep(200)
            }
            assertNothingLeft("immediate stops")
            start()
            main { changeSession(context, false) }
            assertNothingLeft("a start after them")
        }
    }

    @Test
    fun aStuckNotificationIsClearedWhenTheAppLooks() {
        // What an older build left behind: a plain notification that no service owns.
        manager.createNotificationChannel(
            NotificationChannel("listening", "Listening", NotificationManager.IMPORTANCE_LOW)
        )
        manager.notify(
            SESSION_ID,
            Notification.Builder(context, "listening")
                .setSmallIcon(R.drawable.mark)
                .setContentTitle("Listening")
                .setOngoing(true)
                .build(),
        )
        await("the stuck notification never showed") { ours().isNotEmpty() }
        main { app.reliability.verify("test") }
        assertNothingLeft("verify")
    }
}
