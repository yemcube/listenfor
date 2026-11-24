package com.littyl.listenfor

import android.media.MediaPlayer
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal data class Moment(val sample: Int, val strength: Double)

// Group nearby energy onsets so the three impacts of a knock can be reviewed together.
// Keep the strongest moments bounded even when a movie plays throughout the recording.
internal fun scanMoments(wav: File): List<Moment> {
    val frameSize = RATE / 50
    val bytes = ByteArray(frameSize * 2)
    val view = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
    val moments = mutableListOf<Moment>()
    var offset = 0
    var lastLoud = -RATE * 2
    var floor = 70.0
    var previous = 0.0
    wav.inputStream().buffered().use { input ->
        java.io.DataInputStream(input).use { data ->
            data.readFully(ByteArray(44))
            while (true) {
                try {
                    data.readFully(bytes)
                } catch (_: java.io.EOFException) {
                    break
                }
                var squares = 0.0
                var peak = 0
                for (i in 0 until frameSize) {
                    val value = view[i].toInt()
                    squares += value.toDouble() * value
                    peak = maxOf(peak, abs(value))
                }
                val rms = sqrt(squares / frameSize)
                val loud = rms > maxOf(120.0, 3.5 * floor)
                if (loud && offset - lastLoud > RATE) {
                    val strength = (rms + peak * .2) / maxOf(60.0, floor, previous)
                    moments.add(Moment(offset, strength))
                }
                if (loud) lastLoud = offset
                // A loud burst cannot immediately lift the noise floor above the next soft knock.
                floor += (rms - floor) * if (rms > floor) .003 else .08
                previous = rms
                offset += frameSize
            }
        }
    }
    return moments.sortedByDescending { it.strength }.take(36).sortedBy { it.sample }
}

@Composable
internal fun ReviewMoments(tests: SelfTests, id: String) {
    var expanded by rememberSaveable(id) { mutableStateOf(false) }
    var moments by remember(id) { mutableStateOf<List<Moment>?>(null) }
    var error by remember(id) { mutableStateOf("") }
    var playing by remember(id) { mutableStateOf<Int?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    fun stop() {
        player?.release()
        player = null
        playing = null
    }
    DisposableEffect(id) {
        onDispose {
            player?.release()
            player = null
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { stop() }
    LaunchedEffect(playing) {
        if (playing != null) {
            delay(3000)
            stop()
        }
    }
    Action(
        if (expanded) "Close sound review" else "Review sounds",
        R.drawable.ic_ear,
        ButtonKind.Secondary,
    ) {
        expanded = !expanded
        if (!expanded) stop()
    }
    if (!expanded) return
    LaunchedEffect(id) {
        if (moments == null)
            try {
                moments = withContext(Dispatchers.IO) { scanMoments(tests.wav(id)) }
            } catch (_: IOException) {
                error = "Could not read the recording."
            }
    }
    if (error.isNotEmpty()) Label(error, color = p.accent)
    when {
        moments == null && error.isEmpty() -> Label("Finding sounds…", color = p.muted)
        moments?.isEmpty() == true -> Label("No distinct sounds found.", color = p.muted)
    }
    for (moment in moments.orEmpty()) key(id, moment.sample) {
        var tag by remember { mutableStateOf(tests.tag(id, moment.sample)) }
        val seconds = moment.sample / RATE
        val stamp = "%d:%02d".format(seconds / 60, seconds % 60)
        Panel {
            Action(
                if (playing == moment.sample) "Stop at $stamp" else "Play $stamp",
                if (playing == moment.sample) R.drawable.ic_stop else R.drawable.ic_play,
                ButtonKind.Secondary,
            ) {
                val same = playing == moment.sample
                stop()
                if (!same) {
                    val next = MediaPlayer()
                    try {
                        next.setDataSource(tests.wav(id).path)
                        next.prepare()
                        next.seekTo(
                            maxOf(0, moment.sample * 1000L / RATE - 350),
                            MediaPlayer.SEEK_CLOSEST,
                        )
                        next.setOnCompletionListener { if (player === next) stop() }
                        next.start()
                        player = next
                        playing = moment.sample
                    } catch (_: IOException) {
                        next.release()
                        error = "Could not play this sound."
                    }
                }
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                for (label in listOf("Knock", "Bell", "Other")) {
                    Action(
                        label,
                        if (tag == label) R.drawable.ic_check else null,
                        ButtonKind.Link,
                        full = false,
                    ) {
                        tag = if (tag == label) null else label
                        tests.setTag(id, moment.sample, tag)
                    }
                }
            }
        }
    }
}
