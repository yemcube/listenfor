package com.littyl.listenfor

import android.app.*
import android.content.*
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest

private const val CHANNEL_SESSION = "listening"
private const val SESSION_ID = 101
private const val STOP = "com.littyl.listenfor.STOP"

fun channels(context: Context) {
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannels(
        listOf(
            NotificationChannel(CHANNEL_SESSION, "Listening", NotificationManager.IMPORTANCE_LOW),
            NotificationChannel("sound_alerts", "Sound alerts", NotificationManager.IMPORTANCE_HIGH),
        )
    )
}

fun changeSession(context: Context, start: Boolean) {
    if (start) {
        if (
            context.engine.profiles.names.value.all { it in context.engine.profiles.disabled.value }
        )
            return
        context.startForegroundService(Intent(context, SessionService::class.java))
    } else {
        context.engine.listening.stop()
        context.stopService(Intent(context, SessionService::class.java))
    }
}

class SessionService : Service() {
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        engine.listening.start()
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
        val notification =
            Notification.Builder(this, CHANNEL_SESSION)
                .setSmallIcon(R.drawable.mark)
                .setColor(0xFF204BEB.toInt())
                .setContentTitle("Listening")
                .setContentText("Phone microphone · Simulated session")
                .setWhen(engine.listening.session.value!!.wallStart)
                .setUsesChronometer(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setContentIntent(open)
                .addAction(Notification.Action.Builder(null, "Stop", stop).build())
                .apply {
                    if (Build.VERSION.SDK_INT >= 31)
                        setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                }
                .build()
        startForeground(SESSION_ID, notification)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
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
        )
            changeSession(this, true)
        else {
            val open =
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34)
                startActivityAndCollapse(
                    PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE)
                )
            else @Suppress("DEPRECATION") startActivityAndCollapse(open)
        }
    }
}
