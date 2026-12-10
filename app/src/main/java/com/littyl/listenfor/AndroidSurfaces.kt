package com.littyl.listenfor

import android.app.*
import android.content.*
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first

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
            alertChannel(GENTLE, "Gentle alerts", knockPattern),
            alertChannel(STRONG, "Strong alerts", strongKnockPattern),
        )
    )
    // A channel's vibration is fixed once created, so the knock-knock pattern needed new ids.
    listOf("gentle_v2", "strong_v2").forEach(manager::deleteNotificationChannel)
}

private const val SELF_TEST = "com.littyl.listenfor.SELF_TEST"

fun changeSession(context: Context, start: Boolean, selfTest: Boolean = false) {
    if (start) {
        if (
            context.engine.rooms.progress.value == null &&
                context.engine.profiles.names.value.all {
                    it in context.engine.profiles.disabled.value
                }
        )
            return
        try {
            context.startForegroundService(
                Intent(context, SessionService::class.java).apply {
                    if (selfTest && context.engine.field.available) action = SELF_TEST
                }
            )
        } catch (_: IllegalStateException) {
            context.engine.rooms.finish()
            context.engine.listening.fail("Open Listen For to start the phone microphone.")
        } catch (_: SecurityException) {
            context.engine.rooms.finish()
            context.engine.listening.fail("Allow microphone access and start from Listen For.")
        }
    } else {
        context.engine.listening.stop()
        context.stopService(Intent(context, SessionService::class.java))
    }
}

private const val TOLD_LOCK = "told-lock"
internal const val LOCK_HINT = "You can lock the phone and put it face-down"

class SessionService : Service() {
    private var deadline: Job? = null

    /** The first listening notification ever says the phone can be locked, for that session. */
    private val lockHint by lazy {
        val first = !engine.preferences.getBoolean(TOLD_LOCK, false)
        if (first) engine.preferences.edit().putBoolean(TOLD_LOCK, true).apply()
        first
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val selfTest = intent?.action == SELF_TEST && engine.field.available
        val recording =
            selfTest ||
                engine.selfTest.phase.value in setOf(TestPhase.Starting, TestPhase.Recording)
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
        val notification =
            Notification.Builder(this, CHANNEL_SESSION)
                .setSmallIcon(R.drawable.mark)
                .setColor(0xFF204BEB.toInt())
                .setContentTitle(
                    if (engine.rooms.progress.value != null) "Recording Room check"
                    else if (recording) "Recording self-test" else "Listening"
                )
                .setContentText("Phone microphone")
                .setWhen(
                    if (selfTest) System.currentTimeMillis()
                    else engine.listening.session.value?.wallStart ?: System.currentTimeMillis()
                )
                .setUsesChronometer(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setContentIntent(open)
                .addAction(Notification.Action.Builder(null, "Stop", stop).build())
                .addAction(Notification.Action.Builder(null, "Missed a sound", miss).build())
                .apply {
                    if (Build.VERSION.SDK_INT >= 31)
                        setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                    if (!recording && engine.rooms.progress.value == null && lockHint)
                        setContentText(LOCK_HINT)
                }
                .build()
        try {
            if (Build.VERSION.SDK_INT >= 30)
                startForeground(
                    SESSION_ID,
                    notification,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                )
            else startForeground(SESSION_ID, notification)
            if (selfTest && engine.selfTest.phase.value == TestPhase.Idle) {
                engine.selfTest.request()
                deadline =
                    engine.scope.launch {
                        delay(SELF_TEST_SECONDS * 1000L)
                        engine.listening.limitReached()
                        stopSelf()
                    }
            }
            engine.listening.start()
        } catch (_: SecurityException) {
            engine.listening.fail("Allow microphone access and start from the visible app.")
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        deadline?.cancel()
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
                engine.listening.session.collectLatest { session ->
                    qsTile?.apply {
                        label = "Listen For"
                        state = if (session == null) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
                        if (Build.VERSION.SDK_INT >= 29)
                            subtitle = if (session == null) "Off" else "Listening"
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
                checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED &&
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
