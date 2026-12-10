package com.littyl.listenfor

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.*
import android.os.Build
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal enum class CaptureFault {
    Permission,
    NoMicrophone,
    CannotOpen,
    Call,
    Silenced,
    Route,
    Read,
    Overrun,
    Other,
}

internal class CaptureException(val fault: CaptureFault, message: String) :
    IllegalStateException(message)

/** Tests inject the failures that a real microphone only produces now and then. */
internal class CaptureProbe(
    val read: (Int) -> Int = { it },
    val silenced: () -> Boolean? = { null },
    val mode: () -> Int? = { null },
)

private fun ensure(ok: Boolean, fault: CaptureFault, message: () -> String) {
    if (!ok) throw CaptureException(fault, message())
}

/**
 * Owns the one recorder shared by teaching and the foreground service. Never sets an output route.
 */
internal class PhoneMicrophone(private val context: Context) {
    private val owner = Mutex()
    private val audio = context.getSystemService(AudioManager::class.java)

    @Volatile private var active: AudioRecord? = null
    @Volatile var probe: CaptureProbe? = null

    private fun permitted() =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    val inCall: Boolean
        get() = (probe?.mode?.invoke() ?: audio.mode) != AudioManager.MODE_NORMAL

    /** Unblocks a read that has stopped delivering; the capture loop then reports a read fault. */
    fun interrupt() {
        runCatching { active?.stop() }
    }

