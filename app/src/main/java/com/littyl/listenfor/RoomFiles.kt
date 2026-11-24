package com.littyl.listenfor

import android.os.Build
import java.io.*
import java.nio.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.json.*

internal fun File.json(value: Any) {
    val tmp = File.createTempFile(".json-", ".tmp", parentFile)
    try {
        tmp.writeText(value.toString())
        Files.move(
            tmp.toPath(),
            toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING,
        )
    } finally {
        tmp.delete()
    }
}

internal fun CaptureRoute.device(app: ListenFor) =
    JSONObject()
        .put("manufacturer", Build.MANUFACTURER)
        .put("model", Build.MODEL)
        .put("android_release", Build.VERSION.RELEASE)
        .put("sdk", Build.VERSION.SDK_INT)
        .put("audio_source", source)
        .put("unprocessed_supported", unprocessed)
        .put("sample_rate_hz", rate)
        .put("channels", channels)
        .put("routed_input", JSONObject().put("type", type).put("id", inputId))
        .put("audio_mode", audioMode)
        .put("output_route_type", mediaOutput(app))

internal class WaveStream(file: File, private val rate: Int, private val channels: Int) :
    Closeable {
    private val output = RandomAccessFile(file, "rw")
    var samples = 0
        private set

    init {
        output.write(wavHeader(0, rate, channels))
    }

    fun append(pcm: ShortArray, n: Int) {
        val bytes = ByteBuffer.allocate(n * 2).order(ByteOrder.LITTLE_ENDIAN)
        bytes.asShortBuffer().put(pcm, 0, n)
        output.write(bytes.array())
        samples += n
    }

    override fun close() {
        try {
            output.seek(0)
            output.write(wavHeader(samples, rate, channels))
        } finally {
            output.close()
        }
    }
}

internal fun windowPcm(dir: File, prompt: JSONObject): ShortArray {
    val file = File(dir, "audio_16k.wav")
    val length = ((file.length() - 44) / 2).toInt()
    val start = Math.round(prompt.getDouble("window_start_s") * RATE).toInt().coerceIn(0, length)
    val end = Math.round(prompt.getDouble("window_end_s") * RATE).toInt().coerceIn(start, length)
    val bytes = ByteArray((end - start) * 2)
    RandomAccessFile(file, "r").use {
        it.seek(44L + start * 2L)
        it.readFully(bytes)
    }
    return ShortArray(end - start).also {
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it)
    }
}

internal fun JSONArray.objects() = List(length()) { getJSONObject(it) }

internal fun File.array(name: String) = JSONArray(File(this, name).readText()).objects()

internal fun File.manifest() = JSONObject(File(this, "manifest.json").readText())
