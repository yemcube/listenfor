package com.littyl.listenfor

import android.Manifest
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Dev tool for tools/asus/mic-probe.sh, skipped in normal test runs. Prints what the emulator's
 * microphone hears, one line per second, so audio routing can be checked with numbers.
 */
@RunWith(AndroidJUnit4::class)
class MicProbe {
    @Test
    @Suppress("MissingPermission")
    fun levels() {
        val seconds =
            InstrumentationRegistry.getArguments().getString("probeSeconds")?.toIntOrNull()
        assumeTrue("run through mic-probe.sh", seconds != null)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.grantRuntimePermission(
            instrumentation.targetContext.packageName,
            Manifest.permission.RECORD_AUDIO,
        )
        fun say(line: String) =
            instrumentation.sendStatus(0, Bundle().apply { putString("stream", "$line\n") })
        fun dbfs(v: Double) = 20 * log10(v.coerceAtLeast(1.0) / 32768.0)

        // A visible activity, so Android does not hand a background process silence.
        ActivityScenario.launch(MainActivity::class.java).use {
            val rate = 16_000
            val min =
                AudioRecord.getMinBufferSize(
                    rate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                )
            val recorder =
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    rate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(min * 2, rate),
                )
            try {
                recorder.startRecording()
                say("probe: recording ${seconds}s")
                val block = ShortArray(rate)
                var loudest = 0
                repeat(seconds!!) { second ->
                    var filled = 0
                    while (filled < block.size) {
                        val n = recorder.read(block, filled, block.size - filled)
                        check(n > 0) { "read failed: $n" }
                        filled += n
                    }
                    val peak = block.maxOf { abs(it.toInt()) }
                    val rms = sqrt(block.sumOf { it.toDouble() * it } / block.size)
                    loudest = maxOf(loudest, peak)
                    say(
                        String.format(
                            Locale.ROOT,
                            "probe: second %d rms %.1f dBFS peak %.1f dBFS",
                            second + 1,
                            dbfs(rms),
                            dbfs(peak.toDouble()),
                        )
                    )
                }
                say(String.format(Locale.ROOT, "probe: max peak %.1f dBFS", dbfs(loudest.toDouble())))
            } finally {
                recorder.release()
            }
        }
    }
}
