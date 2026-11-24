package com.littyl.listenfor

import androidx.test.platform.app.InstrumentationRegistry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ConformanceTest {
    @Test
    fun balancedMatchesReferenceAtEveryHop() {
        val test = InstrumentationRegistry.getInstrumentation()
        val assets = test.context.assets
        val frames =
            JSONObject(assets.open("conformance.json").bufferedReader().use { it.readText() })
                .getJSONArray("frames")
        val wav = assets.open("conformance.wav").use { it.readBytes() }
        val pcm =
            ByteBuffer.wrap(wav, 44, wav.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val buffer = ShortArray(701)
        var index = 0
        ModelDetector(test.targetContext) { 1 }
            .use { detector ->
                while (pcm.hasRemaining()) {
                    val count = minOf(pcm.remaining(), buffer.size)
                    pcm.get(buffer, 0, count)
                    detector.feed(buffer, count) { decision ->
                        val row = frames.getJSONObject(index++)
                        val tag = "hop $index ending at ${decision.end}"
                        assertEquals(tag, row.getLong("end"), decision.end)
                        for (k in 0..1) {
                            assertEquals(
                                "$tag semantic $k",
                                row.getJSONArray("semantic").getDouble(k),
                                decision.semantic[k].toDouble(),
                                .015,
                            )
                        }
                        assertEquals(
                            "$tag knock gate",
                            row.getJSONArray("gate").getBoolean(0),
                            decision.evidence.rises.isNotEmpty(),
                        )
                        assertEquals(
                            "$tag bell gate",
                            row.getJSONArray("gate").getBoolean(1),
                            decision.evidence.tonal,
                        )
                        assertEquals(
                            "$tag pair",
                            row.getDouble("pair"),
                            decision.evidence.pair.toDouble(),
                            .00002,
                        )
                        val events = row.getJSONArray("events")
                        val fired = decision.heard.filter { it.fire }
                        assertEquals(tag, events.length(), fired.size)
                        fired.forEachIndexed { i, hit ->
                            val expected = events.getJSONObject(i)
                            assertEquals(tag, expected.getString("label"), hit.name.lowercase())
                            assertEquals(tag, expected.getLong("sample"), decision.end)
                            assertEquals(
                                tag,
                                expected.getDouble("score"),
                                hit.confidence.toDouble(),
                                .015,
                            )
                        }
                    }
                }
            }
        assertEquals(frames.length(), index)
    }
}
