package com.littyl.listenfor

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Every way the session can be interrupted, driven through the capture probe. */
class RecoveryDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.engine
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val failure = AtomicInteger(0)
    private val stall = AtomicLong(0)
    private val silenced = AtomicReference<Boolean?>(null)
    private val mode = AtomicReference<Int?>(null)
    private var screen: ActivityScenario<MainActivity>? = null

    @Before
    fun listen() {
        val automation = instrumentation.uiAutomation
        automation.grantRuntimePermission(app.packageName, Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33)
            automation.grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS)
        app.preferences.edit().putBoolean("onboarded", true).commit()
        app.microphone.probe =
            CaptureProbe(
                read = { n ->
                    val pause = stall.getAndSet(0)
                    if (pause > 0) Thread.sleep(pause)
                    failure.getAndSet(0).let { if (it != 0) it else n }
                },
                silenced = { silenced.get() },
                mode = { mode.get() },
            )
        screen = ActivityScenario.launch(MainActivity::class.java)
        start()
    }

    @After
    fun stop() {
        instrumentation.runOnMainSync { changeSession(app, false) }
        app.microphone.probe = null
        screen?.close()
    }

    private fun start() {
        screen!!.onActivity { changeSession(it, true) }
        await("listening") { HealthBus.health.value.listening }
    }

    private fun await(what: String, seconds: Int = 15, done: () -> Boolean) {
        val until = System.currentTimeMillis() + seconds * 1000
        while (!done()) {
            assertTrue(
                "timed out waiting for $what: ${HealthBus.health.value}",
                System.currentTimeMillis() < until,
            )
            Thread.sleep(50)
        }
    }

    private fun events() =
        File(Crashes.directory(app), "events.log").let { if (it.isFile) it.readText() else "" }

    private fun notice() = manager.activeNotifications.firstOrNull { it.id == PROBLEM_ID }

    private fun has(issue: HealthIssue) = issue in HealthBus.health.value.issues

    private fun ongoingTitle() =
        manager.activeNotifications
            .firstOrNull { it.id == 101 }
            ?.notification
            ?.extras
            ?.getString("android.title")

    @Test
    fun aDeadAudioServerIsReopenedInTheSameSession() {
        val session = app.listening.session.value
        val before = events().split("capture Read").size
        failure.set(-6)
        await("the fault to be recorded") { events().split("capture Read").size > before }
        await("recovery") { HealthBus.health.value.listening }
        assertSame(session, app.listening.session.value)
        assertNull(notice())
    }

    @Test
    fun aStuckReadIsInterruptedAndReopened() {
        val before = events().split("stalled").size
        stall.set(11_000)
        await("the stall watchdog", 20) { events().split("stalled").size > before }
        await("recovery", 20) { HealthBus.health.value.listening }
    }

    @Test
    fun silenceByAnotherAppIsShownAndClearsItself() {
        silenced.set(true)
        await("the mic issue") { has(HealthIssue.MicInUseByAnotherApp) }
        assertFalse(HealthBus.health.value.listening)
        await("an honest notification") { ongoingTitle() == Pause.MicTaken.title }
        assertNotNull(app.listening.session.value)
        silenced.set(false)
        await("recovery") {
            HealthBus.health.value.listening && !has(HealthIssue.MicInUseByAnotherApp)
        }
        await("the notification to follow") { ongoingTitle() == "Listening" }
    }

    @Test
    fun aCallPausesAndTheEndOfTheCallResumes() {
        mode.set(AudioManager.MODE_IN_CALL)
        await("the pause") { has(HealthIssue.MicInUseByAnotherApp) }
        await("an honest notification") { ongoingTitle() == Pause.Call.title }
        Thread.sleep(3_000)
        assertNotNull(app.listening.session.value)
        mode.set(null)
        await("recovery") { HealthBus.health.value.listening }
    }

    @Test
    fun theOwnersStopIsQuiet() {
        instrumentation.runOnMainSync { changeSession(app, false) }
        await("stopped") { !SessionService.running && !HealthBus.health.value.listening }
        assertFalse(app.reliability.wanted)
        Thread.sleep(500)
        assertNull(notice())
        assertFalse(has(HealthIssue.StoppedBySystem))
    }

    @Test
    fun aStopNobodyAskedForOffersOneTapResume() {
        app.stopService(Intent(app, SessionService::class.java))
        await("the notice") { notice() != null && has(HealthIssue.StoppedBySystem) }
        val posted = notice()!!.notification
        assertEquals(StopCause.System.title, posted.extras.getString("android.title"))
        assertEquals(listOf("Resume listening"), posted.actions.map { it.title.toString() })
        posted.actions.single().actionIntent.send()
        await("listening again") {
            HealthBus.health.value.listening && !has(HealthIssue.StoppedBySystem)
        }
        await("the notice to clear") { notice() == null }
    }

    @Test
    fun aRebootIsNoticedOnce() {
        instrumentation.runOnMainSync { changeSession(app, false) }
        await("stopped") { !SessionService.running }
        // What a reboot leaves behind: still wanted, no service, an older boot count.
        app.getSharedPreferences("reliability", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("wanted", true)
            .putInt("boot", -1)
            .commit()
        app.reliability.verify("boot")
        if (Build.VERSION.SDK_INT >= 30) {
            await("the reboot notice") { notice() != null }
            assertEquals(
                StopCause.Restarted.title,
                notice()!!.notification.extras.getString("android.title"),
            )
            assertFalse(SessionService.running)
            assertEquals(StopCause.Restarted, app.reliability.stopped)
        } else await("a direct restart") { HealthBus.health.value.listening }
    }

    @Test
    fun anUnresponsiveMainThreadLeavesAReport() {
        fun reports() =
            Crashes.directory(app).listFiles().orEmpty().count { it.name.startsWith("anr-") }
        val before = reports()
        instrumentation.runOnMainSync { Thread.sleep(11_000) }
        await("the stall report") { reports() > before || reports() >= 20 }
    }

    @Test
    fun crashReportsStayBoundedAndGoIntoDiagnostics() {
        repeat(30) { Crashes.write(app, "crash", "test report $it") }
        val kept =
            Crashes.directory(app).listFiles().orEmpty().filter { it.name != "events.log" }
        assertTrue(kept.size <= 20)
        val zip = kotlinx.coroutines.runBlocking { app.field.diagnostics() }
        assertEquals(Intent.ACTION_CHOOSER, zip.action)
        val archive =
            File(app.cacheDir, "field-exports")
                .listFiles()!!
                .filter { it.name.startsWith("listen-for-diagnostics-") }
                .maxBy { it.lastModified() }
        val names = java.util.zip.ZipFile(archive).use { z -> z.entries().toList().map { it.name } }
        assertTrue("health.json" in names)
        assertTrue("exits.json" in names)
        assertTrue(names.any { it.startsWith("crashes/crash-") })
        kept.forEach { it.delete() }
    }
}
