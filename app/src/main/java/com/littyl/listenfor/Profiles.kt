package com.littyl.listenfor

import android.content.Context
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

internal fun readExample(file: File, seconds: Int = 8): ShortArray {
    if (file.length() !in 44L..(44L + RATE * 2L * seconds))
        throw IOException("Invalid example length")
    val data = file.readBytes()
    if (
        data.size < 44 ||
            data.size > 2 * RATE * seconds + 44 ||
            (data.size - 44) % 2 != 0 ||
            !data.copyOfRange(0, 44).contentEquals(wavHeader((data.size - 44) / 2))
    )
        throw IOException("Invalid example WAV")
    val pcm =
        ByteBuffer.wrap(data, 44, data.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
    return ShortArray(pcm.remaining()).also { pcm.get(it) }
}

internal data class ProfileEntry(
    val name: String,
    val folder: String,
    val knock: Boolean,
    val wrong: List<String> = emptyList(),
    val enabled: Boolean = true,
    val needsExamples: Boolean = false,
    val id: String = folder,
)

private fun replaceIndex(index: File, bytes: ByteArray) {
    val stage = File.createTempFile("profile-", ".tmp", index.parentFile)
    try {
        stage.outputStream().use { stream ->
            stream.write(bytes)
            stream.fd.sync()
        }
        Files.move(
            stage.toPath(),
            index.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING,
        )
    } finally {
        stage.delete()
    }
}

internal class Profiles(
    private val context: Context,
    private val writeIndex: (File, ByteArray) -> Unit = ::replaceIndex,
) {
    private val prefs = context.getSharedPreferences("profiles", Context.MODE_PRIVATE)
    private val root = File(context.filesDir, "examples")
    private val index = File(context.filesDir, "personal-v4.json")
    private var entries = load()
    val revision = MutableStateFlow(0L)
    private val all = MutableStateFlow(detectableSounds + entries.map { it.name })
    val names = all.asStateFlow()

    // One at a time and in order, so two quick taps on a switch land as the second one says.
    private val writer = Dispatchers.IO.limitedParallelism(1)

    /** Run a change that writes files away from the main thread. */
    suspend fun <T> write(change: Profiles.() -> T): T = withContext(writer) { change() }

    private fun disabledNames() =
        (detectableSounds.filter { it in prefs.getStringSet("off", emptySet()).orEmpty() } +
                entries.filter { !it.enabled || it.needsExamples }.map { it.name })
            .toSet()

    private val off = MutableStateFlow(disabledNames())
    val disabled = off.asStateFlow()
    @Volatile private var prints: List<PersonalSound>? = null

    init {
        val active = entries.map { it.folder }.toSet()
        root
            .listFiles()
            ?.filter {
                it.name.startsWith("take-") &&
                    it.name !in active &&
                    it.lastModified() < System.currentTimeMillis() - 86400000L
            }
            ?.forEach { it.deleteRecursively() }
    }

    private fun load(): List<ProfileEntry> {
        val bytes =
            try {
                index.readBytes()
            } catch (_: java.io.FileNotFoundException) {
                null
            }
        if (bytes == null) {
            // M2 wrote all WAVs and label.txt before publishing the preference.
            val recovered =
                root.listFiles().orEmpty().mapNotNull { dir ->
                    val label = File(dir, "label.txt")
                    if (!label.isFile || label.length() > 200) return@mapNotNull null
                    val name = label.readText()
                    name.takeIf {
                        it.isNotBlank() &&
                            it.length <= 40 &&
                            it !in detectableSounds &&
                            dir.name == UUID.nameUUIDFromBytes(it.toByteArray()).toString() &&
                            (1..3).all { n -> File(dir, "$n.wav").isFile }
                    }
                }
            return (prefs.getStringSet("custom", emptySet()).orEmpty() + recovered).sorted().map {
                name ->
                val folder = UUID.nameUUIDFromBytes(name.toByteArray()).toString()
                val knock = name.contains("knock", true)
                val usable =
                    (1..3).all {
                        try {
                            soundPrint(readExample(File(File(root, folder), "$it.wav")), knock)
                                .anchors
                                .size >= (if (knock) 2 else 3)
                        } catch (_: IOException) {
                            false
                        }
                    }
                ProfileEntry(
                    name,
                    folder,
                    knock,
                    enabled = name !in prefs.getStringSet("off", emptySet()).orEmpty(),
                    needsExamples = !usable,
                )
            }
        }
        val rows = JSONArray(String(bytes, Charsets.UTF_8))
        return List(rows.length()) { i ->
            val r = rows.getJSONObject(i)
            val wrong = r.getJSONArray("wrong")
            ProfileEntry(
                r.getString("name"),
                r.getString("folder"),
                r.getBoolean("knock"),
                List(wrong.length()) { wrong.getString(it) },
                r.optBoolean(
                    "enabled",
                    r.getString("name") !in prefs.getStringSet("off", emptySet()).orEmpty(),
                ),
                r.optBoolean("needsExamples", false),
                r.optString("id", r.getString("folder")),
            )
        }
    }

    private fun publish(next: List<ProfileEntry>) {
        val rows =
            JSONArray(
                next.map {
                    JSONObject()
                        .put("name", it.name)
                        .put("folder", it.folder)
                        .put("id", it.id)
                        .put("knock", it.knock)
                        .put("wrong", JSONArray(it.wrong))
                        .put("enabled", it.enabled)
                        .put("needsExamples", it.needsExamples)
                }
            )
        writeIndex(index, rows.toString().toByteArray())
        entries = next
        revision.value++
        prints = null
        off.value = disabledNames()
        all.value = detectableSounds + next.map { it.name }
    }

    fun draft(id: String): File = File(root, "take-" + UUID.fromString(id))

    @Synchronized
    fun abandon(id: String) {
        val dir = draft(id)
        if (entries.none { it.folder == dir.name }) dir.deleteRecursively()
    }

    @Synchronized
    fun commit(id: String, name: String, knock: Boolean) {
        require(
            name.isNotBlank() &&
                name.length <= 40 &&
                detectableSounds.none { it.equals(name, true) }
        )
        val dir = draft(id)
        val existing = entries.find { it.name.equals(name, true) }
        if (existing?.folder == dir.name) return
        for (i in 1..3) {
            if (!recognizableExample(readExample(File(dir, "$i.wav")), knock))
                throw IOException("Example $i needs a clearer sound.")
        }
        val keepWrong = existing?.takeIf { it.knock == knock }?.wrong.orEmpty()
        for (filename in keepWrong) {
            val pcm = readExample(File(File(root, existing!!.folder), filename))
            saveWav(File(dir, filename), pcm)
        }
        publish(
            entries.filterNot { it == existing } +
                ProfileEntry(name, dir.name, knock, keepWrong, id = existing?.id ?: dir.name)
        )
        if (existing != null) File(root, existing.folder).deleteRecursively()
    }

    @Synchronized
    fun manage(name: String, replacement: String?) {
        val entry =
            entries.firstOrNull { it.name == name } ?: throw IOException("Sound has changed.")
        if (
            replacement != null &&
                (replacement.isBlank() ||
                    replacement.length > 40 ||
                    names.value.any { it != name && it.equals(replacement, true) })
        )
            throw IOException("Choose a different sound name.")
        publish(
            if (replacement == null) entries - entry
            else entries.map { if (it == entry) it.copy(name = replacement) else it }
        )
        if (replacement == null) {
            File(root, entry.folder).deleteRecursively()
            File(positives, entry.id).deleteRecursively()
            File(context.filesDir, "negative-examples/" + entry.id).deleteRecursively()
            prefs.edit().remove("offset-" + entry.id).apply()
        }
    }

    @Synchronized fun info(name: String) = entries.find { it.name == name }

    @Synchronized
    fun enable(name: String, enabled: Boolean) {
        if (name in detectableSounds) {
            val previous = prefs.getStringSet("off", emptySet()).orEmpty()
            prefs
                .edit()
                .putStringSet("off", if (enabled) previous - name else previous + name)
                .apply()
            off.value = disabledNames()
        } else {
            publish(entries.map { if (it.name == name) it.copy(enabled = enabled) else it })
        }
    }

    private val positives
        get() = File(context.filesDir, "positive-examples")

    @Synchronized
    fun soundId(name: String): String =
        when (name) {
            "Knock" -> "knock"
            "Doorbell" -> "bell"
            else ->
                entries.firstOrNull { it.name == name }?.id
                    ?: throw IOException("Sound has changed.")
        }

    @Synchronized
    fun offset(name: String): Float {
        val id =
            entries.firstOrNull { it.name == name }?.id
                ?: when (name) {
                    "Knock" -> "knock"
                    "Doorbell" -> "bell"
                    else -> return 0f
                }
        return prefs.getFloat("offset-" + id, 0f)
    }

    @Synchronized
    fun setOffset(name: String, value: Float) {
        require(value in setOf(-.05f, 0f, .05f))
        prefs.edit().putFloat("offset-" + soundId(name), value).apply()
    }

    /** Publish a complete group once, even if the user taps Save again. */
    @Synchronized
    fun positive(
        name: String,
        knock: Boolean,
        batch: String,
        clips: List<ShortArray>,
        create: Boolean = false,
    ) {
        require(
            batch.matches(Regex("[A-Za-z0-9_-]+")) &&
                clips.isNotEmpty() &&
                clips.none { it.isEmpty() }
        )
        val existing = entries.firstOrNull { it.name.equals(name, true) }
        val fresh = existing == null && name !in detectableSounds
        if (
            fresh &&
                (!create ||
                    name.isBlank() ||
                    name.length > 40 ||
                    names.value.any { it.equals(name, true) })
        )
            throw IOException("Choose a sound name.")
        val id = if (fresh) UUID.randomUUID().toString() else soundId(existing?.name ?: name)
        val parent = File(positives, id).apply { mkdirs() }
        val target = File(parent, batch)
        if (target.isDirectory) return
        val stage = Files.createTempDirectory(parent.toPath(), ".saving-").toFile()
        try {
            clips.forEachIndexed { i, pcm ->
                saveWav(File(stage, "example_" + (i + 1) + ".wav"), pcm)
            }
            Files.move(stage.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            if (fresh) publish(entries + ProfileEntry(name, id, knock, needsExamples = true))
            else revision.value++
        } catch (e: Exception) {
            if (fresh) parent.deleteRecursively()
            throw e
        } finally {
            stage.deleteRecursively()
        }
    }

    @Synchronized
    fun nameForId(id: String) =
        when (id) {
            "knock" -> "Knock"
            "bell" -> "Doorbell"
            else -> entries.find { it.id == id }?.name
        }

    @Synchronized
    fun ready(name: String) =
        publish(entries.map { if (it.name == name) it.copy(needsExamples = false) else it })

    fun models(): List<PersonalSound> = prints ?: loadModels()

    @Synchronized
    private fun loadModels(): List<PersonalSound> =
        prints
            ?: entries
                .filterNot { it.needsExamples }
                .mapNotNull { e ->
                    try {
                        val dir = File(root, e.folder)
                        PersonalSound(
                            e.name,
                            (1..3).map { soundPrint(readExample(File(dir, "$it.wav")), e.knock) },
                            e.wrong.map { soundPrint(readExample(File(dir, it)), e.knock) },
                        )
                    } catch (_: IOException) {
                        null
                    }
                }
                .also { prints = it }

    @Synchronized
    fun negative(name: String, event: String, pcm: ShortArray) {
        val e = entries.find { it.name == name }
        if (e == null) {
            val dir =
                File(context.filesDir, "negative-examples/" + soundId(name)).apply { mkdirs() }
            saveWav(File(dir, UUID.fromString(event).toString() + ".wav"), pcm)
            revision.value++
            return
        }
        val filename = "wrong-" + UUID.fromString(event) + ".wav"
        if (filename in e.wrong) return
        val dir = File(root, e.folder)
        saveWav(File(dir, filename), pcm)
        val keep = (e.wrong + filename).takeLast(5)
        publish(entries.map { if (it == e) e.copy(wrong = keep) else it })
        (e.wrong - keep.toSet()).forEach { File(dir, it).delete() }
    }

    /** Delete every clip kept from answers, missed sounds and checks. Taught sounds stay. */
    @Synchronized
    fun forgetClips() {
        positives.deleteRecursively()
        File(context.filesDir, "negative-examples").deleteRecursively()
        entries.forEach { e -> e.wrong.forEach { File(File(root, e.folder), it).delete() } }
        if (entries.any { it.wrong.isNotEmpty() })
            publish(entries.map { it.copy(wrong = emptyList()) })
        revision.value++
    }

    @Synchronized
    fun visitExamples(visit: (ProfileEntry, File) -> Unit) {
        entries.forEach { visit(it, File(root, it.folder)) }
    }
}
