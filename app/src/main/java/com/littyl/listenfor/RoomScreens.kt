package com.littyl.listenfor

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import kotlinx.coroutines.*
import org.json.*

@Composable
internal fun RoomSetupScreen(
    app: ListenFor,
    back: () -> Unit,
    started: () -> Unit,
    from: String = "Room checks",
) {
    val ctx = LocalContext.current
    DisposableEffect(app) { onDispose { app.rooms.leaveSetup() } }
    // Starting the voice engine waits until the page has arrived, so it opens smoothly.
    // A Room check started sooner makes its own.
    LaunchedEffect(app) {
        delay(450)
        app.rooms.prepareVoice()
    }
    val names by app.profiles.names.collectAsStateWithLifecycle()
    var sound by rememberSaveable { mutableStateOf("Both") }
    var spot by rememberSaveable {
        mutableStateOf(app.preferences.getString("spot", "Sofa")!!)
    }
    var distance by rememberSaveable { mutableStateOf("Next room") }
    var warning by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val first = remember { headphoneKind(app) }
    val phones by
        produceState(first) {
            while (true) {
                value = headphoneKind(app)
                delay(1000)
            }
        }
    fun begin() {
        if (app.rooms.progress.value == null) {
            app.rooms.request(
                RoomSetup(
                    sound,
                    spot,
                    mapOf(
                            "Same room" to "same_room",
                            "Next room" to "next_room",
                            "Far end" to "far",
                        )
                        .getValue(distance),
                ),
                app.listening.session.value == null,
            )
            changeSession(ctx, true)
        }
        started()
    }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            if (it) begin() else error = "Allow microphone access to start a Room check."
        }
    fun microphone() {
        if (
            ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
            begin()
        else permission.launch(Manifest.permission.RECORD_AUDIO)
    }
    Page(
        footer = {
            Action("Start Room check", R.drawable.ic_play) {
                if (phones == "none") warning = true else microphone()
            }
        }
    ) {
        Back(from, back)
        Title(
            "Train at your seat",
            "Leave the phone where you watch. Follow the spoken steps at the door.",
        )
        DropChoice("Which sounds?", sound, listOf("Both") + names) { sound = it }
        val disabled by app.profiles.disabled.collectAsStateWithLifecycle()
        val off =
            (if (sound == "Both") detectableSounds else listOf(sound)).filter { it in disabled }
        if (off.isNotEmpty())
            Label(
                "Alerts are off for ${off.joinToString()}. You can still save examples.",
                14,
                p.muted,
            )
        DropChoice("Where are you?", spot, listOf("Sofa", "Bed", "Desk", "Other")) { spot = it }
        DropChoice("How far is the door?", distance, listOf("Same room", "Next room", "Far end")) {
            distance = it
        }
        Note(
            R.drawable.ic_head,
            if (phones == "none") "No headphones. Steps will play on the speaker."
            else "Headphones connected ✓",
        )
        if (error.isNotBlank()) Label(error, color = p.accent)
    }
    if (warning)
        AlertDialog(
            onDismissRequest = { warning = false },
            title = { Label("Use the phone speaker?", 20, bold = true) },
            text = {
                Label(
                    "Steps will play loudly, with extra time to act. Leave the phone at your seat."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        warning = false
                        microphone()
                    }
                ) {
                    Text("Use speaker")
                }
            },
            dismissButton = { TextButton(onClick = { warning = false }) { Text("Cancel") } },
            containerColor = p.bg,
        )
}

@Composable
internal fun RoomLive(
    app: ListenFor,
    back: () -> Unit,
    report: (String) -> Unit,
    from: String = "Room checks",
) {
    val progress by app.rooms.progress.collectAsStateWithLifecycle()
    val latest by app.rooms.latest.collectAsStateWithLifecycle()
    val error by app.listening.error.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(progress, latest) { if (progress == null && latest.isNotBlank()) report(latest) }
    Page(
        footer = {
            if (progress != null) {
                Action(
                    if (progress?.paused == true) "Resume" else "Pause",
                    R.drawable.ic_pause,
                    ButtonKind.Secondary,
                    enabled = (progress?.step ?: 0) > 0,
                ) {
                    app.rooms.pause()
                }
                Action("Stop and keep", R.drawable.ic_stop) {
                    scope.launch {
                        withContext(Dispatchers.IO) { app.rooms.finish() }
                        changeSession(ctx, !app.rooms.stopListeningAfter)
                    }
                }
            }
        }
    ) {
        Back(from, back)
        progress?.let { state ->
            if (state.total > 0) Label("Step ${state.step} of ${state.total}", 14, p.muted)
            Title(if (state.paused) "Paused" else state.text)
            if (state.paused) Label("Resume to repeat this step.")
            else if (state.step > 0) {
                Label(
                    if (state.speaking) "Listen…" else "${state.remaining} s",
                    56,
                    p.accent,
                    serif = true,
                )
                if (state.returning)
                    Action("I’m back", R.drawable.ic_check) { app.rooms.backAtSeat() }
            }
        } ?: Label(if (error.isBlank()) "Recording stopped." else error)
    }
}

