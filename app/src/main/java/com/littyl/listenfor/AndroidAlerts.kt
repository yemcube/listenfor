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

internal const val GENTLE = "gentle_v3"
internal const val STRONG = "strong_v3"
/** For alerts the light is already showing: in the shade, no banner, no buzz of its own. */
internal const val QUIET = "quiet-alert"
internal const val OPEN_ALERT = "com.littyl.listenfor.OPEN_ALERT"
private const val ALERT_ID = 102
// 103 is the listening problem notice (PROBLEM_ID).
private const val TEST_ID = 104

internal fun alertChannel(id: String, title: String, pattern: LongArray) =
    NotificationChannel(id, title, NotificationManager.IMPORTANCE_HIGH).apply {
        setSound(null, null)
        enableVibration(true)
        vibrationPattern = pattern
        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
    }

/** The notification's second line. It mentions the sound stopping only after pausing something. */
internal fun alertDetail(event: SoundEvent, interrupted: Boolean) =
    when {
        !event.stillHearing -> if (interrupted) "The sound has stopped" else event.name
        event.update -> "Still hearing it…"
        else -> event.name
    }

/** There is only something to resume if the alert paused or lowered it. */
internal fun closeLabel(interrupted: Boolean) = if (interrupted) "Resume" else "Done"

class AndroidAlerts(private val app: ListenFor) : AlertPresenter {
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val audio = app.getSystemService(AudioManager::class.java)
    private val current = MutableStateFlow<SoundEvent?>(null)
    override val active = current.asStateFlow()
    private var focus: AudioFocusRequest? = null
    private var chime: AudioTrack? = null

    /** Until then, whatever Android says is playing may only be our own sound. */
    private var chimeUntil = 0L
    private var timeout: Job? = null
    private var rehearsal: Job? = null
    private val attributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

    var strongAlert = false
        private set

    /** Shown as light over the screen, so the notification goes to the shade without a banner. */
    private var quiet = false

    /** Whether something was playing when this alert arrived. */
    var playing = false
        private set

    /** Whether this alert really paused it, or lowered it. */
    var interrupted = false
        private set

