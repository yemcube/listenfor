package com.littyl.listenfor

import android.content.Context
import android.media.*
import android.os.Bundle
import android.speech.tts.*
import java.util.Locale

internal fun headphoneKind(context: Context): String {
    val route = selectedMediaOutput(context)
    val desc = route.description.lowercase()
    return when {
        desc.contains("a2dp") ||
            (android.os.Build.VERSION.SDK_INT < 33 && route.bluetooth == true) -> "a2dp"
        desc.contains("wired") || desc.contains("headphone") || desc.contains("usb headset") ->
            "wired"
        else -> "none"
    }
}

/** Owned by the capture worker. Callbacks only post a token, never advance the recording clock. */
internal class RoomVoice(private val app: ListenFor) : AutoCloseable {
    private val attributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    private var tts: TextToSpeech? = null
    @Volatile private var offline = false
    @Volatile private var token = 0
    @Volatile private var done = false
    @Volatile private var failed = false
    private var player: MediaPlayer? = null
    private var speaker = false
    @Volatile
    var startNanos = 0L
        private set

    @Volatile
    var endNanos = 0L
        private set

    private var fallback = false
    private var fallbackAt = 0.0
    private val audio = app.getSystemService(AudioManager::class.java)
    private val original = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
    private val loud =
        maxOf(original, (audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * .85).toInt())

    init {
        tts =
            TextToSpeech(app) { status ->
                val engine = tts
                if (status == TextToSpeech.SUCCESS && engine != null) {
                    val voice =
                        engine.voices.orEmpty().firstOrNull {
                            !it.isNetworkConnectionRequired &&
                                it.locale.language == Locale.ENGLISH.language &&
                                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in
                                    it.features.orEmpty()
                        }
                    if (voice != null) {
                        engine.setAudioAttributes(attributes)
                        engine.setOnUtteranceProgressListener(
                            object : UtteranceProgressListener() {
                                override fun onStart(id: String?) {
                                    if (id == token.toString()) startNanos = System.nanoTime()
                                }

                                override fun onDone(id: String?) {
                                    if (id == token.toString()) {
                                        endNanos = System.nanoTime()
                                        done = true
                                    }
                                }

                                @Deprecated("Platform callback")
                                override fun onError(id: String?) {
                                    if (id == token.toString()) failed = true
                                }
                            }
                        )
                        offline = engine.setVoice(voice) == TextToSpeech.SUCCESS
                    }
                }
            }
    }

    fun begin(onSpeaker: Boolean) {
        speaker = onSpeaker
        fallback = !offline
        if (speaker) runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, loud, 0) }
    }

    val kind
        get() = if (speaker) "speaker" else if (fallback) "bundled" else "tts"

    fun speak(prompt: RoomPrompt) {
        cancel()
        done = false
        failed = false
        fallbackAt = 0.0
        startNanos = 0
        endNanos = 0
        if (
            !fallback &&
                offline &&
                tts?.speak(prompt.text, TextToSpeech.QUEUE_FLUSH, Bundle(), token.toString()) ==
                    TextToSpeech.SUCCESS
        )
            return
        bundled(prompt)
    }

    private fun bundled(prompt: RoomPrompt) {
        fallback = true
        done = false
        val next = MediaPlayer()
        player = next
        val current = token
        next.setAudioAttributes(attributes)
        app.assets.openFd("room-prompts/p" + prompt.number + ".mp3").use {
            next.setDataSource(it.fileDescriptor, it.startOffset, it.length)
        }
        next.setOnCompletionListener {
            if (current == token) {
                endNanos = System.nanoTime()
                done = true
            }
        }
        next.setOnErrorListener { _, _, _ ->
            if (current == token) failed = true
            true
        }
        next.prepare()
        next.start()
        startNanos = System.nanoTime()
    }

    fun finished(prompt: RoomPrompt, elapsed: Double): Boolean {
        if (failed || (!done && elapsed - fallbackAt > 12.0)) {
            check(player == null) { "Could not play the instruction. Check your media output." }
            cancel()
            failed = false
            fallbackAt = elapsed
            bundled(prompt)
        }
        return done
    }

    fun cancel() {
        token++
        tts?.stop()
        player?.release()
        player = null
    }

    override fun close() {
        cancel()
        tts?.shutdown()
        if (speaker && audio.getStreamVolume(AudioManager.STREAM_MUSIC) == loud)
            runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, original, 0) }
    }
}
