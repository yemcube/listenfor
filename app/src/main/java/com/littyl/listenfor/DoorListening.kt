package com.littyl.listenfor

import java.io.Closeable
import listenfor.v51.DoorEvents
import listenfor.v51.RoomThreshold
import listenfor.v51.Tier
import listenfor.v51.severity
import org.json.JSONArray
import org.json.JSONObject

/** The capture worker supplies aligned motion cells. All route decisions share its sample clock. */
internal class DoorListening(private val app: ListenFor, private val route: () -> String) :
    Closeable {
    private val bell =
        ModelDetector(app, offset = app.profiles::offset) {
            app.preferences.getInt("sensitivity", 1)
        }
    private var bank = emptyMap<String, DoorProfile>()
    private var enabled = emptySet<String>()
    private var engine: listenfor.v51.Detector? = null
    private var visit = DoorEvents(app.doors.window)
    private var tail = ShortArray(0)
    private val movement = ArrayDeque<MotionBin>()
    private var samples = 0L
    private var origin = 0L
    private var roomKey = ""
    private var rooms = emptyMap<String, RoomThreshold>()
    private var roomKeys = emptyMap<String, String>()
    private var peaks = mutableMapOf<String, Float>()
    private var raw = FloatArray(10)
    private val prefs = app.getSharedPreferences("room-tails", 0)

    private fun saveRooms() {
        val edit = prefs.edit()
        rooms.forEach { (n, r) ->
            edit.putString(
                roomKeys.getValue(n),
                JSONObject()
                    .put("history", JSONArray(r.history()))
                    .put("samples", r.samples)
                    .put("peak", r.peak)
                    .toString(),
            )
        }
        edit.apply()
    }

    fun feed(pcm: ShortArray, bins: List<MotionBin>, emit: (Decision) -> Unit) {
        tail += pcm
        movement.addAll(bins)
        val n = tail.size / 800 * 800
        if (n == 0) return
        val audio = tail.copyOf(n)
        tail = tail.copyOfRange(n, tail.size)
        val current = app.doors.current
        val armed = current.keys - app.profiles.disabled.value
        val key = if (app.preferences.getBoolean("room-adapt", false)) route() else ""
        if (current !== bank || armed != enabled || key != roomKey || engine == null) {
            saveRooms()
            origin = samples
            roomKey = key
            bank = current
            enabled = armed
            val selected = bank.filterKeys { it in armed }
            roomKeys =
                selected.mapValues { (n, p) ->
                    listOf(app.profiles.soundId(n), p.fingerprint, p.spot, key, p.profile.threshold)
                        .joinToString("/")
                }
            rooms =
                if (key.isBlank()) emptyMap()
                else
                    selected.mapValues { (n, p) ->
                        val saved = prefs.getString(roomKeys[n], null)?.let(::JSONObject)
                        val h = saved?.optJSONArray("history")
                        RoomThreshold(
                            p.profile.threshold,
                            List(h?.length() ?: 0) { h!!.getDouble(it) },
                            saved?.optInt("samples") ?: 0,
                            saved?.optDouble("peak") ?: 0.0,
                        )
                    }
            engine =
                listenfor.v51.Detector(
                    selected.mapValues { it.value.profile },
                    app.doors.layers,
                    rooms,
                )
            visit = DoorEvents(app.doors.window)
            peaks.clear()
        }
        if (answers != app.listening.answers) {
            answers = app.listening.answers
            visit.answered()
        }
        val cells = List(n / 160) { movement.removeFirstOrNull() }
        val old = samples
        samples += n
        val previous = (old - origin - 512).floorDiv(160L) + 1
        val first = previous.coerceAtLeast(0L)
        val before = rooms.mapValues { it.value.cut }
        val background = app.rooms.progress.value == null
        val output =
            engine!!.push(
                DoubleArray(n) { audio[it] / 32768.0 },
                DoubleArray(cells.size) { cells[it]?.magnitude?.toDouble() ?: 0.0 },
                BooleanArray(cells.size) { cells[it]?.touched == true },
                background,
            )
        val legacy = mutableMapOf<Long, Decision>()
        bell.feed(audio, n) { legacy[it.end] = it }
        val names = (detectableSounds + armed).distinct()
        val level = app.preferences.getInt("sensitivity", 1)
        val low = app.preferences.getBoolean("heads-up", true)
        val offsets = names.associateWith { app.profiles.offset(it).toDouble() }
        val ends =
            sortedSetOf<Long>().apply {
                addAll(legacy.keys)
                val size = output.values.firstOrNull()?.scores?.size ?: 0
                for (i in 0 until size) add(origin + 512 + (first + i) * 160)
            }
        for (end in ends) {
            val oldBell = legacy[end]
            if (oldBell != null) raw = oldBell.raw
            val idx = ((end - origin - 512) / 160 - first).toInt()
            val scores = FloatArray(names.size)
            val singles = FloatArray(names.size)
            val lone = BooleanArray(names.size)
            val hard = DoubleArray(names.size) { 1.0 }
            val soft = DoubleArray(names.size) { 1.0 }
            var winner = -1
            var strongest = 0
            for ((i, name) in names.withIndex()) {
                val p = bank[name]
                if (p != null) {
                    scores[i] = output[name]?.scores?.getOrNull(idx)?.toFloat() ?: 0f
                    singles[i] = output[name]?.singles?.getOrNull(idx)?.toFloat() ?: 0f
                    val offset = offsets.getValue(name)
                    hard[i] =
                        ((before[name] ?: p.profile.threshold) + offset).coerceIn(
                            .0000001,
                            1.000001,
                        )
                    soft[i] = (p.soft + offset).coerceIn(.0000001, hard[i])
                } else if (name == "Doorbell") {
                    scores[i] = oldBell?.scores?.get(1) ?: 0f
                    hard[i] = oldBell?.thresholds?.get(1) ?: bellLine
                    bellLine = hard[i]
                    soft[i] = hard[i]
                }
                peaks[name] = maxOf(peaks[name] ?: 0f, scores[i])
                if (name in app.profiles.disabled.value) continue
                val pairs = p?.profile?.model == "wave-head"
                val severity =
                    when {
                        name == "Doorbell" &&
                            oldBell?.heard?.any { it.name == name && it.fire } == true -> 2
                        p == null -> 0
                        else ->
                            severity(
                                scores[i].toDouble(),
                                singles[i].toDouble(),
                                soft[i],
                                hard[i],
                                pairs,
                                low,
                            )
                    }
                // Only a lone impact ticks on a route that pairs.
                lone[i] = pairs && severity == 1
                // At equal strength a bell goes first, so that a knock visit cannot hide it.
                val ringing = p?.profile?.kind == "tonal" || p == null && name == "Doorbell"
                val rank = if (severity == 0) 0 else 2 * severity + if (ringing) 1 else 0
                if (
                    rank > strongest ||
                        (rank > 0 && rank == strongest && p?.profile?.references != null)
                ) {
                    winner = i
                    strongest = rank
                }
            }
            val tier = if (winner >= 0) visit.cross(end, strongest >= 4, bell = strongest % 2 == 1) else null
            if (tier != null || oldBell != null) {
                val heard =
                    if (tier == null) emptyList()
                    else
                        listOf(
                            Detection(
                                names[winner],
                                if (lone[winner]) singles[winner] else scores[winner],
                                true,
                                tier == Tier.HeadsUp,
                                lone[winner],
                            )
                        )
                emit(
                    Decision(
                        end,
                        raw,
                        heard,
                        FloatArray(names.size) { peaks[names[it]] ?: 0f },
                        hard,
                        level,
                        names,
                        soft,
                    )
                )
                peaks.clear()
            }
        }
        if (rooms.isNotEmpty() && samples / (30 * RATE) != old / (30 * RATE)) saveRooms()
    }

    private var bellLine = .9
    private var answers = app.listening.answers

    override fun close() {
        saveRooms()
        bell.close()
    }
}
