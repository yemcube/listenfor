package com.littyl.listenfor

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.StrictMode
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    val headsUp: Boolean = false,
)

interface SoundEventSource {
    val events: Flow<SoundEvent>
}

interface AlertPresenter {
    val active: StateFlow<SoundEvent?>

    fun present(event: SoundEvent)

    fun dismiss()

    /** The owner answered the alert, so its visit is over and the next sound alerts afresh. */
    fun answer()
}

enum class SampleQuality {
    Ready,
    Recording,
    Quiet,
    Noise,
    Unavailable,
    Good,
}

data class Entry(
    val id: String,
    val name: String,
    val at: Long,
    val answer: String,
    val heldSeconds: Int = -1,
    val headsUp: Boolean = false,
    val profileId: String = "",
)

interface HistoryRepository {
    val records: Flow<List<Entry>>

    suspend fun insert(entry: Entry)

    suspend fun answer(id: String, answer: String)
}

val detectableSounds = listOf("Knock", "Doorbell")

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
                    row.optBoolean(5, false),
                    row.optString(6),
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
                            put(
                                JSONArray(
                                    listOf(
                                        it.id,
                                        it.name,
                                        it.at,
                                        it.answer,
                                        it.heldSeconds,
                                        it.headsUp,
                                        it.profileId,
                                    )
                                )
                            )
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

class ListenFor : Application() {
    var visibleActivities = 0
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val microphone by lazy { PhoneMicrophone(this) }
    internal val rooms by lazy { RoomChecks(this) }
    internal val selfTest by lazy { SelfTests(this) }
    internal val field by lazy { FieldEvidence(this) }
    val listening by lazy { LiveListening(this) }
    val source: SoundEventSource
        get() = listening

    val presenter by lazy { AndroidAlerts(this) }
    internal val orb by lazy { Orb(this) }
    internal val recorder by lazy { PrivateRecorder(this) }
    val history: HistoryRepository by lazy { LocalHistory(this) }
    internal val doors by lazy { DoorProfiles(this) }
    internal val profiles by lazy { Profiles(this) }
    val preferences by lazy { getSharedPreferences("settings", MODE_PRIVATE) }

    /** True while setup's Try it is on screen. */
    @Volatile internal var rehearsing = false

    // SharedPreferences holds listeners weakly, so this reference keeps it alive.
    private val strengthChanged =
        android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "strong") reliability.refresh()
        }

    internal val reliability by lazy { Reliability(this) }

    private val answering = Mutex()

    suspend fun feedback(id: String, value: String) =
        answering.withLock {
            val entry = history.records.first().find { it.id == id } ?: return@withLock
            val pcm = listening.clip(id)
            if (entry.answer != "Unanswered") return@withLock
            val name = profiles.nameForId(entry.profileId)
            if (pcm != null && name != null)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    if (value == "No") profiles.negative(name, id, pcm)
                    else
                        profiles.positive(
                            name,
                            name == "Knock" || profiles.info(name)?.knock == true,
                            id,
                            listOf(pcm),
                        )
                }
            history.answer(id, value)
        }

    fun simulateKnock() =
        presenter.present(SoundEvent("Knock", 3, id = "preview-" + UUID.randomUUID()))

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        listening.trimMemory()
    }

    /**
     * Small local files that the first frame needs. Reading them here, once, is deliberate, so that
     * StrictMode reports every other use of the disk on the main thread.
     */
    private fun readStartupState() {
        // Writes too: recovering a room check that a crash interrupted finishes its files.
        val policy = StrictMode.allowThreadDiskWrites()
        try {
            preferences.all
            reliability.wanted
            rooms
            field
            selfTest
        } finally {
            StrictMode.setThreadPolicy(policy)
        }
    }

    override fun onCreate() {
        super.onCreate()
        Crashes.install(this)
        if (BuildConfig.DEBUG) strictMode()
        readStartupState()
        channels(this)
        reliability.channels()
        reliability.observe()
        AnrWatchdog(this).start()
        registerActivityLifecycleCallbacks(
            object : ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: Activity) {
                    if (activity is MainActivity) reliability.verify("app")
                }

                // The owner may be coming back from a system settings screen.
                override fun onActivityResumed(activity: Activity) = reliability.refresh()

                override fun onActivityCreated(activity: Activity, state: Bundle?) {}

                override fun onActivityPaused(activity: Activity) {}

                override fun onActivityStopped(activity: Activity) {}

                override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}

                override fun onActivityDestroyed(activity: Activity) {}
            }
        )
        preferences.registerOnSharedPreferenceChangeListener(strengthChanged)
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            profiles.revision.collect {
                runCatching { doors.refresh() }
                    .onFailure { android.util.Log.e("DoorProfiles", "Profile update failed", it) }
                reliability.refresh()
            }
        }
        scope.launch {
            source.events.collect {
                val session = listening.session.value ?: return@collect
                // Setup's Try it: show what an alert is like without it counting as a visit.
                if (rehearsing) {
                    if (!it.update) presenter.rehearse(it)
                    return@collect
                }
                if (!it.update) {
                    try {
                        history.insert(
                            Entry(
                                it.id,
                                it.name,
                                it.at,
                                "Unanswered",
                                headsUp = it.headsUp,
                                profileId =
                                    runCatching { profiles.soundId(it.name) }.getOrDefault(""),
                            )
                        )
                    } catch (_: java.io.IOException) {
                        listening.fail("Could not save alert history.")
                        reliability.refresh()
                    }
                }
                if (listening.session.value == session) presenter.present(it)
            }
        }
    }
}

private fun strictMode() {
    StrictMode.setThreadPolicy(
        StrictMode.ThreadPolicy.Builder().detectAll().penaltyLog().build()
    )
    StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder().detectAll().penaltyLog().build())
}

val Context.engine
    get() = applicationContext as ListenFor
