package com.littyl.listenfor

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.*

internal class PcmRing(private val capacity: Int) {
    private val samples = ShortArray(capacity)
    private var cursor = 0
    private var size = 0

    @Synchronized
    fun append(input: ShortArray, count: Int) {
        var pos = max(0, count - capacity)
        while (pos < count) {
            val n = min(count - pos, capacity - cursor)
            input.copyInto(samples, cursor, pos, pos + n)
            cursor = (cursor + n) % capacity
            size = min(capacity, size + n)
            pos += n
        }
    }

    @Synchronized
    fun snapshot(): ShortArray {
        val start = (cursor - size + capacity) % capacity
        return ShortArray(size) { samples[(start + it) % capacity] }
    }
}

/** Rational sample clock with one sample of interpolation history across input packets. */
internal class Resampler(private val rate: Int) {
    private var previous: Short = 0
    private var inputIndex = 0L
    private var next = 0L

    fun convert(input: ShortArray, count: Int): ShortArray {
        if (rate == RATE) return input.copyOf(count)
        val output = ShortArray((count.toLong() * RATE / rate).toInt() + 2)
        var written = 0
        for (i in 0 until count) {
            val now = inputIndex * RATE
            while (next <= now) {
                val earlier = (now - next).toDouble() / RATE
                output[written++] =
                    (input[i] + earlier * (previous - input[i])).roundToInt().toShort()
                next += rate
            }
            previous = input[i]
            inputIndex++
        }
        return output.copyOf(written)
    }
}

internal fun rms(samples: ShortArray): Double =
    if (samples.isEmpty()) 0.0
    else sqrt(samples.sumOf { it.toDouble() * it } / samples.size) / 32768

internal fun acceptableExample(samples: ShortArray): Boolean =
    samples.size in RATE / 3..3 * RATE &&
        rms(samples) >= .0015 &&
        samples.any { abs(it.toInt()) >= 260 }

internal fun saveWav(file: File, pcm: ShortArray) {
    file.parentFile!!.mkdirs()
    val data = ByteBuffer.allocate(44 + pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
    data
        .put("RIFF".toByteArray())
        .putInt(36 + pcm.size * 2)
        .put("WAVEfmt ".toByteArray())
        .putInt(16)
        .putShort(1)
        .putShort(1)
        .putInt(RATE)
        .putInt(RATE * 2)
        .putShort(2)
        .putShort(16)
        .put("data".toByteArray())
        .putInt(pcm.size * 2)
    data.asShortBuffer().put(pcm)
    val temp = File.createTempFile("pcm", ".tmp", file.parentFile)
    try {
        temp.writeBytes(data.array())
        Files.move(
            temp.toPath(),
            file.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING,
        )
    } finally {
        temp.delete()
    }
}