    @SuppressLint("MissingPermission")
    suspend fun read(
        ready: () -> Unit,
        audit: ((CaptureRoute) -> Unit)? = null,
        raw: ((ShortArray, Int, Long) -> Unit)? = null,
        // Called when Android silences or restores the input. Without it, silence is a failure.
        held: ((Pause?) -> Unit)? = null,
        packet: (ShortArray) -> Boolean,
    ) =
        withContext(Dispatchers.IO) {
            owner.withLock {
                ensure(permitted(), CaptureFault.Permission) {
                    "Allow microphone access in Android settings and try again."
                }
                val mic =
                    audio.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC
                    }
                if (mic == null)
                    throw CaptureException(
                        CaptureFault.NoMicrophone,
                        "Phone microphone unavailable.",
                    )
                ensure(!inCall, CaptureFault.Call) {
                    "A call or communication app is using audio. Try again afterwards."
                }
                val source =
                    if (
                        audio
                            .getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED)
                            .toBoolean()
                    )
                        MediaRecorder.AudioSource.UNPROCESSED
                    else MediaRecorder.AudioSource.VOICE_RECOGNITION
                val recorder =
                    (mic.sampleRates
                            .toList()
                            .filter { it in 16000..96000 }
                            .sortedBy { kotlin.math.abs(48000 - it) } + listOf(48000, 44100, RATE))
                        .distinct()
                        .asSequence()
                        .flatMap { hz ->
                            (if (
                                    raw != null &&
                                        (mic.channelCounts.isEmpty() ||
                                            mic.channelCounts.any { it >= 2 })
                                )
                                    listOf(
                                        AudioFormat.CHANNEL_IN_STEREO,
                                        AudioFormat.CHANNEL_IN_MONO,
                                    )
                                else listOf(AudioFormat.CHANNEL_IN_MONO))
                                .asSequence()
                                .map { hz to it }
                        }
                        .mapNotNull { (hz, mask) ->
                            val min =
                                AudioRecord.getMinBufferSize(
                                    hz,
                                    mask,
                                    AudioFormat.ENCODING_PCM_16BIT,
                                )
                            if (min <= 0) return@mapNotNull null
                            try {
                                AudioRecord.Builder()
                                    .setAudioSource(source)
                                    .setAudioFormat(
                                        AudioFormat.Builder()
                                            .setSampleRate(hz)
                                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                            .setChannelMask(mask)
                                            .build()
                                    )
                                    .setBufferSizeInBytes(maxOf(min * 2, hz))
                                    .build()
                            } catch (_: UnsupportedOperationException) {
                                null
                            } catch (_: IllegalArgumentException) {
                                null
                            }
                        }
                        .firstOrNull()
                        ?: throw CaptureException(
                            CaptureFault.CannotOpen,
                            "Cannot open the phone microphone. Try again.",
                        )
                val silencedByPolicy = AtomicBoolean()
                val rerouted = AtomicBoolean()
                var recording: AudioManager.AudioRecordingCallback? = null
                val routing = AudioRouting.OnRoutingChangedListener { rerouted.set(true) }
                try {
                    ensure(recorder.setPreferredDevice(mic), CaptureFault.CannotOpen) {
                        "Cannot select the phone microphone."
                    }
                    if (Build.VERSION.SDK_INT >= 29) {
                        val watch =
                            object : AudioManager.AudioRecordingCallback() {
                                override fun onRecordingConfigChanged(
                                    configs: MutableList<AudioRecordingConfiguration>
                                ) {
                                    configs
                                        .firstOrNull {
                                            it.clientAudioSessionId == recorder.audioSessionId
                                        }
                                        ?.let { silencedByPolicy.set(it.isClientSilenced) }
                                }
                            }
                        recorder.registerAudioRecordingCallback(Executor { it.run() }, watch)
                        recording = watch
                    }
                    recorder.addOnRoutingChangedListener(routing, null as android.os.Handler?)
                    recorder.startRecording()
                    ensure(
                        recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING,
                        CaptureFault.CannotOpen,
                    ) {
                        "Microphone did not start."
                    }
                    active = recorder
                    val route = recorder.routedDevice
                    if (route == null || route.type != AudioDeviceInfo.TYPE_BUILTIN_MIC)
                        throw CaptureException(
                            CaptureFault.Route,
                            "Audio is routed away from the phone microphone.",
                        )
                    val hz = recorder.sampleRate
                    val resampler = Resampler(hz)
                    val channels = recorder.channelCount
                    val input = ShortArray(hz / 20 * channels)
                    val mixed = if (channels == 1) input else ShortArray(input.size / channels)
                    val stamp = AudioTimestamp()
                    var consumed = 0L
                    var lastAudit = -1000L
                    var lastRouteCheck = SystemClock.elapsedRealtime()
                    var reported: Boolean? = null
                    var holding: Pause? = null
                    Log.i(
                        "ListenForMic",
                        "start route=TYPE_BUILTIN_MIC id=${route.id} mode=${audio.mode} source=$source hz=$hz",
                    )
                    val sourceName =
                        if (source == MediaRecorder.AudioSource.UNPROCESSED) "UNPROCESSED"
                        else "VOICE_RECOGNITION"
                    val initialRoute =
                        CaptureRoute(
                            route.description(),
                            sourceName,
                            hz,
                            null,
                            channels,
                            route.id,
                            source == MediaRecorder.AudioSource.UNPROCESSED,
                            audio.mode,
                            route.type,
                        )
                    if (Build.VERSION.SDK_INT >= 29)
                        silencedByPolicy.set(
                            recorder.activeRecordingConfiguration?.isClientSilenced == true
                        )
                    audit?.invoke(initialRoute)
                    ready()
                    while (currentCoroutineContext().isActive) {
                        var n = recorder.read(input, 0, input.size)
                        probe?.let { n = it.read(n) }
                        ensure(n > 0, CaptureFault.Read) {
                            "Microphone capture was interrupted ($n)."
                        }
                        consumed += n / channels
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastAudit >= 200) {
                            ensure(permitted(), CaptureFault.Permission) {
                                "Microphone permission was removed. Allow access and start again."
                            }
                            ensure(!inCall, CaptureFault.Call) {
                                "A call or communication app is using audio."
                            }
                            if (rerouted.getAndSet(false) || now - lastRouteCheck >= 5_000) {
                                lastRouteCheck = now
                                ensure(recorder.routedDevice?.id == route.id, CaptureFault.Route) {
                                    "The phone microphone route changed."
                                }
                            }
                            val muted = audio.isMicrophoneMute
                            val silent: Boolean? =
                                probe?.silenced?.invoke()
                                    ?: if (Build.VERSION.SDK_INT >= 29) silencedByPolicy.get() else null
                            val state = if (muted) true else silent
                            if (state != reported) {
                                reported = state
                                audit?.invoke(initialRoute.copy(silenced = state))
                            }
                            val pause =
                                if (muted) Pause.MicOff
                                else if (silent == true) Pause.MicTaken else null
                            if (pause != holding) {
                                holding = pause
                                Log.i("ListenForMic", "input held=$pause")
                                if (held != null) held(pause)
                                else
                                    ensure(pause == null, CaptureFault.Silenced) {
                                        "Microphone muted or in use by another app. Start again when it is available."
                                    }
                            }
                            if (
                                recorder.getTimestamp(stamp, AudioTimestamp.TIMEBASE_MONOTONIC) ==
                                    AudioRecord.SUCCESS
                            )
                                ensure(
                                    stamp.framePosition - consumed <=
                                        recorder.bufferSizeInFrames + hz / 10,
                                    CaptureFault.Overrun,
                                ) {
                                    "Microphone samples were lost."
                                }
                            lastAudit = now
                        }
                        currentCoroutineContext().ensureActive()
                        val captureEnd =
                            if (stamp.nanoTime > 0)
                                stamp.nanoTime +
                                    (consumed - stamp.framePosition) * 1_000_000_000L / hz
                            else System.nanoTime()
                        raw?.invoke(input, n, captureEnd)
                        if (channels != 1)
                            for (i in 0 until n / channels)
                                mixed[i] =
                                    ((input[2 * i].toInt() + input[2 * i + 1]) / 2).toShort()
                        if (!packet(resampler.convertReusing(mixed, n / channels))) break
                    }
                } finally {
                    active = null
                    recording?.let {
                        if (Build.VERSION.SDK_INT >= 29) recorder.unregisterAudioRecordingCallback(it)
                    }
                    recorder.removeOnRoutingChangedListener(routing)
                    runCatching {
                        if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                            recorder.stop()
                    }
                    recorder.release()
                    Log.i("ListenForMic", "closed mode=${audio.mode}")
                }
            }
        }
}