@Composable
internal fun RoomLibrary(
    app: ListenFor,
    back: () -> Unit,
    start: () -> Unit,
    report: (String) -> Unit,
    live: () -> Unit,
) {
    val active by app.rooms.progress.collectAsStateWithLifecycle()
    val latest by app.rooms.latest.collectAsStateWithLifecycle()
    // Saved checks are files, so they are read off the main thread.
    val sessions by
        produceState<List<Pair<File, JSONObject>>?>(null, latest, active == null) {
            value =
                withContext(Dispatchers.IO) { app.rooms.sessions().map { it to it.manifest() } }
        }
    Page {
        Back("Field test", back)
        Title("Room checks", "Listen back to what the phone heard from your seat.")
        Action(
            if (active == null) "Train at your seat" else "Return to Room check",
            R.drawable.ic_mic,
            click = if (active == null) start else live,
        )
        sessions?.forEach { (dir, m) ->
            Action(
                m.getJSONObject("spot").getString("label") +
                    " · " +
                    m.getString("created_utc").take(16).replace('T', ' '),
                R.drawable.ic_arrow,
                ButtonKind.Secondary,
            ) {
                report(dir.name)
            }
        }
        if (sessions?.isEmpty() == true) Label("Your saved checks will appear here.", color = p.muted)
    }
}

/** What one report shows, read in one go. [dir] is null when the check is gone. */
private class SavedCheck(
    val dir: File? = null,
    val prompts: List<JSONObject> = emptyList(),
    val results: Map<String, JSONObject> = emptyMap(),
    val manifest: JSONObject? = null,
    val scored: JSONObject? = null,
) {
    companion object {
        fun read(app: ListenFor, folder: String): SavedCheck {
            val dir = app.rooms.sessions().find { it.name == folder } ?: return SavedCheck()
            return SavedCheck(
                dir,
                dir.array("prompts.json"),
                dir.array("result.json").associateBy { it.getString("id") },
                dir.manifest(),
                File(dir, "spot-v52.json").takeIf { it.isFile }?.let { JSONObject(it.readText()) },
            )
        }
    }
}

