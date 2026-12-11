package com.littyl.listenfor

import android.Manifest
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.ApplicationExitInfo
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Why a wanted session is not hearing anything right now. The service stays up and recovers. */
internal enum class Pause(val title: String, val detail: String) {
    Call("Paused during a call", "Listening resumes when the call ends."),
    MicTaken("Not hearing: mic in use", "Another app has the microphone. Listening resumes by itself."),
    MicOff("Not hearing: mic is off", "Turn the microphone back on in Android. Listening resumes by itself."),
    Reconnecting("Reconnecting to the mic", "The microphone dropped. Trying again."),
}

/** How a wanted session ended without the owner asking. */
internal enum class StopCause(val title: String, val detail: String) {
    System("Listening stopped", "Android stopped it. Tap to start again."),
    Restarted("Listening is off", "Your phone restarted. Tap to resume listening."),
    Updated("Listening is off", "Listen For was updated. Tap to resume listening."),
    Permission("Listening stopped", "Microphone access is off. Tap to allow it."),
    NotAllowed("Listening could not start", "Android blocked the microphone. Tap to try again."),
}

internal const val PROBLEM_CHANNEL = "listening-problems"
internal const val STOPPED_CHANNEL = "listening-stopped-quiet"
internal const val PROBLEM_ID = 103

private const val WATCHDOG_MS = 5 * 60_000L
private const val LOW_STORAGE_BYTES = 200L * 1024 * 1024
private const val BLOCKED_NOTICE_MS = 30_000L

/**
 * Remembers that the owner asked for listening, notices when that stops being true, and publishes the
 * result to [HealthBus]. It never starts the microphone behind Android's back.
 */
internal class Reliability(private val app: ListenFor) {
    private val store by lazy { app.getSharedPreferences("reliability", Context.MODE_PRIVATE) }
    private val notifications by lazy { app.getSystemService(NotificationManager::class.java) }
    private val work = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val publishing = Mutex()

    val pause = MutableStateFlow<Pause?>(null)
    @Volatile private var capturing = false
    @Volatile private var blockedNotice: Job? = null

    /** True from a successful start until the owner stops, or we have told them it stopped. */
    val wanted: Boolean
        get() = store.getBoolean("wanted", false)

    val stopped: StopCause?
        get() =
            store.getString("stopped", null)?.let { name ->
                StopCause.entries.find { it.name == name }
            }

