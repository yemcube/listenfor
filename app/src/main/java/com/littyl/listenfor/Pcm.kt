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
    var totalWritten = 0L
        private set

    @Synchronized
    fun append(input: ShortArray, count: Int) {
        totalWritten += count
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
    fun snapshot(limit: Int = capacity): ShortArray {
        val size = min(this.size, limit)
        val start = (cursor - size + capacity) % capacity
        val first = min(size, capacity - start)
        return ShortArray(size).also { out ->
            samples.copyInto(out, 0, start, start + first)
            samples.copyInto(out, first, 0, size - first)
        }
    }
}

/** Rational sample clock with one sample of interpolation history across input packets. */
internal class Resampler(private val rate: Int) {
    // Low-pass before decimation. The doubled history keeps each FIR read contiguous.
    private val filter =
        if (rate <= RATE) DoubleArray(0)
        else {
            val cutoff = 0.46 * RATE / rate
            DoubleArray(63) { i ->
                    val distance = i - 31
                    val sinc =
                        if (distance == 0) 2 * cutoff
                        else sin(2 * PI * cutoff * distance) / (PI * distance)
                    sinc * (.5 - .5 * cos(2 * PI * i / 62))
                }
                .also { taps ->
                    val sum = taps.sum()
                    for (i in taps.indices) taps[i] /= sum
                }
        }
    private val history = ShortArray(filter.size * 2)
    private var cursor = 0
    private var previous = 0.0

    private fun keep(value: Short) {
        if (filter.isEmpty()) return
        history[cursor] = value
        history[cursor + filter.size] = value
        if (++cursor == filter.size) cursor = 0
    }

    private fun lowPass(value: Short): Double {
        if (filter.isEmpty()) return value.toDouble()
        var sample = 0.0
        for (i in filter.indices) sample += filter[i] * history[cursor + i]
        return sample
    }

    private var inputIndex = 0L
    private var next = 0L
    private var scratch = ShortArray(0)
    private var shared = ShortArray(0)

    fun convert(input: ShortArray, count: Int): ShortArray {
        if (rate == RATE) return input.copyOf(count)
        val written = resample(input, count)
        return scratch.copyOf(written)
    }

    /** The returned buffer is overwritten by the next call. The capture loop's consumers copy. */
    fun convertReusing(input: ShortArray, count: Int): ShortArray {
        if (rate == RATE) {
            if (shared.size != count) shared = ShortArray(count)
            input.copyInto(shared, 0, 0, count)
        } else {
            val written = resample(input, count)
            if (shared.size != written) shared = ShortArray(written)
            scratch.copyInto(shared, 0, 0, written)
        }
        return shared
    }

    private fun resample(input: ShortArray, count: Int): Int {
        val needed = (count.toLong() * RATE / rate).toInt() + 2
        if (scratch.size < needed) scratch = ShortArray(needed)
        val output = scratch
        var written = 0
        for (i in 0 until count) {
            keep(input[i])
            val now = inputIndex * RATE
            // Filter only the inputs an output reads: this one, or the next with a share of this one.
            // At 48 kHz every output falls exactly on an input, which skips two inputs in three.
            if (next < now + RATE) {
                val sample = lowPass(input[i])
                while (next <= now) {
                    val earlier = (now - next).toDouble() / RATE
                    output[written++] =
                        (sample + earlier * (previous - sample))
                            .roundToInt()
                            .coerceIn(-32768, 32767)
                            .toShort()
                    next += rate
                }
                previous = sample
            }
            inputIndex++
        }
        return written
    }
}

internal fun rms(samples: ShortArray): Double =
    if (samples.isEmpty()) 0.0
    else sqrt(samples.sumOf { it.toDouble() * it } / samples.size) / 32768

internal fun meterLevel(pcm: ShortArray) =
    ((20 * log10(rms(pcm).coerceAtLeast(1e-6)) + 65) / 65).coerceIn(0.0, 1.0).toFloat()

internal fun acceptableExample(samples: ShortArray): Boolean =
    samples.size in RATE / 3..3 * RATE &&
        rms(samples) >= .0015 &&
        samples.any { abs(it.toInt()) >= 260 }

internal fun wavHeader(sampleCount: Int, hz: Int = RATE, channels: Int = 1): ByteArray =
    ByteBuffer.allocate(44)
        .order(ByteOrder.LITTLE_ENDIAN)
        .put("RIFF".toByteArray())
        .putInt(36 + sampleCount * 2)
        .put("WAVEfmt ".toByteArray())
        .putInt(16)
        .putShort(1)
        .putShort(channels.toShort())
        .putInt(hz)
        .putInt(hz * channels * 2)
        .putShort((channels * 2).toShort())
        .putShort(16)
        .put("data".toByteArray())
        .putInt(sampleCount * 2)
        .array()

internal fun saveWav(file: File, pcm: ShortArray) {
    file.parentFile!!.mkdirs()
    val data = ByteBuffer.allocate(44 + pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
    data.put(wavHeader(pcm.size))
    data.asShortBuffer().put(pcm)
    val temp = File.createTempFile("pcm", ".tmp", file.parentFile)
    try {
        temp.outputStream().use { out ->
            out.write(data.array())
            out.fd.sync()
        }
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
