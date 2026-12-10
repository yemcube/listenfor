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
import java.util.Locale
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
    Pace,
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
 * Notices a microphone delivering audio faster than it can be recorded, as a stuck driver does by
 * returning without waiting. Detection hears sped-up sound then, and the lost-samples check cannot tell.
 *
 * A false alarm costs a moment of deafness, so it is slow to speak: every one of [SLICES] ten-second
 * slices in a row has to run above [LIMIT] times real time. Samples that arrive after a gap in the
 * reading (a stall, Doze, the processor asleep) are the backlog, and are left out along with the gap.
 */
internal class PaceGuard(private val hz: Int) {
    private var last = -1L
    private var lastFrames = 0L
    private var settleUntil = 0L
    private var sliceNanos = 0L
    private var sliceFrames = 0L
    private var fastNanos = 0L
    private var fastFrames = 0L
    private var fastSlices = 0

    /**
     * Call after every read with the frames read in all and `elapsedRealtimeNanos`. Returns how many
     * times real time the audio ran, once that has lasted a minute, and otherwise 0.
     */
    fun observe(frames: Long, nanos: Long): Double {
        val took = nanos - last
        val got = frames - lastFrames
        val first = last < 0
        last = nanos
        lastFrames = frames
        if (first) return 0.0
        if (took > GAP) settleUntil = nanos + SETTLE
        if (nanos < settleUntil) return 0.0
        sliceNanos += took
        sliceFrames += got
        if (sliceNanos < SLICE) return 0.0
        if (sliceFrames * 1e9 > hz * LIMIT * sliceNanos) {
            fastNanos += sliceNanos
            fastFrames += sliceFrames
            fastSlices++
        } else clear()
        sliceNanos = 0
        sliceFrames = 0
        if (fastSlices < SLICES) return 0.0
        val rate = fastFrames * 1e9 / hz / fastNanos
        clear()
        return rate
    }

    private fun clear() {
        fastNanos = 0
        fastFrames = 0
        fastSlices = 0
    }

    private companion object {
        const val LIMIT = 1.1
        const val SLICES = 6
        const val SLICE = 10_000_000_000L
        const val GAP = 500_000_000L
        const val SETTLE = 2_000_000_000L
    }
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
                    val pace = PaceGuard(hz)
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
                        val fast = pace.observe(consumed, SystemClock.elapsedRealtimeNanos())
                        if (fast > 0) {
                            val found = "audio at %.2fx real time for a minute".format(Locale.US, fast)
                            Log.w("ListenForMic", "$found; reopening")
                            Crashes.note(context, "mic", found)
                            throw CaptureException(
                                CaptureFault.Pace,
                                "Microphone audio is arriving faster than real time.",
                            )
                        }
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