    override fun present(event: SoundEvent) {
        if (!event.update) {
            strongAlert = !event.headsUp && app.preferences.getBoolean("strong", false)
            quiet = !event.headsUp && app.orb.willShow()
        }
        val strong = strongAlert && !event.headsUp
        if (event.update) {
            if (event.id != current.value?.id) return
        } else {
            // An alert that replaces another keeps what the first one paused.
            val carried = focus != null && interrupted
            dismiss()
            playing =
                carried ||
                    if (SystemClock.uptimeMillis() < chimeUntil) playing else audio.isMusicActive
            interrupted = false
            val playback = app.preferences.getString("playback", "Pause + chime")
            if (event.headsUp) {
                playChime(tickPcm)
                // The heads-up notification is silent, so the soft tick is felt from here.
                Haptics.alert(app, Haptic.MaybeTick)
            } else if (strong || playback != "Vibrate only") {
                val gain =
                    if (!strong && playback == "Lower volume + chime")
                        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                    else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                lateinit var request: AudioFocusRequest
                request =
                    AudioFocusRequest.Builder(gain)
                        .setAudioAttributes(attributes)
                        .setOnAudioFocusChangeListener {
                            if (focus !== request) return@setOnAudioFocusChangeListener
                            if (it == AudioManager.AUDIOFOCUS_LOSS) dismiss()
                            // A call or assistant took over: stop our sound, keep the notification.
                            else if (it == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) releasePlayback()
                        }
                        .build()
                if (audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                    focus = request
                    interrupted = playing
                    playChime()
                }
            }
            timeout =
                app.scope.launch {
                    delay(if (event.headsUp) 60_000 else 18_000)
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
        val full =
            strong &&
                !quiet &&
                (Build.VERSION.SDK_INT < 34 || manager.canUseFullScreenIntent())
        val notification =
            Notification.Builder(
                    app,
                    if (event.headsUp) "maybe-door"
                    else if (quiet) QUIET
                    else if (strong) STRONG
                    else GENTLE,
                )
                .setSmallIcon(R.drawable.mark)
                .setColor(0xff204beb.toInt())
                .setContentTitle(event.headline)
                .setContentText(alertDetail(event, interrupted))
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setWhen(event.at)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .setDeleteIntent(action("Resume"))
                .addAction(Notification.Action.Builder(null, "Open", open).build())
                .addAction(
                    Notification.Action.Builder(
                            null,
                            if (event.headsUp || event.name == "Knock") "Not a knock"
                            else "False alert",
                            action("No"),
                        )
                        .build()
                )
                .addAction(
                    Notification.Action.Builder(
                            null,
                            if (event.headsUp) "Play what it heard" else closeLabel(interrupted),
                            action(if (event.headsUp) "Play" else "Resume"),
                        )
                        .build()
                )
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
                "posted ${event.name} tier=${if(event.headsUp) "heads-up" else "alert"} fullScreen=$full focus=${focus != null} uptime=${SystemClock.elapsedRealtime()}",
            )
    }

    /** Sound out an alert without posting one, so setup can let the user hear it. */
    internal fun preview(
        headsUp: Boolean,
        playback: String = app.preferences.getString("playback", "Pause + chime")!!,
    ) {
        if (current.value != null) return
        if (headsUp) return playChime(tickPcm)
        if (playback == "Vibrate only") return
        val gain =
            if (playback == "Lower volume + chime")
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
        val request = AudioFocusRequest.Builder(gain).setAudioAttributes(attributes).build()
        if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        playChime()
        app.scope.launch {
            delay(1500)
            audio.abandonAudioFocusRequest(request)
        }
    }

    /**
     * The alert as setup's Try it shows it: labelled a test, with no audio focus (so nothing pauses
     * or ducks), no full screen, no actions and nothing remembered.
     */
    internal fun rehearse(event: SoundEvent) {
        val playback = app.preferences.getString("playback", "Pause + chime")
        if (event.headsUp) playChime(tickPcm)
        else if (playback != "Vibrate only") playChime()
        val open =
            PendingIntent.getActivity(
                app,
                1,
                Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val notification =
            Notification.Builder(app, if (event.headsUp) "maybe-door" else GENTLE)
                .setSmallIcon(R.drawable.mark)
                .setColor(0xff204beb.toInt())
                .setContentTitle("Test: ${event.headline}")
                .setContentText("From setup. Nothing was paused or saved.")
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(open)
                .setAutoCancel(true)
                .setTimeoutAfter(8_000)
                .build()
        // A beat after the success haptic, so the two don't run into each other.
        rehearsal?.cancel()
        rehearsal =
            app.scope.launch {
                delay(700)
                manager.notify(TEST_ID, notification)
            }
        Log.i("ListenForAlert", "posted test ${event.name}")
    }

    internal fun endRehearsal() {
        rehearsal?.cancel()
        rehearsal = null
        manager.cancel(TEST_ID)
    }

    internal fun playClip(id: String) {
        app.listening.clip(id)?.let { playChime(it, RATE) }
    }

    private fun playChime(pcm: ShortArray = chimePcm, rate: Int = 24_000) {
        // A busy or restarting audio server must not take the alert, or the app, down with it.
        try {
            val track =
                AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(rate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(pcm.size * 2)
                    .build()
            chime?.release()
            chime = track
            track.write(pcm, 0, pcm.size)
            track.play()
            chimeUntil = SystemClock.uptimeMillis() + pcm.size * 1000L / rate + 1000
        } catch (e: RuntimeException) {
            Log.w("ListenForAlert", "could not play the alert sound", e)
            Crashes.note(app, "alert", "sound failed: ${e.javaClass.simpleName}")
        }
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

    override fun answer() {
        app.listening.answered()
        dismiss()
    }

    override fun dismiss() {
        timeout?.cancel()
        timeout = null
        manager.cancel(ALERT_ID)
        releasePlayback()
        current.value = null
    }

    companion object {
        private val tickPcm =
            ShortArray(1440) { i ->
                (1700 * sin(2 * PI * 1420 * i / 24000) * min(1.0, i / 72.0) * exp(-i / 240.0))
                    .toInt()
                    .toShort()
            }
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
        if (intent.action == "Play") {
            app.presenter.playClip(id)
            return
        }
        if (intent.action == "No") {
            val pending = goAsync()
            app.scope.launch {
                try {
                    app.feedback(id, "No")
                } finally {
                    pending.finish()
                }
            }
        }
        app.presenter.answer()
    }
}
