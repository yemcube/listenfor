package com.littyl.listenfor

import android.app.Application
import android.content.Context
import android.os.SystemClock
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONArray
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

data class Session(val elapsedStart: Long, val wallStart: Long)
interface ListeningController {
    val session: StateFlow<Session?>
    fun start()
    fun stop()
}
data class SoundEvent(val name: String, val count: Int, val at: Long = System.currentTimeMillis(), val id: String = UUID.randomUUID().toString())
interface SoundEventSource { val events: Flow<SoundEvent> }
interface AlertPresenter {
    val active: StateFlow<SoundEvent?>
    fun present(event: SoundEvent)
    fun dismiss()
}
enum class SampleQuality { Ready, Recording, Quiet, Good }
interface ExampleRecorder { suspend fun record(example: Int, attempt: Int): SampleQuality }
data class Entry(val id: String, val name: String, val at: Long, val answer: String, val heldSeconds: Int = -1)
interface HistoryRepository {
    val records: Flow<List<Entry>>
    suspend fun insert(entry: Entry)
    suspend fun answer(id: String, answer: String)
}
interface SoundProfileStore {
    val names: StateFlow<List<String>>
    val disabled: StateFlow<Set<String>>
    fun save(name: String)
    fun enable(name: String, enabled: Boolean)
}

class SimulatedListening : ListeningController {
    private val current = MutableStateFlow<Session?>(null)
    override val session = current.asStateFlow()
    override fun start() { current.update { it ?: Session(SystemClock.elapsedRealtime(), System.currentTimeMillis()) } }
    override fun stop() { current.value = null }
}
class SimulatedSource : SoundEventSource {
    private val stream = MutableSharedFlow<SoundEvent>(extraBufferCapacity = 8)
    override val events = stream.asSharedFlow()
    fun knock() { stream.tryEmit(SoundEvent("Knock", 3)) }
}
class SimulatedPresenter : AlertPresenter {
    private val pending = MutableStateFlow<SoundEvent?>(null)
    override val active = pending.asStateFlow()
    override fun present(event: SoundEvent) { pending.value = event }
    override fun dismiss() { pending.value = null }
}
class SimulatedRecorder : ExampleRecorder {
    override suspend fun record(example: Int, attempt: Int): SampleQuality {
        delay(2400)
        return if (example == 1 && attempt == 1) SampleQuality.Quiet else SampleQuality.Good
    }
}
private val Context.historyData by preferencesDataStore("history")

class LocalHistory(private val context: Context) : HistoryRepository {
    private val key = stringPreferencesKey("events_v1")
    private val seed = List(12) { i ->
        val day = LocalDate.now().minusDays((i / 2).toLong())
        val time = day.atTime(if (i % 2 == 0) 21 else 18, if (i % 2 == 0) 16 else 42)
        Entry("sample-$i", if (i % 2 == 0) "Knock" else "Doorbell", time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), if (i == 2) "No" else "Yes")
    }
    private fun decode(raw: String?): List<Entry> {
        if (raw == null) return seed
        val array = JSONArray(raw)
        return List(array.length()) { index ->
            val row = array.getJSONArray(index)
            Entry(row.getString(0), row.getString(1), row.getLong(2), row.getString(3), row.optInt(4, -1))
        }
    }
    override val records = context.historyData.data.map { decode(it[key]) }
    private suspend fun change(transform: (List<Entry>) -> List<Entry>) {
        context.historyData.edit { prefs ->
            val rows = transform(decode(prefs[key]))
            prefs[key] = JSONArray().apply {
                rows.forEach { put(JSONArray(listOf(it.id, it.name, it.at, it.answer, it.heldSeconds))) }
            }.toString()
        }
    }
    override suspend fun insert(entry: Entry) = change { listOf(entry) + it.filter { row -> row.id != entry.id } }
    override suspend fun answer(id: String, answer: String) = change { rows -> rows.map { if (it.id == id) it.copy(answer = answer) else it } }
}

class Profiles(context: Context) : SoundProfileStore {
    private val prefs = context.getSharedPreferences("profiles", Context.MODE_PRIVATE)
    private val all = MutableStateFlow(listOf("Knock", "Doorbell") + prefs.getStringSet("custom", emptySet()).orEmpty().sorted())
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
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val listening: ListeningController = SimulatedListening()
    private val simulation = SimulatedSource()
    val source: SoundEventSource = simulation
    val presenter: AlertPresenter = SimulatedPresenter()
    val recorder: ExampleRecorder = SimulatedRecorder()
    val history: HistoryRepository by lazy { LocalHistory(this) }
    val profiles: SoundProfileStore by lazy { Profiles(this) }
    val preferences by lazy { getSharedPreferences("settings", MODE_PRIVATE) }
    fun simulateKnock() = simulation.knock()
    override fun onCreate() {
        super.onCreate()
        channels(this)
        scope.launch {
            source.events.collect {
                history.insert(Entry(it.id, it.name, it.at, "Unanswered"))
                presenter.present(it)
            }
        }
    }
}
val Context.engine get() = applicationContext as ListenFor
