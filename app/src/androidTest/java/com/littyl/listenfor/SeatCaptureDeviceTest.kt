package com.littyl.listenfor

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SeatCaptureDeviceTest {
    private val app
        get() = InstrumentationRegistry.getInstrumentation().targetContext.engine

    @Test
    fun partialRoomExportsNativeStereoAndExactlyTheDetectorSamples() {
        val root = File(app.cacheDir, "qa-room-" + UUID.randomUUID())
        val room = RoomChecks(app, root)
        val route = CaptureRoute("Built-in mic", "VOICE_RECOGNITION", 48000, false, 2, 8)
        val native = ShortArray(4800) { (it % 3000).toShort() }
        val mono = ShortArray(800) { (it - 400).toShort() }
        try {
            room.request(RoomSetup("Both", "Desk", "far"), false)
            for (i in 0..19) {
                val end = (i + 1) * 800L
                val frames =
                    if (i == 19)
                        listOf(
                            Decision(
                                15712,
                                floatArrayOf(),
                                emptyList(),
                                floatArrayOf(.1f, .2f),
                                doubleArrayOf(.7, .9),
                                1,
                            )
                        )
                    else emptyList()
                room.packet(
                    native,
                    native.size,
                    mono,
                    end - 800,
                    frames,
                    List(5) { MotionBin(i * 5L + it, .02f, it == 2) },
                    route,
                )
            }
            room.finish()
            val dir = room.sessions().single()
            assertEquals(1.0, dir.manifest().getDouble("duration_s"), 0.0)
            assertEquals(1, dir.array("prompts.json").size)
            assertEquals(
                dir.array("prompts.json").single().getString("id"),
                dir.array("result.json").single().getString("id"),
            )
            assertEquals(101, File(dir, "sensors.csv").readLines().size)
            assertEquals(
                .982,
                JSONObject(File(dir, "detector.jsonl").readText()).getDouble("t_s"),
                0.0,
            )
            val bytes = File(dir, "audio_raw.wav").readBytes()
            assertArrayEquals(wavHeader(96000, 48000, 2), bytes.copyOfRange(0, 44))
            assertArrayEquals(
                ShortArray(16000) { mono[it % 800] },
                readExample(File(dir, "audio_16k.wav")),
            )
            val zip = room.archive(dir)
            java.util.zip.ZipFile(zip).use { z ->
                assertEquals(8, z.size())
                for (f in dir.listFiles()!!) assertArrayEquals(
                    f.readBytes(),
                    z.getInputStream(z.getEntry(dir.name + "/" + f.name)).readBytes(),
                )
            }
            zip.delete()
        } finally {
            room.finish()
            root.deleteRecursively()
        }
    }

    @Test
    fun interruptedAudioRecoversToItsSharedPrefix() {
        val dir =
            java.nio.file.Files.createTempDirectory(app.cacheDir.toPath(), "partial-room").toFile()
        try {
            val route = CaptureRoute("Built-in", "VOICE_RECOGNITION", 48000, false, 2)
            File(dir, "device.json").json(route.device(app))
            WaveStream(File(dir, "audio_raw.wav"), 48000, 2).use {
                it.append(ShortArray(9600), 9600)
            }
            WaveStream(File(dir, "audio_16k.wav"), RATE, 1).use { it.append(ShortArray(800), 800) }
            File(dir, "sensors.csv").writeText("t_s,accel_mag_max,touched\n0.0,0.3,1\n")
            File(dir, "detector.jsonl").writeText("{")
            val prompt =
                JSONObject()
                    .put("id", "p1")
                    .put("kind", "walk")
                    .put("prompt_start_s", 0)
                    .put("prompt_end_s", 0)
            File(dir, ".checkpoint")
                .json(
                    JSONObject()
                        .put("prompts", org.json.JSONArray())
                        .put("result", org.json.JSONArray())
                        .put(
                            "manifest",
                            JSONObject()
                                .put("sounds_selected", org.json.JSONArray(listOf("knock")))
                                .put("profiles", org.json.JSONArray()),
                        )
                        .put("active", prompt)
                )
            recoverRoom(dir)
            assertEquals(.05, dir.manifest().getDouble("duration_s"), 0.0)
            assertEquals(44L + 4800 * 2, File(dir, "audio_raw.wav").length())
            assertEquals(.05, dir.array("prompts.json").single().getDouble("window_end_s"), 0.0)
            assertEquals(6, File(dir, "sensors.csv").readLines().size)
            assertTrue(File(dir, "detector.jsonl").readText().isEmpty())
            assertFalse(File(dir, ".checkpoint").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun selectedMissSurvivesRenameAndNoneKeepsNoAudio() = runBlocking {
        val id = UUID.randomUUID().toString()
        val name = "Quiet " + id.take(6)
        val renamed = "Renamed " + id.take(6)
        val sample = ShortArray(2 * RATE) { (it % 3000).toShort() }
        val frame =
            Decision(
                9000,
                floatArrayOf(),
                emptyList(),
                floatArrayOf(.58f, .09f),
                doubleArrayOf(.77, .90),
                1,
            )
        val held = FrozenSound(sample, 1000, listOf(frame))
        val at = System.currentTimeMillis()
        app.listening.hold(id, held)
        try {
            app.listening.saveMiss(id, name, at, listOf(2000 until 10000), false, true)
            val profile = app.profiles.info(name)!!
            val dir = File(app.filesDir, "positive-examples/" + profile.id)
            val wav = File(dir, "$id/example_1.wav")
            assertArrayEquals(sample.copyOfRange(2000, 10000), readExample(wav))
            val row =
                JSONObject(File(app.filesDir, "field-test/session-$at.jsonl").readLines().last())
            assertEquals(
                .58,
                row.getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("scores")
                    .getDouble("Knock"),
                1e-6,
            )
            app.profiles.setOffset(name, -.05f)
            app.profiles.manage(name, renamed)
            assertEquals(-.05f, Profiles(app).offset(renamed), 0f)
            assertEquals(profile.id, Profiles(app).soundId(renamed))
            val second = UUID.randomUUID().toString()
            app.listening.hold(second, held)
            app.listening.saveMiss(second, "", at + 1, emptyList(), false, false)
            assertFalse(app.listening.hasHeld(second))
            assertFalse(File(dir, second).exists())
            assertFalse(File(app.filesDir, "missed/$second.wav").exists())
            assertEquals(1, dir.walk().count { it.extension == "wav" })
            for (n in detectableSounds) {
                val old = app.profiles.offset(n)
                try {
                    app.profiles.setOffset(n, .05f)
                    assertEquals(.05f, Profiles(app).offset(n), 0f)
                } finally {
                    app.profiles.setOffset(n, old)
                }
            }
        } finally {
            for (n in listOf(name, renamed)) if (app.profiles.info(n) != null)
                app.profiles.manage(n, null)
        }
    }
}
