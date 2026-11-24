package com.littyl.listenfor

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.*
import android.os.Build
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Owns the one recorder shared by teaching and the foreground service. Never sets an output route.
 */
internal class PhoneMicrophone(private val context: Context) {
    private val owner = Mutex()
    private val audio = context.getSystemService(AudioManager::class.java)

    private fun permitted() =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    suspend fun read(
        ready: () -> Unit,
        audit: ((CaptureRoute) -> Unit)? = null,
        raw: ((ShortArray, Int, Long) -> Unit)? = null,
        packet: (ShortArray) -> Boolean,
    ) =
        withContext(Dispatchers.IO) {
            owner.withLock {
                check(permitted()) { "Allow microphone access in Android settings and try again." }
                val mic =
                    audio.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC
                    }
                check(mic != null) { "Phone microphone unavailable. Listening stopped." }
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
                            }
                        }
                        .firstOrNull() ?: error("Cannot open the phone microphone. Try again.")
                try {
                    check(audio.mode == AudioManager.MODE_NORMAL) {
                        "A call or communication app is using audio. Try again afterwards."
                    }
                    check(recorder.setPreferredDevice(mic)) {
                        "Cannot select the phone microphone. Listening stopped."
                    }
                    recorder.startRecording()
                    val route = recorder.routedDevice
                    check(route?.type == AudioDeviceInfo.TYPE_BUILTIN_MIC) {
                        "Audio is routed away from the phone microphone. Listening stopped."
                    }
                    check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        "Microphone did not start."
                    }
                    val hz = recorder.sampleRate
                    val resampler = Resampler(hz)
                    val channels = recorder.channelCount
                    val input = ShortArray(hz / 20 * channels)
                    val stamp = AudioTimestamp()
                    var consumed = 0L
                    var lastAudit = -1000L
                    Log.i(
                        "ListenForMic",
                        "start route=TYPE_BUILTIN_MIC id=${route!!.id} mode=${audio.mode} source=$source hz=$hz",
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
                    audit?.invoke(initialRoute)
                    ready()
                    while (currentCoroutineContext().isActive) {
                        val n = recorder.read(input, 0, input.size)
                        check(n > 0) { "Microphone capture was interrupted. Start again." }
                        consumed += n / channels
                        check(
                            recorder.routedDevice?.id == route.id &&
                                audio.mode == AudioManager.MODE_NORMAL
                        ) {
                            "The phone microphone route or audio mode changed. Listening stopped."
                        }
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastAudit >= 200) {
                            check(permitted()) {
                                "Microphone permission was removed. Allow access and start again."
                            }
                            val silent =
                                if (Build.VERSION.SDK_INT >= 29)
                                    recorder.activeRecordingConfiguration?.isClientSilenced
                                else null
                            val muted = audio.isMicrophoneMute
                            audit?.invoke(initialRoute.copy(silenced = if (muted) true else silent))
                            check(silent != true && !muted) {
                                "Microphone muted or in use by another app. Start again when it is available."
                            }
                            if (
                                recorder.getTimestamp(stamp, AudioTimestamp.TIMEBASE_MONOTONIC) ==
                                    AudioRecord.SUCCESS
                            )
                                check(
                                    stamp.framePosition - consumed <=
                                        recorder.bufferSizeInFrames + hz / 10
                                ) {
                                    "Microphone samples were lost. Start a new listening session."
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
                        val mono =
                            if (channels == 1) input
                            else
                                ShortArray(n / channels) { i ->
                                    ((input[2 * i].toInt() + input[2 * i + 1]) / 2).toShort()
                                }
                        if (!packet(resampler.convert(mono, n / channels))) break
                    }
                } finally {
                    if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                        recorder.stop()
                    recorder.release()
                    Log.i("ListenForMic", "closed mode=${audio.mode}")
                }
            }
        }
}
