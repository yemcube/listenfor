package com.littyl.listenfor

import android.app.*
import android.content.*
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private const val CHANNEL_SESSION = "listening"
private const val SESSION_ID = 101
internal const val OPEN_MISS = "com.littyl.listenfor.MISSED"
private const val STOP = "com.littyl.listenfor.STOP"

fun channels(context: Context) {
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannels(
        listOf(
            NotificationChannel(CHANNEL_SESSION, "Listening", NotificationManager.IMPORTANCE_LOW),
            NotificationChannel("maybe-door", "Heads-up", NotificationManager.IMPORTANCE_LOW)
                .apply {
                    setSound(null, null)
                    enableVibration(false)
                },
            NotificationChannel(QUIET, "Alerts shown on screen", NotificationManager.IMPORTANCE_LOW)
                .apply {
                    setSound(null, null)
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                },
            alertChannel(GENTLE, "Gentle alerts", knockPattern),
            alertChannel(STRONG, "Strong alerts", strongKnockPattern),
        )
    )
    // A channel's vibration is fixed once created, so the knock-knock pattern needed new ids.
    listOf("gentle_v2", "strong_v2").forEach(manager::deleteNotificationChannel)
}

private const val SELF_TEST = "com.littyl.listenfor.SELF_TEST"

private fun Context.microphoneAllowed() =
    checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED

fun changeSession(context: Context, start: Boolean, selfTest: Boolean = false) {
    val engine = context.engine
    if (start) {
        if (
            engine.rooms.progress.value == null &&
                engine.profiles.names.value.all { it in engine.profiles.disabled.value }
        )
            return
        // A microphone service started without the permission cannot go foreground and crashes.
        if (!context.microphoneAllowed()) {
            engine.rooms.finish()
            engine.listening.fail("Allow microphone access and start from Listen For.")
            engine.reliability.refresh()
            return
        }
        try {
            context.startForegroundService(
                Intent(context, SessionService::class.java).apply {
                    if (selfTest && engine.field.available) action = SELF_TEST
                }
            )
        } catch (_: IllegalStateException) {
            engine.rooms.finish()
            engine.listening.fail("Open Listen For to start the phone microphone.")
        } catch (_: SecurityException) {
            engine.rooms.finish()
            engine.listening.fail("Allow microphone access and start from Listen For.")
        }
    } else {
        engine.reliability.userStopped()
        engine.listening.stop()
        context.stopService(Intent(context, SessionService::class.java))
    }
}

private const val TOLD_LOCK = "told-lock"
internal const val LOCK_HINT = "You can lock the phone and put it face-down"

class SessionService : Service() {
    companion object {
        /** The service is alive in this process. */
        @Volatile
        var running = false
            private set
    }

    private var deadline: Job? = null
    private var watch: Job? = null
    private var foreground = false

