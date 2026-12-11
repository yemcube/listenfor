package com.littyl.listenfor

import android.util.AtomicFile
import java.io.*
import java.security.MessageDigest
import kotlinx.coroutines.flow.MutableStateFlow
import listenfor.v51.*
import org.json.*

internal data class DoorProfile(
    val fingerprint: String,
    val profile: Profile,
    val soft: Double,
    val spot: String = "",
    val version: String = "5.2",
    val seed: Int = 0,
) : Serializable

internal class DoorProfiles(private val app: ListenFor) {
    private fun asset(name: String) =
        app.assets.open("detector/$name.json").bufferedReader().use { JSONObject(it.readText()) }

    private val policy by lazy { asset("v5_1-policy") }
    private val tiers by lazy { asset("v5_2-policy") }
    val window
        get() = tiers.getInt("window_seconds")

    val layers by lazy {
        val head = asset("v5_1-signature-head")
        val kernels = head.getJSONArray("kernels")
        fun array(row: JSONArray) = DoubleArray(row.length()) { row.getDouble(it) }
        List(kernels.length()) { i ->
            val k = kernels.getJSONArray(i)
            Layer(
                Array(k.length()) { array(k.getJSONArray(it)) },
                array(head.getJSONArray("bias").getJSONArray(i)),
            )
        }
    }
    private val root = File(app.filesDir, "profiles-5.2")
    val progress = MutableStateFlow("")
    @Volatile
    var current: Map<String, DoorProfile> = emptyMap()
        private set

    private fun file(id: String) = AtomicFile(File(root, "$id.bin"))

    private fun save(id: String, p: DoorProfile) {
        root.mkdirs()
        val target = file(id)
        val stream = target.startWrite()
        try {
            val out = ObjectOutputStream(BufferedOutputStream(stream))
            out.writeObject(p)
            out.flush()
            target.finishWrite(stream)
        } catch (e: Exception) {
            target.failWrite(stream)
            throw e
        }
    }

    @Synchronized
    fun tune(name: String, expected: DoorProfile, soft: Double, hard: Double, spot: String) {
        check(current[name] === expected) { "Your examples changed. Score this check again." }
        val next =
            expected.copy(
                profile = expected.profile.copy(threshold = hard),
                soft = soft,
                spot = spot,
            )
        save(app.profiles.soundId(name), next)
        current = current + (name to next)
    }

    @Synchronized
    fun refresh() {
        val result = mutableMapOf<String, DoorProfile>()
        val names = app.profiles.names.value
        try {
            for ((i, name) in names.withIndex()) {
                val entry = app.profiles.info(name)
                val id = app.profiles.soundId(name)
                val previous =
                    current[name]
                        ?: runCatching {
                                ObjectInputStream(file(id).openRead().buffered()).use {
                                    it.readObject() as DoorProfile
                                }
                            }
                            .getOrNull()
                            ?.takeIf { it.version == "5.2" }
                try {
                    val dir = File(app.filesDir, "examples/" + (entry?.folder ?: id))
                    val base = (1..3).map { File(dir, "$it.wav") }.filter { it.isFile }
                    fun recordings(parent: String) =
                        File(app.filesDir, "$parent/$id")
                            .walkTopDown()
                            .filter {
                                it.isFile &&
                                    it.extension == "wav" &&
                                    !it.parentFile!!.name.startsWith(".")
                            }
                            .sortedWith(compareBy<File> { it.lastModified() }.thenBy { it.path })
                            .toList()
                    val takes = base + recordings("positive-examples").takeLast(12 - base.size)
                    val negatives =
                        entry?.wrong.orEmpty().map { File(dir, it) } +
                            recordings("negative-examples").takeLast(5)
                    val knock = entry?.knock ?: (name == "Knock")
                    val kind =
                        when {
                            takes.size < 3 && name == "Knock" -> "generic"
                            takes.size < 3 -> continue
                            knock && app.preferences.getBoolean("single-$id", false) -> "single"
                            knock -> "knock"
                            else -> "tonal"
                        }
                    val digest = MessageDigest.getInstance("SHA-256")
                    digest.update(("5.2/" + kind).toByteArray())
                    for (f in takes + negatives) {
                        digest.update(f.relativeTo(app.filesDir).path.toByteArray())
                        digest.update(MessageDigest.getInstance("SHA-256").digest(f.readBytes()))
                    }
                    val identity = digest.digest().joinToString("") { "%02x".format(it) }
                    val stored = previous?.takeIf { it.fingerprint == identity }
                    if (stored != null) {
                        result[name] = stored
                        if (entry?.needsExamples == true) app.profiles.ready(name)
                        continue
                    }
                    progress.value = "Updating your sounds… ${i+1} of ${names.size}"
                    val spec = policy.getJSONObject(kind)
                    val hard = spec.getDouble("cut")
                    val model = spec.getString("model")
                    val p =
                        if (kind == "generic") Profile(kind, model, hard, null)
                        else
                            try {
                                Trainer.train(
                                    takes.map(::normalizedWav),
                                    if (knock) "knock" else "tonal",
                                    model,
                                    hard,
                                )
                            } catch (e: IllegalArgumentException) {
                                throw IOException("Examples need a clearer sound", e)
                            }
                    var floor = 0.0
                    for (f in negatives) {
                        val detector = listenfor.v51.Detector(mapOf(name to p), layers)
                        val heard = detector.push(normalizedWav(f)).getValue(name)
                        // A lone impact the owner rejected must stay under its own, higher line.
                        val peak =
                            maxOf(
                                heard.scores.maxOrNull() ?: 0.0,
                                (heard.singles.maxOrNull() ?: 0.0) / LONE,
                            )
                        floor = maxOf(floor, Math.nextUp(peak.toFloat()).toDouble())
                    }
                    val soft =
                        tiers.getJSONObject("routes").optJSONObject(kind)?.getDouble("soft") ?: hard
                    val trained =
                        DoorProfile(
                            identity,
                            p.copy(threshold = maxOf(hard, floor)),
                            maxOf(soft, floor),
                        )
                    save(id, trained)
                    result[name] = trained
                    if (entry?.needsExamples == true) app.profiles.ready(name)
                } catch (e: IOException) {
                    android.util.Log.w("DoorProfiles", "Could not update a saved sound", e)
                    if (previous != null) result[name] = previous
                }
            }
            val activeIds = names.map(app.profiles::soundId).toSet()
            root
                .listFiles()
                ?.filter { it.extension == "bin" && it.nameWithoutExtension !in activeIds }
                ?.forEach { AtomicFile(it).delete() }
            if (result.keys != current.keys || result.any { (n, p) -> current[n] !== p })
                current = result
        } finally {
            progress.value = ""
        }
    }
}

internal fun normalizedWav(file: File): DoubleArray {
    val pcm = readExample(file, 65)
    return DoubleArray(pcm.size) { pcm[it] / 32768.0 }
}