@Composable
internal fun RoomReport(
    app: ListenFor,
    folder: String,
    back: () -> Unit,
    again: () -> Unit,
    from: String = "Room checks",
) {
    var refresh by remember { mutableIntStateOf(0) }
    val loaded by
        produceState<SavedCheck?>(null, folder, refresh) {
            value = withContext(Dispatchers.IO) { SavedCheck.read(app, folder) }
        }
    val saved = loaded ?: return
    val dir = saved.dir
    if (dir == null) {
        Page {
            Back(from, back)
            Label("This check is unavailable.")
        }
        return
    }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prompts = saved.prompts
    val results = saved.results
    val manifest = checkNotNull(saved.manifest)
    var scored by remember(dir) { mutableStateOf(saved.scored) }
    val selected = manifest.getJSONArray("sounds_selected")
    val names by app.profiles.names.collectAsStateWithLifecycle()
    val targets =
        names.filter { n ->
            (0 until selected.length()).any { selected.getString(it) == app.profiles.soundId(n) }
        }
    val positive =
        prompts.filter {
            it.getString("kind") in setOf("knock", "bell") &&
                it.isNull("user_flag") &&
                it.getDouble("window_end_s") > it.getDouble("window_start_s")
        }
    val play = Playback()
    var expanded by rememberSaveable(folder) { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    fun task(work: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                work()
            } catch (e: Exception) {
                notice = e.localizedMessage ?: "Could not finish. Try again."
            } finally {
                busy = false
            }
        }
    }
    Page {
        Back(from, back)
        Title(
            (if (scored != null) "Originally heard " else "Heard ") +
                "${positive.count { results[it.getString("id")]?.optBoolean("heard")==true }} of ${positive.size}",
            manifest.getJSONObject("spot").getString("label") +
                " · " +
                manifest.getDouble("duration_s").toInt() +
                " seconds",
        )
        for ((label, apply) in listOf("Re-score with v5.2" to false, "Tune to this spot" to true)) {
            Action(label, R.drawable.ic_ear, ButtonKind.Secondary, enabled = !busy) {
                task { scored = withContext(Dispatchers.IO) { scoreSpot(app, dir, apply) } }
            }
        }
        if (busy) Label("Checking your sounds…")
        scored?.let { report ->
            for (n in targets) {
                val r = report.optJSONObject(n)
                if (r == null) Label("$n · No taught v5.2 profile")
                else
                    Label(
                        "%s · %s\nHeads-up %.3f → %.3f · Alert %.3f → %.3f"
                            .format(
                                n,
                                r.getString("status"),
                                r.getDouble("beforeSoft"),
                                r.getDouble("soft"),
                                r.getDouble("beforeAlert"),
                                r.getDouble("alert"),
                            )
                    )
            }
        }
        Action("Share Room check", R.drawable.ic_arrow, ButtonKind.Secondary, enabled = !busy) {
            task {
                val file = withContext(Dispatchers.IO) { app.rooms.archive(dir) }
                ctx.startActivity(shareArchive(app, file, "Share Room check"))
            }
        }
        for (n in targets) {
            val knock = n == "Knock" || app.profiles.info(n)?.knock == true
            val windows = positive.filter { it.getString("kind") == if (knock) "knock" else "bell" }
            if (windows.isNotEmpty())
                Action(
                    "Use these to improve $n",
                    R.drawable.ic_plus,
                    ButtonKind.Secondary,
                    enabled = !busy,
                ) {
                    task {
                        withContext(Dispatchers.IO) {
                            for (w in windows) app.profiles.positive(
                                n,
                                knock,
                                dir.name + "-" + w.getString("id"),
                                listOf(windowPcm(dir, w)),
                            )
                        }
                        notice = "Examples saved for $n."
                    }
                }
        }
        if (notice.isNotBlank()) Label(notice, color = p.accent)
        Group("Your steps")
        for (prompt in prompts) {
            val id = prompt.getString("id")
            val result = results.getValue(id)
            val skipped = !prompt.isNull("user_flag")
            val verdict =
                when {
                    skipped -> "Skipped"
                    result.getBoolean("heard") -> "Heard ✓"
                    (result.optJSONArray("heads_up")?.length() ?: 0) > 0 -> "Heads-up"
                    result.getJSONArray("alerts").length() > 0 -> "Alerted wrongly"
                    prompt.getString("kind") in setOf("knock", "bell") -> "Missed ✗"
                    else -> "Quiet ✓"
                }
            Column {
                Label(verdict, 14, p.accent, bold = true)
                Action(
                    prompt.getString("text"),
                    if (expanded == id) R.drawable.ic_up else R.drawable.ic_down,
                    ButtonKind.Link,
                ) {
                    expanded = if (expanded == id) "" else id
                }
                if (expanded == id) {
                    result.optJSONObject("lines")?.let { lines ->
                        for (k in lines.keys()) {
                            val cuts = lines.getJSONArray(k)
                            LevelBar(
                                result.getJSONObject("max_score").getDouble(k).toFloat(),
                                cuts.getDouble(1).toFloat(),
                                "Recorded score and alert levels",
                                cuts.getDouble(0).toFloat(),
                            )
                            Label(
                                "%s · Peak %.3f · Heads-up %.3f · Alert %.3f"
                                    .format(
                                        app.profiles.nameForId(k) ?: k,
                                        result.getJSONObject("max_score").getDouble(k),
                                        cuts.getDouble(0),
                                        cuts.getDouble(1),
                                    )
                            )
                        }
                    }
                    scored?.let { report ->
                        for (n in report.keys()) {
                            val r = report.getJSONObject(n)
                            val i = prompts.indexOf(prompt)
                            LevelBar(
                                r.getJSONArray("peaks").getDouble(i).toFloat(),
                                r.getDouble("alert").toFloat(),
                                "Replayed score and alert levels",
                                r.getDouble("soft").toFloat(),
                            )
                            Label(
                                "%s · %.3f · %s → %s"
                                    .format(
                                        n,
                                        r.getJSONArray("peaks").getDouble(i),
                                        r.getJSONArray("before").getString(i),
                                        r.getJSONArray("after").getString(i),
                                    )
                            )
                        }
                    }
                    val pcm by
                        produceState<ShortArray?>(null, dir, id) {
                            value = withContext(Dispatchers.IO) { windowPcm(dir, prompt) }
                        }
                    pcm?.let {
                        if (it.isNotEmpty()) {
                            Waveform(it)
                            Action("Play window", R.drawable.ic_play, ButtonKind.Secondary) {
                                play(it)
                            }
                        }
                    }
                    Action(
                        if (skipped) "I did this one" else "I didn’t do this one",
                        style = ButtonKind.Link,
                        enabled = !busy,
                    ) {
                        task {
                            withContext(Dispatchers.IO) {
                                val rows = dir.array("prompts.json")
                                rows
                                    .first { it.getString("id") == id }
                                    .put("user_flag", if (skipped) JSONObject.NULL else "skipped")
                                File(dir, "prompts.json").json(JSONArray(rows))
                            }
                            refresh++
                        }
                    }
                }
                Line()
            }
        }
        Action("Do it again from another spot", R.drawable.ic_rotate, click = again)
        Action("Delete Room check", style = ButtonKind.Link, enabled = !busy) { delete = true }
    }
    if (delete)
        AlertDialog(
            onDismissRequest = { delete = false },
            title = { Label("Delete this Room check?", 20, bold = true) },
            text = { Label("This removes its recording and report from this phone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        delete = false
                        task {
                            withContext(Dispatchers.IO) {
                                check(dir.deleteRecursively()) { "Could not delete this check." }
                                File(
                                        File(app.cacheDir, "field-exports"),
                                        "listenfor-" + dir.name + ".zip",
                                    )
                                    .delete()
                            }
                            back()
                        }
                    }
                ) {
                    Text("Delete")
                }
            },
            dismissButton = { TextButton(onClick = { delete = false }) { Text("Keep") } },
            containerColor = p.bg,
        )
}
