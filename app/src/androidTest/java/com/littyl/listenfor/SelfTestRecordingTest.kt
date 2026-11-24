package com.littyl.listenfor

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SelfTestRecordingTest {
    @Test
    fun joinsExistingSampleClockAndCapsLastPacket() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = Files.createTempDirectory(context.cacheDir.toPath(), "recording-test").toFile()
        try {
            val writer =
                TestRecording(
                    File(root, "pending").apply { mkdir() },
                    32000,
                    Session(0, 1000),
                    CaptureRoute("Built-in mic", "VOICE_RECOGNITION", 48000, false),
                    MediaOutput("Speaker", false),
                    1,
                )
            fun row(end: Long) =
                TraceRow(
                    end,
                    1000 + end * 1000 / RATE,
                    "Knock",
                    .75f,
                    .8,
                    .9f,
                    "candidate",
                    1,
                    true,
                    null,
                )
            val block = ShortArray(RATE) { 100 }
            assertTrue(writer.append(block, listOf(row(32000), row(32320))))
            writer.auditOutput { MediaOutput("Headphones", true) }
            repeat(SELF_TEST_SECONDS - 2) { assertTrue(writer.append(block, emptyList())) }
            val limit = RATE * SELF_TEST_SECONDS
            assertFalse(
                writer.append(
                    ShortArray(RATE + 23) { -200 },
                    listOf(row(32000L + limit), row(32001L + limit)),
                )
            )
            val dir = writer.finish("limit", "fixture")
            val json = JSONObject(File(dir, "session.json").readText())
            val events = json.getJSONArray("events")
            assertEquals(2, events.length())
            assertEquals(320, events.getJSONObject(0).getInt("endSample"))
            assertEquals(3020L, events.getJSONObject(0).getLong("timeMs"))
            assertEquals(3000L, json.getLong("startTimeMs"))
            assertEquals(limit, events.getJSONObject(1).getInt("endSample"))
            assertEquals(limit, json.getInt("sampleCount"))
            assertEquals(200, json.getInt("inputPeakPcm16"))
            assertTrue(json.getBoolean("bluetoothOutputActive"))
            val wav = File(dir, "recording.wav")
            assertEquals(44L + 2L * limit, wav.length())
            RandomAccessFile(wav, "r").use {
                val header = ByteArray(44)
                it.readFully(header)
                assertEquals(
                    limit * 2,
                    ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getInt(40),
                )
                it.seek(it.length() - 2)
                assertEquals(-200, java.lang.Short.reverseBytes(it.readShort()).toInt())
            }
        } finally {
            root.deleteRecursively()
        }
    }
}
