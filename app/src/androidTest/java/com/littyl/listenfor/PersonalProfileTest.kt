package com.littyl.listenfor

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PersonalProfileTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val pcm by lazy {
        val bytes = runner.context.assets.open("conformance-v2-alerts.wav").use { it.readBytes() }
        val words =
            ByteBuffer.wrap(bytes, 44, bytes.size - 44)
                .order(ByteOrder.LITTLE_ENDIAN)
                .asShortBuffer()
        ShortArray(words.remaining()).also { words.get(it) }
    }

    @Test
    fun everyPersonalHopMatchesPythonWithQuietQueryAndNegativeFeedback() {
        val fixtures =
            JSONArray(
                runner.context.assets.open("personal-v4.json").bufferedReader().use {
                    it.readText()
                }
            )
        val generic =
            JSONObject(
                    runner.context.assets.open("conformance-v2-alerts.json").bufferedReader().use {
                        it.readText()
                    }
                )
                .getJSONArray("frames")
        for (i in 0 until fixtures.length()) {
            val fixture = fixtures.getJSONObject(i)
            val print =
                soundPrint(
                    pcm.copyOfRange(fixture.getInt("start"), fixture.getInt("end")),
                    fixture.getBoolean("knock"),
                )
            for (rejected in listOf(false, true)) {
                val expected = fixture.getJSONArray(if (rejected) "rejected" else "scores")
                val personal = PersonalDetector()
                val profile =
                    PersonalSound(
                        "Front",
                        listOf(print),
                        if (rejected) listOf(print) else emptyList(),
                    )
                val state = AlertState()
                var alerts = 0
                for (h in 0 until expected.length()) {
                    val end = (WINDOW + h * HOP).toLong()
                    val g = generic.getJSONObject(h).getJSONArray("scores").getDouble(0).toFloat()
                    val frame =
                        Decision(
                            end,
                            FloatArray(10),
                            emptyList(),
                            floatArrayOf(g, 0f),
                            doubleArrayOf(.8, .9),
                            1,
                        )
                    val query = FloatArray(WINDOW) { (pcm[h * HOP + it].toInt() / 4) / 32768f }
                    val result = personal.extend(frame, query, listOf(profile))
                    val score = expected.getDouble(h)
                    assertEquals(
                        "profile $i hop $h feedback $rejected",
                        score,
                        result.scores.last().toDouble(),
                        1e-5,
                    )
                    val fire = state.update(end, score.toFloat(), profile.threshold)
                    assertEquals(fire, result.heard.any { it.fire })
                    if (fire) alerts++
                }
                assertEquals(!rejected, alerts > 0)
            }
        }
    }

    @Test
    fun migrationReplacementFailureRestartRenameForgetAndSeveralProfiles() {
        val root =
            File(runner.targetContext.cacheDir, UUID.randomUUID().toString()).apply { mkdirs() }
        val context =
            object : ContextWrapper(runner.targetContext) {
                override fun getFilesDir() = root

                override fun getSharedPreferences(name: String, mode: Int) =
                    baseContext.getSharedPreferences(root.name + name, mode)
            }
        try {
            val clip = pcm.copyOfRange(96000, 148000)
            fun stage(store: Profiles, count: Int): String {
                val id = UUID.randomUUID().toString()
                for (i in 1..count) saveWav(File(store.draft(id), "$i.wav"), clip)
                return id
            }
            val legacy = "Old bell"
            val old = File(root, "examples/" + UUID.nameUUIDFromBytes(legacy.toByteArray()))
            for (i in 1..3) saveWav(File(old, "$i.wav"), clip)
            File(old, "label.txt").writeText(legacy)
            context
                .getSharedPreferences("profiles", 0)
                .edit()
                .putStringSet("custom", setOf("Incomplete"))
                .commit()
            var store = Profiles(context)
            assertEquals(legacy, store.models().single().name)
            assertTrue("Incomplete" in store.disabled.value)
            assertTrue(store.info("Incomplete")!!.needsExamples)
            val draft = stage(store, 2)
            try {
                store.commit(draft, legacy, false)
                fail("Incomplete replacement accepted")
            } catch (_: IOException) {}
            saveWav(File(store.draft(draft), "3.wav"), clip)
            val full = Profiles(context) { _, _ -> throw IOException("ENOSPC") }
            try {
                full.commit(draft, legacy, false)
                fail("Full storage reported success")
            } catch (_: IOException) {}
            assertTrue(old.isDirectory)
            assertTrue(Profiles(context).models().single().enrolled.size == 3)
            store.commit(draft, legacy, false)
            store.commit(draft, legacy, false)
            val event = UUID.randomUUID().toString()
            store.negative(legacy, event, clip)
            store.negative(legacy, event, clip)
            assertEquals(1, store.models().single().wrong.size)
            store.commit(stage(store, 3), legacy, false)
            store.enable(legacy, false)
            store.manage(legacy, "Kitchen")
            store = Profiles(context)
            assertTrue("Kitchen" in store.disabled.value)
            assertEquals(1, store.models().single().wrong.size)
            store.commit(stage(store, 3), "Porch", false)
            assertEquals(setOf("Kitchen", "Porch"), store.models().map { it.name }.toSet())
            store.manage("Kitchen", null)
            assertEquals("Porch", Profiles(context).models().single().name)
            assertFalse(old.exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
