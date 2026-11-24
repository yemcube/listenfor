package com.littyl.listenfor

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONArray

data class Session(val elapsedStart: Long, val wallStart: Long)

interface ListeningController {
    val session: StateFlow<Session?>
    /** Normalized microphone envelope while a session is active. */
    val roomLevel: Flow<Float>

    fun start()

    fun stop()

    /** Freeze the recent window under this ID so a later history insert can label it. */
    fun holdRecent(clipId: String): Int
}

data class SoundEvent(
    val name: String,
    val count: Int,
    val at: Long = System.currentTimeMillis(),
    val id: String = UUID.randomUUID().toString(),
    val stillHearing: Boolean = true,
    val lastAt: Long = at,
    val confidence: Float = 0f,
    val update: Boolean = false,
)

interface SoundEventSource {
    val events: Flow<SoundEvent>
}

interface AlertPresenter {
    val active: StateFlow<SoundEvent?>

    fun present(event: SoundEvent)

    fun dismiss()
}

enum class SampleQuality {
    Ready,
    Recording,
    Quiet,
    Unavailable,
    Good,
}

interface ExampleRecorder {
    suspend fun record(profile: String, example: Int, attempt: Int): SampleQuality

    val level: StateFlow<Float>
    val error: String

    fun finish()

    suspend fun accept(profile: String, example: Int): Boolean
}

data class Entry(
    val id: String,
    val name: String,
    val at: Long,
    val answer: String,
    val heldSeconds: Int = -1,
)

interface HistoryRepository {
    val records: Flow<List<Entry>>

    suspend fun insert(entry: Entry)

    suspend fun answer(id: String, answer: String)
}

val detectableSounds = listOf("Knock", "Doorbell")

interface SoundProfileStore {
    val names: StateFlow<List<String>>
    val disabled: StateFlow<Set<String>>

    fun save(name: String)

    fun enable(name: String, enabled: Boolean)
}

private val Context.historyData by preferencesDataStore("history")

class LocalHistory(private val context: Context) : HistoryRepository {
    private val key = stringPreferencesKey("events_v1")

    private fun decode(raw: String?): List<Entry> {
        if (raw == null) return emptyList()
        val array = JSONArray(raw)
        return List(array.length()) { index ->
                val row = array.getJSONArray(index)
                Entry(
                    row.getString(0),
                    row.getString(1),
                    row.getLong(2),
                    row.getString(3),
                    row.optInt(4, -1),
                )
            }
            .filterNot { it.id.startsWith("sample-") }
    }

    override val records = context.historyData.data.map { decode(it[key]) }

    private suspend fun change(transform: (List<Entry>) -> List<Entry>) {
        context.historyData.edit { prefs ->
            val rows = transform(decode(prefs[key]))
            prefs[key] =
                JSONArray()
                    .apply {
                        rows.forEach {
                            put(JSONArray(listOf(it.id, it.name, it.at, it.answer, it.heldSeconds)))
                        }
                    }
                    .toString()
        }
    }

    override suspend fun insert(entry: Entry) = change {
        listOf(entry) + it.filter { row -> row.id != entry.id }
    }

    override suspend fun answer(id: String, answer: String) = change { rows ->
        rows.map { if (it.id == id) it.copy(answer = answer) else it }
    }
}

class Profiles(context: Context) : SoundProfileStore {
    private val prefs = context.getSharedPreferences("profiles", Context.MODE_PRIVATE)
    private val all =
        MutableStateFlow(
            detectableSounds + prefs.getStringSet("custom", emptySet()).orEmpty().sorted()
        )
    private val off = MutableStateFlow(prefs.getStringSet("off", emptySet()).orEmpty().toSet())
    override val names = all.asStateFlow()
    override val disabled = off.asStateFlow()

    override fun save(name: String) {
        if (name in all.value) return
        all.value = all.value + name
        prefs.edit().putStringSet("custom", all.value.drop(2).toSet()).apply()
    }

    override fun enable(name: String, enabled: Boolean) {
        off.value = if (enabled) off.value - name else off.value + name
        prefs.edit().putStringSet("off", off.value).apply()
    }
}

class ListenFor : Application() {
    var visibleActivities = 0
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val microphone by lazy { PhoneMicrophone(this) }
    internal val selfTest by lazy { SelfTests(this) }
    internal val field by lazy { FieldEvidence(this) }
    val listening by lazy { LiveListening(this) }
    val source: SoundEventSource
        get() = listening

    val presenter by lazy { AndroidAlerts(this) }
    val recorder: ExampleRecorder by lazy { PrivateRecorder(this) }
    val history: HistoryRepository by lazy { LocalHistory(this) }
    val profiles: SoundProfileStore by lazy { Profiles(this) }
    val preferences by lazy { getSharedPreferences("settings", MODE_PRIVATE) }

    fun simulateKnock() =
        presenter.present(SoundEvent("Knock", 3, id = "preview-" + UUID.randomUUID()))

    override fun onCreate() {
        super.onCreate()
        channels(this)
        scope.launch {
            source.events.collect {
                val session = listening.session.value ?: return@collect
                if (!it.update) {
                    try {
                        history.insert(Entry(it.id, it.name, it.at, "Unanswered"))
                    } catch (_: java.io.IOException) {
                        listening.fail("Could not save alert history.")
                    }
                }
                if (listening.session.value == session) presenter.present(it)
            }
        }
    }
}

val Context.engine
    get() = applicationContext as ListenFor
