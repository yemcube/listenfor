package com.littyl.listenfor

import android.app.*
import android.content.*
import android.media.*
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import kotlin.math.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal const val GENTLE = "gentle_v2"
internal const val STRONG = "strong_v2"
internal const val OPEN_ALERT = "com.littyl.listenfor.OPEN_ALERT"
private const val ALERT_ID = 102

internal fun alertChannel(id: String, title: String, pattern: LongArray) =
    NotificationChannel(id, title, NotificationManager.IMPORTANCE_HIGH).apply {
        setSound(null, null)
        enableVibration(true)
        vibrationPattern = pattern
        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
    }

class AndroidAlerts(private val app: ListenFor) : AlertPresenter {
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val audio = app.getSystemService(AudioManager::class.java)
    private val current = MutableStateFlow<SoundEvent?>(null)
    override val active = current.asStateFlow()
    private var focus: AudioFocusRequest? = null
    private var chime: AudioTrack? = null
    private var timeout: Job? = null
    private val attributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

    var strongAlert = false
        private set

    override fun present(event: SoundEvent) {
        if (!event.update) strongAlert = app.preferences.getBoolean("strong", false)
        val strong = strongAlert
        if (event.update) {
            if (event.id != current.value?.id) return
        } else {
            dismiss()
            val playback = app.preferences.getString("playback", "Pause + chime")
            if (strong || playback != "Vibrate only") {
                val gain =
                    if (!strong && playback == "Lower volume + chime")
                        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                    else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                lateinit var request: AudioFocusRequest
                request =
                    AudioFocusRequest.Builder(gain)
                        .setAudioAttributes(attributes)
                        .setOnAudioFocusChangeListener {
                            if (it == AudioManager.AUDIOFOCUS_LOSS && focus === request) dismiss()
                        }
                        .build()
                if (audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                    focus = request
                    playChime()
                }
            }
            timeout =
                app.scope.launch {
                    delay(18_000)
                    dismiss()
                }
        }
        current.value = event
        val open =
            PendingIntent.getActivity(
                app,
                0,
                Intent(app, MainActivity::class.java)
                    .setAction(OPEN_ALERT)
                    .setData(Uri.parse("listenfor:/alert/${event.id}"))
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
        fun action(name: String) =
            PendingIntent.getBroadcast(
                app,
                0,
                Intent(app, AlertAction::class.java)
                    .setAction(name)
                    .setData(Uri.parse("listenfor:/${event.id}")),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val full = strong && (Build.VERSION.SDK_INT < 34 || manager.canUseFullScreenIntent())
        val notification =
            Notification.Builder(app, if (strong) STRONG else GENTLE)
                .setSmallIcon(R.drawable.mark)
                .setColor(0xff204beb.toInt())
                .setContentTitle(
                    if (event.name == "Knock") "Someone’s knocking" else "Your doorbell rang"
                )
                .setContentText(
                    if (!event.stillHearing) "The sound has stopped"
                    else if (event.update) "Still hearing it…" else event.name
                )
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setWhen(event.at)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .setDeleteIntent(action("Resume"))
                .addAction(Notification.Action.Builder(null, "Open", open).build())
                .addAction(
                    Notification.Action.Builder(
                            null,
                            if (event.name == "Knock") "Not a knock" else "False alert",
                            action("No"),
                        )
                        .build()
                )
                .addAction(Notification.Action.Builder(null, "Resume", action("Resume")).build())
                .apply { if (full && !event.update) setFullScreenIntent(open, true) }
                .build()
        manager.notify(ALERT_ID, notification)
        if (!event.update && !event.id.startsWith("preview-")) {
            app.listening.session.value?.let { session ->
                app.selfTest.posted(
                    event,
                    manager.areNotificationsEnabled() &&
                        manager.getNotificationChannel(notification.channelId)?.importance !=
                            NotificationManager.IMPORTANCE_NONE,
                )
                app.listening.lastPosted = event
                app.listening.lastLatencyMs.value =
                    (SystemClock.elapsedRealtime() -
                            session.elapsedStart -
                            (event.at - session.wallStart))
                        .coerceAtLeast(0)
            }
        }
        if (!event.update)
            Log.i(
                "ListenForAlert",
                "posted ${event.name} fullScreen=$full focus=${focus != null} uptime=${SystemClock.elapsedRealtime()}",
            )
    }

    private fun playChime() {
        val track =
            AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(24_000)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(chimePcm.size * 2)
                .build()
        chime = track
        track.write(chimePcm, 0, chimePcm.size)
        track.play()
    }

    fun releasePlayback() {
        chime?.release()
        chime = null
        focus?.let {
            audio.abandonAudioFocusRequest(it)
            Log.i("ListenForAlert", "abandoned transient focus")
        }
        focus = null
    }

    override fun dismiss() {
        timeout?.cancel()
        timeout = null
        manager.cancel(ALERT_ID)
        releasePlayback()
        current.value = null
    }

    companion object {
        private val chimePcm =
            ShortArray(8_400) { i ->
                val t = i / 24_000.0
                val envelope = min(1.0, t / .008) * exp(-10 * t) * min(1.0, (.35 - t) / .025)
                (6500 * envelope * (sin(2 * PI * 784 * t) + .45 * sin(2 * PI * 1175 * t)))
                    .toInt()
                    .toShort()
            }
    }
}

class AlertAction : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.engine
        val id = intent.data?.lastPathSegment ?: return
        if (app.presenter.active.value?.id != id) return
        if (intent.action == "No") {
            val pending = goAsync()
            app.scope.launch {
                try {
                    app.history.answer(id, "No")
                } finally {
                    pending.finish()
                }
            }
        }
        app.presenter.dismiss()
    }
}