    /** The first listening notification ever says the phone can be locked, for that session. */
    private val lockHint by lazy {
        val first = !engine.preferences.getBoolean(TOLD_LOCK, false)
        if (first) engine.preferences.edit().putBoolean(TOLD_LOCK, true).apply()
        first
    }

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        running = true
    }

    private fun notification(selfTest: Boolean): Notification {
        val open =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val stop =
            PendingIntent.getService(
                this,
                1,
                Intent(this, SessionService::class.java).setAction(STOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val miss =
            PendingIntent.getActivity(
                this,
                3,
                Intent(this, MainActivity::class.java)
                    .setAction(OPEN_MISS)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val pause = engine.reliability.pause.value
        val recording =
            selfTest ||
                engine.selfTest.phase.value in setOf(TestPhase.Starting, TestPhase.Recording)
        val issues = HealthBus.health.value.issues
        val warning =
            when {
                HealthIssue.NotificationsBlocked in issues -> "Alerts are blocked in settings"
                HealthIssue.BatteryRestricted in issues -> "Battery limits may stop it"
                HealthIssue.StorageLow in issues -> "Storage is nearly full"
                HealthIssue.FullScreenAlertsBlocked in issues -> "Full-screen alerts are off"
                else -> null
            }
        return Notification.Builder(this, CHANNEL_SESSION)
            .setSmallIcon(R.drawable.mark)
            .setColor(0xFF204BEB.toInt())
            .setContentTitle(
                pause?.title
                    ?: if (engine.rooms.progress.value != null) "Recording Room check"
                    else if (recording) "Recording self-test" else "Listening"
            )
            .setContentText(
                pause?.detail ?: warning?.let { "Phone microphone · $it" } ?: "Phone microphone"
            )
            .setWhen(
                if (selfTest) System.currentTimeMillis()
                else engine.listening.session.value?.wallStart ?: System.currentTimeMillis()
            )
            .setUsesChronometer(pause == null)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .addAction(Notification.Action.Builder(null, "Missed a sound", miss).build())
            .apply {
                if (Build.VERSION.SDK_INT >= 31)
                    setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                // The lock hint never covers a reason the phone is not hearing, or a warning.
                if (
                    !recording &&
                        pause == null &&
                        warning == null &&
                        engine.rooms.progress.value == null &&
                        lockHint
                )
                    setContentText(LOCK_HINT)
            }
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val reliability = engine.reliability
        if (intent?.action == STOP) {
            reliability.userStopped()
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent == null) {
            // Android recreated the service after it killed the process.
            if (!reliability.wanted) {
                stopSelf(startId)
                return START_NOT_STICKY
            }
            Crashes.note(this, "service", "recreated by Android")
            // Android 11 and later give a recreated service no microphone.
            if (Build.VERSION.SDK_INT >= 30 || !microphoneAllowed()) {
                reliability.stoppedBySystem(
                    if (microphoneAllowed()) StopCause.System else StopCause.Permission
                )
                stopSelf(startId)
                return START_NOT_STICKY
            }
        }
        val selfTest = intent?.action == SELF_TEST && engine.field.available
        try {
            if (Build.VERSION.SDK_INT >= 30)
                startForeground(
                    SESSION_ID,
                    notification(selfTest),
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                )
            else startForeground(SESSION_ID, notification(selfTest))
            foreground = true
        } catch (e: RuntimeException) {
            // SecurityException, or Android 12's ForegroundServiceStartNotAllowedException.
            Crashes.note(this, "service", "startForeground refused: $e")
            if (!foreground) {
                reliability.stoppedBySystem(StopCause.NotAllowed)
                engine.listening.fail("Open Listen For to start the phone microphone.")
                stopSelf(startId)
                return START_NOT_STICKY
            }
        }
        reliability.listeningStarted()
        if (selfTest && engine.selfTest.phase.value == TestPhase.Idle) {
            engine.selfTest.request()
            deadline?.cancel()
            deadline =
                engine.scope.launch {
                    delay(SELF_TEST_SECONDS * 1000L)
                    // A test that already ended must not take plain listening down with it.
                    if (engine.selfTest.phase.value == TestPhase.Recording) {
                        engine.listening.limitReached()
                        changeSession(this@SessionService, false)
                    }
                }
        }
        engine.listening.start()
        observe()
        return START_STICKY
    }

    /** Keep the ongoing notification honest and the dead man's switch pushed forward. */
    private fun observe() {
        if (watch?.isActive == true) return
        watch =
            engine.scope.launch {
                launch { engine.presenter.active.collect(engine.orb::on) }
                launch {
                    while (true) {
                        delay(60_000)
                        engine.reliability.armWatchdog()
                        engine.reliability.refresh()
                    }
                }
                combine(
                        HealthBus.health,
                        engine.reliability.pause,
                        engine.rooms.progress.map { it != null }.distinctUntilChanged(),
                        engine.selfTest.phase,
                    ) { health, pause, room, phase ->
                        listOf(health, pause, room, phase)
                    }
                    .distinctUntilChanged()
                    .collect {
                        getSystemService(NotificationManager::class.java)
                            .notify(SESSION_ID, notification(false))
                    }
            }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiping the app away leaves the service running; the watchdog covers phones that do not.
        Crashes.note(this, "service", "task removed")
        if (engine.reliability.wanted) engine.reliability.armWatchdog()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        running = false
        // Every deliberate stop clears `wanted` first.
        if (engine.reliability.wanted) engine.reliability.stoppedBySystem(StopCause.System)
        deadline?.cancel()
        watch?.cancel()
        engine.orb.clear()
        engine.listening.stop()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}

class ListenTile : TileService() {
    private var watch: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        watch?.cancel()
        watch =
            engine.scope.launch {
                engine.reliability.verify("tile")
                engine.listening.session
                    .combine(engine.reliability.pause) { session, pause -> session to pause }
                    .collectLatest { (session, pause) ->
                        qsTile?.apply {
                            label = "Listen For"
                            state = if (session == null) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
                            if (Build.VERSION.SDK_INT >= 29)
                                subtitle =
                                    if (session == null) "Off"
                                    else if (pause != null) "Paused" else "Listening"
                            updateTile()
                        }
                    }
            }
    }

    override fun onStopListening() {
        watch?.cancel()
        super.onStopListening()
    }

    // Android 26–33 only expose the Intent overload.
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        if (engine.listening.session.value != null) changeSession(this, false)
        else if (
            engine.profiles.names.value.any { it !in engine.profiles.disabled.value } &&
                microphoneAllowed() &&
                engine.preferences.getBoolean("onboarded", false)
        ) {
            if (Build.VERSION.SDK_INT < 30 || engine.visibleActivities > 0)
                changeSession(this, true)
            else launchFromTile(TileStartActivity::class.java)
        } else launchFromTile(MainActivity::class.java)
    }

    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    private fun launchFromTile(activity: Class<*>) {
        val open = Intent(this, activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34)
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE)
            )
        else @Suppress("DEPRECATION") startActivityAndCollapse(open)
    }
}

/** Keep a visible window until the mic FGS has promoted itself and validated the input. */
class TileStartActivity : Activity() {
    private var watch: Job? = null

    override fun onPostResume() {
        super.onPostResume()
        if (watch != null) return
        if (!microphoneAllowed()) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }
        changeSession(this, true)
        watch =
            engine.scope.launch {
                withTimeoutOrNull(4000) { engine.listening.session.first { it != null } }
                finish()
            }
    }

    override fun onDestroy() {
        watch?.cancel()
        super.onDestroy()
    }
}
