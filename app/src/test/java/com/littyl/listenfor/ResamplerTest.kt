package com.littyl.listenfor

import kotlin.math.*
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Test

class ResamplerTest {
    /** The 0.6.0 resampler, which filtered every input sample. */
    private fun reference(rate: Int, input: ShortArray): ShortArray {
        if (rate <= RATE && rate == RATE) return input.copyOf()
        val filter =
            if (rate <= RATE) DoubleArray(0)
            else {
                val cutoff = 0.46 * RATE / rate
                DoubleArray(63) { i ->
                        val d = i - 31
                        val sinc =
                            if (d == 0) 2 * cutoff else sin(2 * PI * cutoff * d) / (PI * d)
                        sinc * (.5 - .5 * cos(2 * PI * i / 62))
                    }
                    .also { taps ->
                        val sum = taps.sum()
                        for (i in taps.indices) taps[i] /= sum
                    }
            }
        val history = ShortArray(filter.size * 2)
        var cursor = 0
        var previous = 0.0
        var index = 0L
        var next = 0L
        val out = ArrayList<Short>()
        for (value in input) {
            var sample = value.toDouble()
            if (filter.isNotEmpty()) {
                history[cursor] = value
                history[cursor + filter.size] = value
                if (++cursor == filter.size) cursor = 0
                sample = 0.0
                for (i in filter.indices) sample += filter[i] * history[cursor + i]
            }
            val now = index * RATE
            while (next <= now) {
                val earlier = (now - next).toDouble() / RATE
                out.add(
                    (sample + earlier * (previous - sample))
                        .roundToInt()
                        .coerceIn(-32768, 32767)
                        .toShort()
                )
                next += rate
            }
            previous = sample
            index++
        }
        return out.toShortArray()
    }

    @Test
    fun skippingUnusedFilterOutputsChangesNoSample() {
        val random = Random(7)
        for (rate in listOf(8000, 22050, 32000, 44100, 48000, 96000)) {
            val input = ShortArray(rate * 2) { random.nextInt(-30000, 30000).toShort() }
            val expected = reference(rate, input)
            val stream = Resampler(rate)
            val actual = ArrayList<Short>()
            var at = 0
            while (at < input.size) {
                val n = min(input.size - at, 1 + random.nextInt(rate / 10))
                val packet = input.copyOfRange(at, at + n)
                actual.addAll(stream.convertReusing(packet, n).asList())
                at += n
            }
            assertArrayEquals("rate $rate", expected, actual.toShortArray())
        }
    }
}
