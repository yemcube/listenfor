package com.littyl.listenfor

import android.content.Intent
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.math.*
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class FieldDiagnosticsTest {
    @Test
    fun wrongAlertUsesEventWindowAndDiagnosticsSharesOnlyTaughtAudio() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.engine
        val id = UUID.randomUUID().toString()
        val name = "QA " + id.take(8)
        val now = System.currentTimeMillis()
        val root = File(app.filesDir, "field-test")
        val clip = ShortArray(WINDOW) { (9000 * sin(2.0 * PI * 827 * it / RATE)).toInt().toShort() }
        val draft = app.profiles.draft(id)
        val event = SoundEvent(name, 1, at = now, id = id)
        val hit =
            TraceRow(WINDOW.toLong(), now, name, .99f, TONAL_CUT, .99f, "alert", 1, true, id)
        val old = hit.copy(timeMs = now - 2 * 3600000 - 1000, kind = "candidate")
        val actual =
            FieldClip(
                "wrong-alert",
                now,
                now,
                WINDOW + 8000L,
                clip + ShortArray(8000),
                listOf(hit),
                CaptureRoute("Built-in", "VOICE_RECOGNITION", 48000, false),
                1,
                event,
            )
        try {
            for (i in 1..3) saveWav(File(draft, "$i.wav"), clip)
            app.profiles.commit(id, name, false)
            app.field.log(now, listOf(old, hit))
            app.field.save(actual)
            val negative = app.profiles.info(name)!!.wrong.single()
            assertArrayEquals(clip, readExample(File(draft, negative)))
            val chooser = app.field.diagnostics()
            @Suppress("DEPRECATION")
            val share = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
            assertEquals(Intent.ACTION_SEND, share.action)
            assertTrue(share.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            @Suppress("DEPRECATION") val uri = share.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!
            val contents = mutableMapOf<String, ByteArray>()
            ZipInputStream(app.contentResolver.openInputStream(uri)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    contents[entry.name] = zip.readBytes()
                }
            }
            val recent =
                contents
                    .getValue("detector.jsonl")
                    .decodeToString()
                    .lineSequence()
                    .filter { it.isNotEmpty() }
                    .map { JSONObject(it) }
                    .filter { it.optString("eventId") == id }
                    .toList()
            assertEquals(listOf("alert"), recent.map { it.getString("kind") })
            assertTrue(
                JSONObject(contents.getValue("device.json").decodeToString()).has("androidApi")
            )
            val metadata = JSONArray(contents.getValue("profiles.json").decodeToString())
            assertTrue(
                (0 until metadata.length()).any {
                    metadata.getJSONObject(it).getString("name") == name
                }
            )
            for (i in 1..3) assertArrayEquals(
                File(draft, "$i.wav").readBytes(),
                contents["examples/${draft.name}/$i.wav"],
            )
            assertTrue(
                contents.keys
                    .filter { it.endsWith(".wav") }
                    .all { it.matches(Regex("examples/[^/]+/[123]\\.wav")) }
            )
        } finally {
            if (name in app.profiles.names.value) app.profiles.manage(name, null)
            File(root, "session-$now.jsonl").delete()
            root
                .listFiles()
                .orEmpty()
                .filter { it.name.startsWith("$now-wrong-alert-") }
                .forEach { it.deleteRecursively() }
        }
    }
}
