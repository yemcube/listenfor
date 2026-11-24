package com.littyl.listenfor

import androidx.test.platform.app.InstrumentationRegistry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ConformanceTest {
    @Test fun originalFixture() = checkFixture("conformance")

    @Test fun positiveFixture() = checkFixture("conformance-v2-alerts")

    private fun checkFixture(name: String) {
        val test = InstrumentationRegistry.getInstrumentation()
        val assets = test.context.assets
        val trace = JSONObject(assets.open("$name.json").bufferedReader().use { it.readText() })
        val frames = trace.getJSONArray("frames")
        val wav = assets.open("$name.wav").use { it.readBytes() }
        // Both reference fixtures have a canonical 44-byte PCM16 WAV header.
        val pcm =
            ByteBuffer.wrap(wav, 44, wav.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val chunks = intArrayOf(1, 701, WINDOW + HOP + 13, 79, 2560, 4111)
        val buffer = ShortArray(chunks.max())
        for ((level, sensitivity) in sensitivityNames.withIndex()) {
            val events = trace.getJSONObject("events").getJSONArray(sensitivity)
            var chunk = 0
            var frame = 0
            var fired = 0
            pcm.rewind()
            ModelDetector(test.targetContext) { level }
                .use { detector ->
                    while (pcm.hasRemaining()) {
                        val count = minOf(chunks[chunk++ % chunks.size], pcm.remaining())
                        pcm.get(buffer, 0, count)
                        detector.feed(buffer, count) { decision ->
                            val row = frames.getJSONObject(frame++)
                            val tag = "$name $sensitivity at ${decision.end}"
                            assertEquals(tag, row.getLong("end"), decision.end)
                            for ((key, actual) in
                                listOf("raw" to decision.raw, "scores" to decision.scores)) {
                                val expected = row.getJSONArray(key)
                                assertEquals(tag, expected.length(), actual.size)
                                for (i in actual.indices) {
                                    assertEquals(
                                        "$tag $key[$i]",
                                        expected.getDouble(i),
                                        actual[i].toDouble(),
                                        .001,
                                    )
                                }
                            }
                            for (hit in decision.heard.filter { it.fire }) {
                                val event = events.getJSONObject(fired++)
                                assertEquals(tag, event.getString("label"), hit.name.lowercase())
                                assertEquals(tag, event.getLong("sample"), decision.end)
                                assertEquals(
                                    tag,
                                    event.getDouble("score"),
                                    hit.confidence.toDouble(),
                                    .001,
                                )
                            }
                        }
                    }
                }
            assertEquals(frames.length(), frame)
            assertEquals(events.length(), fired)
        }
    }
}
