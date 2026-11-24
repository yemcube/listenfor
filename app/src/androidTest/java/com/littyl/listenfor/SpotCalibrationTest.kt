package com.littyl.listenfor

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.file.Files
import java.util.UUID
import java.util.zip.ZipInputStream
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class SpotCalibrationTest {
    @Test
    fun bothSpotCutsMatchPythonAndSurviveReload() {
        val runner = InstrumentationRegistry.getInstrumentation()
        val app = runner.targetContext.engine
        val root = Files.createTempDirectory(app.cacheDir.toPath(), "spot-replay").toFile()
        val handles = mutableListOf<String>()
        try {
            ZipInputStream(runner.context.assets.open("roomcheck.zip")).use { zip ->
                while (true) {
                    val member = zip.nextEntry ?: break
                    val target = File(root, member.name.substringAfter('/')).canonicalFile
                    require(target.toPath().startsWith(root.canonicalFile.toPath()))
                    target.parentFile!!.mkdirs()
                    target.outputStream().use { zip.copyTo(it) }
                }
            }
            val ids = JSONArray()
            for (k in listOf("front", "chime")) {
                val name = "QA-" + UUID.randomUUID().toString().take(12)
                val pcm = (1..3).map { readExample(File(root, "profiles/$k/example_$it.wav")) }
                app.profiles.positive(name, k == "front", "enrollment", pcm, true)
                handles.add(name)
                ids.put(app.profiles.soundId(name))
            }
            File(root, "manifest.json").json(root.manifest().put("sounds_selected", ids))
            val report = scoreSpot(app, root, true)
            val reloaded = DoorProfiles(app).apply { refresh() }
            for ((i, name) in handles.withIndex()) {
                val saved = reloaded.current.getValue(name)
                val row = report.getJSONObject(name)
                assertEquals("Tuned for Synthetic seat", row.getString("status"))
                assertEquals("Synthetic seat", saved.spot)
                assertEquals(listOf(.2023034542798996, .1469622105360031)[i], saved.soft, 1e-7)
                assertEquals(
                    listOf(.4046069085597992, .2939244210720062)[i],
                    saved.profile.threshold,
                    1e-7,
                )
            }
        } finally {
            handles.forEach { app.profiles.manage(it, null) }
            root.deleteRecursively()
        }
    }
}
