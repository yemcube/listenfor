package com.littyl.listenfor

import android.app.Application
import android.content.Context
import android.os.SystemClock
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.time.LocalDate
import java.time.ZoneId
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
    Good,
}

interface ExampleRecorder {
    suspend fun record(profile: String, example: Int, attempt: Int): SampleQuality

    fun finish()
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

interface SoundProfileStore {
    val names: StateFlow<List<String>>
    val disabled: StateFlow<Set<String>>

    fun save(name: String)

    fun enable(name: String, enabled: Boolean)
}

class SimulatedListening : ListeningController {
    private val current = MutableStateFlow<Session?>(null)
    override val session = current.asStateFlow()
    override val roomLevel = flow {
        while (currentCoroutineContext().isActive && current.value != null) {
            val phase = SystemClock.elapsedRealtime() / 580.0
            emit((.76 + .24 * kotlin.math.sin(phase)).toFloat())
            delay(100)
        }
    }

    override fun holdRecent(clipId: String) =
        current.value?.let {
            ((SystemClock.elapsedRealtime() - it.elapsedStart) / 1000).toInt().coerceIn(0, 30)
        } ?: 0

    override fun start() {
        current.update { it ?: Session(SystemClock.elapsedRealtime(), System.currentTimeMillis()) }
    }

    override fun stop() {
        current.value = null
    }
}

class SimulatedSource : SoundEventSource {
    private val stream = MutableSharedFlow<SoundEvent>(extraBufferCapacity = 8)
    override val events = stream.asSharedFlow()

    fun knock() {
        stream.tryEmit(SoundEvent("Knock", 3))
    }
}

class SimulatedPresenter(private val scope: CoroutineScope) : AlertPresenter {
    private val pending = MutableStateFlow<SoundEvent?>(null)
    private var timeout: Job? = null
    override val active = pending.asStateFlow()

    override fun present(event: SoundEvent) {
        timeout?.cancel()
        pending.value = event
        timeout =
            scope.launch {
                delay(18_000)
                pending.update { if (it?.id == event.id) it.copy(stillHearing = false) else it }
            }
    }

    override fun dismiss() {
        timeout?.cancel()
        pending.value = null
    }
}

class SimulatedRecorder : ExampleRecorder {
    private var recording: CompletableDeferred<Unit>? = null

    override suspend fun record(profile: String, example: Int, attempt: Int): SampleQuality {
        val end = CompletableDeferred<Unit>()
        recording = end
        try {
            withTimeoutOrNull(2400) { end.await() }
            return if (example == 1 && attempt == 1) SampleQuality.Quiet else SampleQuality.Good
        } finally {
            if (recording === end) recording = null
        }
    }

    override fun finish() {
        recording?.complete(Unit)
    }
}

private val Context.historyData by preferencesDataStore("history")

class LocalHistory(private val context: Context) : HistoryRepository {
    private val key = stringPreferencesKey("events_v1")
    private val seed =
        List(12) { i ->
            val day = LocalDate.now().minusDays((i / 2).toLong())
            val time = day.atTime(if (i % 2 == 0) 21 else 18, if (i % 2 == 0) 16 else 42)
            Entry(
                "sample-$i",
                if (i % 2 == 0) "Knock" else "Doorbell",
                time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
                if (i == 2) "No" else "Yes",
            )
        }

    private fun decode(raw: String?): List<Entry> {
        if (raw == null) return seed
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
            listOf("Knock", "Doorbell") +
                prefs.getStringSet("custom", emptySet()).orEmpty().sorted()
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
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val listening: ListeningController = SimulatedListening()
    private val simulation = SimulatedSource()
    val source: SoundEventSource = simulation
    val presenter: AlertPresenter = SimulatedPresenter(scope)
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

val Context.engine
    get() = applicationContext as ListenFor