    private val bootCount
        get() =
            if (Build.VERSION.SDK_INT >= 24)
                Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, 0)
            else 0

    fun channels() {
        notifications.createNotificationChannels(
            listOf(
                NotificationChannel(
                        PROBLEM_CHANNEL,
                        "Listening problems",
                        NotificationManager.IMPORTANCE_HIGH,
                    )
                    .apply {
                        setSound(null, null)
                        enableVibration(true)
                        vibrationPattern = longArrayOf(0, 250, 120, 250)
                        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    },
                NotificationChannel(
                    STOPPED_CHANNEL,
                    "Listening stopped by you",
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        )
    }

    /** Blocks can change while the app is closed; refresh when Android says so. */
    fun observe() {
        val filter = IntentFilter(Intent.ACTION_DEVICE_STORAGE_LOW)
        if (Build.VERSION.SDK_INT >= 28) {
            filter.addAction(NotificationManager.ACTION_APP_BLOCK_STATE_CHANGED)
            filter.addAction(NotificationManager.ACTION_NOTIFICATION_CHANNEL_BLOCK_STATE_CHANGED)
        }
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = refresh()
            }
        if (Build.VERSION.SDK_INT >= 33)
            app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else app.registerReceiver(receiver, filter)
    }

    fun listeningStarted() {
        store
            .edit()
            .putBoolean("wanted", true)
            .putInt("boot", bootCount)
            .remove("stopped")
            .apply()
        // A repeated start of a running session must not hide a pause that is still true.
        notifications.cancel(PROBLEM_ID)
        armWatchdog()
        refresh()
    }

    fun userStopped() {
        store.edit().putBoolean("wanted", false).remove("stopped").apply()
        capturing = false
        pause.value = null
        blockedNotice?.cancel()
        notifications.cancel(PROBLEM_ID)
        cancelWatchdog()
        refresh()
    }

    /** Tell the owner once, with a one-tap way back. */
    fun stoppedBySystem(seen: StopCause, quiet: Boolean = false) {
        // Android 10 tears the service down as the permission goes, and the notice must say which.
        val cause = if (permitted()) seen else StopCause.Permission
        store.edit().putBoolean("wanted", false).putString("stopped", cause.name).apply()
        capturing = false
        pause.value = null
        blockedNotice?.cancel()
        cancelWatchdog()
        Log.w("ListenForHealth", "stopped without the owner: $cause")
        Crashes.note(app, "stopped", cause.name)
        post(cause.title, cause.detail, cause != StopCause.Permission, quiet)
        explain(cause)
        refresh()
    }

    // The notice may itself be blocked or swiped away, so the app says it too.
    private fun explain(cause: StopCause) {
        app.scope.launch { app.listening.error.value = "${cause.title}. Tap Start listening." }
    }

    /** Called from places that run when the service should already be up. */
    fun verify(from: String) {
        if (SessionService.running) return
        // No service, so a listening notification here is a leftover.
        notifications.cancel(SESSION_ID)
        if (!wanted) {
            stopped?.let(::explain)
            return
        }
        val rebooted = store.getInt("boot", bootCount) != bootCount
        val permitted = permitted()
        Log.w("ListenForHealth", "session missing, noticed by $from rebooted=$rebooted")
        val cause =
            when {
                !permitted -> StopCause.Permission
                rebooted -> StopCause.Restarted
                from == "update" -> StopCause.Updated
                else -> StopCause.System
            }
        // Before Android 11 a microphone service may start from the background.
        if (permitted && Build.VERSION.SDK_INT < 30 && startQuietly()) return
        stoppedBySystem(cause, quiet = cause == StopCause.System && endedByOwner())
    }

    private fun startQuietly(): Boolean =
        try {
            SessionService.start(app, Intent(app, SessionService::class.java))
            true
        } catch (e: RuntimeException) {
            Log.w("ListenForHealth", "background restart refused", e)
            false
        }

    /** The app info "Force stop" button and the task manager's "Stop" are the owner's own doing. */
    private fun endedByOwner(): Boolean {
        if (Build.VERSION.SDK_INT < 30) return false
        val last =
            app.getSystemService(ActivityManager::class.java)
                .getHistoricalProcessExitReasons(null, 0, 1)
                .firstOrNull() ?: return false
        return last.reason == ApplicationExitInfo.REASON_USER_REQUESTED
    }

    fun captureRunning() {
        capturing = true
        pause.value = null
        blockedNotice?.cancel()
        blockedNotice = null
        notifications.cancel(PROBLEM_ID)
        refresh()
    }

    fun capturePaused(reason: Pause) {
        capturing = false
        val changed = pause.value != reason
        pause.value = reason
        refresh()
        // A short interruption only updates the ongoing notification.
        if (blockedNotice == null && reason != Pause.Call) {
            blockedNotice =
                app.scope.launch {
                    delay(BLOCKED_NOTICE_MS)
                    val now = pause.value ?: return@launch
                    if (wanted) post(now.title, now.detail, false, false)
                }
        } else if (changed) Log.i("ListenForHealth", "paused: $reason")
    }

    fun captureEnded() {
        capturing = false
        refresh()
    }

    private fun post(title: String, detail: String, resumes: Boolean, quiet: Boolean) {
        channels()
        val open =
            PendingIntent.getActivity(
                app,
                10,
                Intent(app, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val resume =
            PendingIntent.getActivity(
                app,
                11,
                Intent(app, TileStartActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val notification =
            Notification.Builder(app, if (quiet) STOPPED_CHANNEL else PROBLEM_CHANNEL)
                .setSmallIcon(R.drawable.mark)
                .setColor(0xFF204BEB.toInt())
                .setContentTitle(title)
                .setContentText(detail)
                .setStyle(Notification.BigTextStyle().bigText(detail))
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(Notification.CATEGORY_ERROR)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .setContentIntent(if (resumes) resume else open)
                .apply {
                    if (resumes)
                        addAction(
                            Notification.Action.Builder(null, "Resume listening", resume).build()
                        )
                }
                .build()
        notifications.notify(PROBLEM_ID, notification)
    }

    private fun watchdog(flags: Int) =
        PendingIntent.getBroadcast(
            app,
            12,
            Intent(app, WatchdogReceiver::class.java),
            flags or PendingIntent.FLAG_IMMUTABLE,
        )

    /**
     * A dead man's switch: the live service keeps pushing this forward, so it only fires if the
     * process died and Android did not bring the service back.
     */
    fun armWatchdog() {
        app.getSystemService(AlarmManager::class.java)
            .setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + WATCHDOG_MS,
                watchdog(PendingIntent.FLAG_UPDATE_CURRENT),
            )
    }

    private fun cancelWatchdog() {
        app.getSystemService(AlarmManager::class.java)
            .cancel(watchdog(PendingIntent.FLAG_UPDATE_CURRENT))
    }

    private fun permitted() =
        app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun notificationsBlocked(): Boolean {
        if (!notifications.areNotificationsEnabled()) return true
        return listOf(GENTLE, STRONG, "maybe-door").any {
            notifications.getNotificationChannel(it)?.importance ==
                NotificationManager.IMPORTANCE_NONE
        }
    }

    private fun batteryRestricted(): Boolean {
        if (Build.VERSION.SDK_INT >= 28) {
            if (app.getSystemService(ActivityManager::class.java).isBackgroundRestricted) return true
            // 45 is STANDBY_BUCKET_RESTRICTED, added in API 30.
            if (app.getSystemService(UsageStatsManager::class.java).appStandbyBucket >= 45)
                return true
        }
        // The exemption only matters on a phone that has already stopped us.
        return stopped == StopCause.System &&
            !app.getSystemService(PowerManager::class.java)
                .isIgnoringBatteryOptimizations(app.packageName)
    }

    private fun doorSoundTaught(): Boolean {
        val off = app.profiles.disabled.value
        return app.profiles.names.value.any { it !in detectableSounds && it !in off } ||
            app.doors.current.any { it.key !in off && it.value.profile.references != null }
    }

    fun issues(): List<HealthIssue> = buildList {
        if (!permitted()) add(HealthIssue.MicPermissionMissing)
        if (notificationsBlocked()) add(HealthIssue.NotificationsBlocked)
        if (
            Build.VERSION.SDK_INT >= 34 &&
                app.preferences.getBoolean("strong", false) &&
                !notifications.canUseFullScreenIntent()
        )
            add(HealthIssue.FullScreenAlertsBlocked)
        if (batteryRestricted()) add(HealthIssue.BatteryRestricted)
        val reason = pause.value
        if (reason != null && reason != Pause.Reconnecting) add(HealthIssue.MicInUseByAnotherApp)
        if (stopped != null) add(HealthIssue.StoppedBySystem)
        if (!doorSoundTaught()) add(HealthIssue.NoDoorSoundTaught)
        if (app.filesDir.usableSpace < LOW_STORAGE_BYTES) add(HealthIssue.StorageLow)
        if (glowRevoked(app)) add(HealthIssue.GlowRevoked)
    }

    /** Screen tests report problems the test phone does not have. */
    @Volatile var probe: List<HealthIssue>? = null

    /** Safe to call from any thread, as often as something might have changed. */
    fun refresh() {
        work.launch {
            publishing.withLock {
                runCatching {
                        HealthBus.publish(
                            ListeningHealth(capturing && pause.value == null, probe ?: issues())
                        )
                    }
                    .onFailure { Log.e("ListenForHealth", "health check failed", it) }
            }
        }
    }
}

/** Reboot and app update both end the session; neither may start the microphone on Android 11+. */
class RestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> context.engine.reliability.verify("boot")
            Intent.ACTION_MY_PACKAGE_REPLACED -> context.engine.reliability.verify("update")
        }
    }
}

class WatchdogReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reliability = context.engine.reliability
        if (SessionService.running) reliability.armWatchdog() else reliability.verify("watchdog")
    }
}
