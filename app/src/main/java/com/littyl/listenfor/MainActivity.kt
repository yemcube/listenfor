package com.littyl.listenfor

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.UUID
import kotlinx.coroutines.launch

enum class Screen {
    Welcome,
    Microphone,
    Notifications,
    Home,
    History,
    Settings,
    Teach,
    Example,
    Done,
    Missed,
    Banner,
    Alert,
    Masks,
    FieldTest,
    SelfTest,
    Hearing,
    RoomList,
    RoomSetup,
    RoomLive,
    RoomReport,
    Profile,
}

private val Screen.depth: Int
    get() =
        when (this) {
            Screen.Home -> 0
            Screen.History,
            Screen.Settings,
            Screen.Welcome -> 1
            Screen.Teach,
            Screen.Microphone,
            Screen.Missed,
            Screen.Masks,
            Screen.FieldTest,
            Screen.Banner -> 2
            Screen.Example,
            Screen.SelfTest,
            Screen.Notifications,
            Screen.Alert -> 3
            Screen.Hearing,
            Screen.Profile -> 2
            Screen.RoomList -> 3
            Screen.RoomSetup,
            Screen.RoomReport -> 4
            Screen.RoomLive -> 5
            Screen.Done -> 4
        }

class MainActivity : ComponentActivity() {
    private var opened by mutableStateOf("")

    private fun handleOpen(intent: Intent) {
        if (intent.action == OPEN_MISS) {
            opened = "miss-" + UUID.randomUUID()
            intent.action = null
            return
        }
        if (intent.action != OPEN_ALERT) return
        val event = engine.presenter.active.value ?: return
        if (intent.data?.lastPathSegment != event.id) return
        opened = event.id
        if (engine.presenter.strongAlert) {
            if (Build.VERSION.SDK_INT >= 27) {
                setShowWhenLocked(true)
                setTurnScreenOn(true)
            } else
                @Suppress("DEPRECATION")
                window.addFlags(
                    android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                        android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                )
        }
    }

    private fun clearOpen() {
        opened = ""
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(false)
            setTurnScreenOn(false)
        } else
            @Suppress("DEPRECATION")
            window.clearFlags(
                android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN)
            engine.listening.motion?.touch()
        return super.dispatchTouchEvent(event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleOpen(intent)
    }

    override fun onStart() {
        super.onStart()
        engine.visibleActivities++
    }

    override fun onStop() {
        engine.visibleActivities--
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleOpen(intent)
        setContent { MotionProvider { App(opened, ::clearOpen) } }
    }
}

@Composable
fun App(opened: String, clearOpen: () -> Unit) {
    val activity = checkNotNull(LocalActivity.current)
    val engine = activity.engine
    val prefs = engine.preferences
    var dark by remember { mutableStateOf(prefs.getBoolean("dark", false)) }
    var strong by remember { mutableStateOf(prefs.getBoolean("strong", false)) }
    var playback by remember { mutableStateOf(prefs.getString("playback", "Pause + chime")!!) }
    var sensitivity by remember { mutableIntStateOf(prefs.getInt("sensitivity", 1)) }
    var screen by rememberSaveable {
        mutableStateOf(if (prefs.getBoolean("onboarded", false)) Screen.Home else Screen.Welcome)
    }
    var origin by rememberSaveable { mutableStateOf(Screen.Home) }
    var missedFrom by rememberSaveable { mutableStateOf(Screen.Home) }
    var roomFolder by rememberSaveable { mutableStateOf("") }
    var profileName by rememberSaveable { mutableStateOf("") }
    var profileFrom by rememberSaveable { mutableStateOf(Screen.Settings) }
    var heldId by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var draft by rememberSaveable { mutableStateOf(UUID.randomUUID().toString()) }
    var knock by rememberSaveable { mutableStateOf(false) }
    var alone by rememberSaveable { mutableStateOf(false) }
    var example by rememberSaveable { mutableIntStateOf(1) }
    var answer by rememberSaveable { mutableStateOf("") }
    var message by rememberSaveable { mutableStateOf("") }
    var selfTestGrant by rememberSaveable { mutableStateOf(false) }
    var startAfterGrant by rememberSaveable { mutableStateOf(false) }
    var savedEventId by rememberSaveable { mutableStateOf("") }
    var fallbackPreview by rememberSaveable { mutableStateOf(false) }
    var heldAt by rememberSaveable { mutableLongStateOf(0L) }
    var teachingGrant by rememberSaveable { mutableStateOf(false) }
    val captureError by engine.listening.error.collectAsStateWithLifecycle()
    val session by engine.listening.session.collectAsStateWithLifecycle()
    val settingsState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val names by engine.profiles.names.collectAsStateWithLifecycle()
    val disabled by engine.profiles.disabled.collectAsStateWithLifecycle()
    val records by engine.history.records.collectAsStateWithLifecycle(emptyList())
    val event by engine.presenter.active.collectAsStateWithLifecycle()
    fun go(next: Screen) {
        message = ""
        screen = next
    }
    fun home() {
        prefs.edit().putBoolean("onboarded", true).apply()
        go(Screen.Home)
    }
    fun startTeach(existing: String?) {
        if (session != null) changeSession(activity, false)
        draft = UUID.randomUUID().toString()
        knock = existing?.let { engine.profiles.info(it)?.knock } ?: false
        alone = false
        origin = screen
        name = existing.orEmpty()
        example = 1
        go(Screen.Teach)
    }
    fun teach() = startTeach(null)
    fun missed() {
        if (screen != Screen.Missed) missedFrom = screen
        heldId = UUID.randomUUID().toString()
        heldAt = System.currentTimeMillis()
        engine.listening.holdRecent(heldId)
        go(Screen.Missed)
    }
    fun resume() {
        fallbackPreview = false
        engine.presenter.dismiss()
        go(Screen.Home)
    }
    fun feedback(value: String) {
        val id = event?.id ?: return
        if (value == "No") engine.presenter.releasePlayback()
        answer = value
        engine.scope.launch { engine.feedback(id, value) }
    }
    fun back() {
        when (screen) {
            Screen.Home -> activity.finish()
            Screen.Welcome -> home()
            Screen.Microphone -> go(Screen.Welcome)
            Screen.Notifications -> go(Screen.Microphone)
            Screen.Teach -> {
                val discarded = draft
                engine.scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    engine.profiles.abandon(discarded)
                }
                go(origin)
            }
            Screen.Example -> if (example == 1) go(Screen.Teach) else example--
            Screen.Missed -> {
                engine.listening.releaseHeld()
                go(missedFrom)
            }
            Screen.Banner,
            Screen.Alert -> resume()
            Screen.SelfTest,
            Screen.RoomList -> go(Screen.FieldTest)
            Screen.RoomSetup,
            Screen.RoomLive,
            Screen.RoomReport -> go(Screen.RoomList)
            Screen.Profile -> go(profileFrom)
            Screen.Masks,
            Screen.FieldTest -> go(Screen.Settings)
            else -> go(Screen.Home)
        }
    }
    val backGesture = backGesture(enabled = screen != Screen.Home, onBack = ::back)
    val mic =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (teachingGrant) {
                teachingGrant = false
                if (granted) go(Screen.Example)
                else message = "Allow microphone access to record examples."
            } else if (startAfterGrant) {
                startAfterGrant = false
                if (granted) changeSession(activity, true, selfTestGrant)
                else
                    message = "Microphone access is off. Allow it in Android app settings to start."
            } else go(Screen.Notifications)
        }
    val notifications =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { home() }
    LaunchedEffect(event?.id, opened) {
        if (opened.startsWith("miss-")) {
            missed()
            clearOpen()
            return@LaunchedEffect
        }
        event?.let {
            if (opened == it.id) {
                answer = ""
                go(Screen.Alert)
            } else if (it.id.startsWith("preview-") && it.id != savedEventId) {
                savedEventId = it.id
                answer = ""
                go(
                    if (engine.presenter.strongAlert && !fallbackPreview) Screen.Alert
                    else Screen.Banner
                )
            }
        }
            ?: run {
                clearOpen()
                if (screen == Screen.Alert || screen == Screen.Banner) go(Screen.Home)
            }
    }
    fun toggle(selfTest: Boolean = false) {
        if (!selfTest && session != null) {
            changeSession(activity, false)
            return
        }
        if (names.all { it in disabled }) {
            go(Screen.Settings)
            message = "Turn on a sound to start listening."
            return
        }
        if (
            activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
                PackageManager.PERMISSION_GRANTED
        ) {
            selfTestGrant = selfTest
            startAfterGrant = true
            mic.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            message = ""
            changeSession(activity, true, selfTest)
        }
    }
    SideEffect {
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            if (screen == Screen.Banner)
                hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
            else show(androidx.core.view.WindowInsetsCompat.Type.statusBars())
            isAppearanceLightStatusBars = !dark && screen != Screen.Banner
            isAppearanceLightNavigationBars = !dark && screen != Screen.Banner
        }
    }
    CompositionLocalProvider(PaperTheme provides if (dark) Dark else Light) {
        Box(Modifier.fillMaxSize().background(p.bg).then(backGesture)) {
            MovingPage(
                screen,
                depth = { it.depth },
                alert = { it == Screen.Alert || it == Screen.Banner },
            ) { page ->
                Column(
                    Modifier.fillMaxSize()
                        .background(
                            if (page == Screen.Banner) androidx.compose.ui.graphics.Color.Black
                            else p.bg
                        )
                        .windowInsetsPadding(
                            if (page == Screen.Banner) WindowInsets.navigationBars
                            else WindowInsets.safeDrawing
                        )
                        .imePadding()
                ) {
                    if (page != Screen.Banner)
                        Header {
                            dark = !dark
                            prefs.edit().putBoolean("dark", dark).apply()
                        }
                    Box(Modifier.weight(1f)) {
                        when (page) {
                            Screen.Home ->
                                Home(
                                    session,
                                    engine.listening.roomLevel,
                                    names.filterNot { it in disabled },
                                    strong,
                                    message.ifEmpty { captureError },
                                    { toggle() },
                                    ::teach,
                                    ::missed,
                                    { go(Screen.Settings) },
                                    engine::simulateKnock,
                                    { go(Screen.Hearing) },
                                    {
                                        go(
                                            if (engine.rooms.progress.value != null) Screen.RoomLive
                                            else Screen.RoomSetup
                                        )
                                    },
                                    {
                                        profileName = it
                                        profileFrom = Screen.Home
                                        go(Screen.Profile)
                                    },
                                )
                            Screen.Welcome,
                            Screen.Microphone,
                            Screen.Notifications ->
                                Onboard(
                                    page,
                                    ::back,
                                    {
                                        when (page) {
                                            Screen.Welcome -> go(Screen.Microphone)
                                            Screen.Microphone ->
                                                mic.launch(Manifest.permission.RECORD_AUDIO)
                                            else ->
                                                if (Build.VERSION.SDK_INT >= 33)
                                                    notifications.launch(
                                                        Manifest.permission.POST_NOTIFICATIONS
                                                    )
                                                else home()
                                        }
                                    },
                                    {
                                        if (page == Screen.Microphone) go(Screen.Notifications)
                                        else home()
                                    },
                                )
                            Screen.Settings ->
                                settingsState.SaveableStateProvider("settings") {
                                    SettingsScreen(
                                        strong,
                                        {
                                            strong = it
                                            prefs.edit().putBoolean("strong", it).apply()
                                        },
                                        playback,
                                        {
                                            playback = it
                                            prefs.edit().putString("playback", it).apply()
                                        },
                                        sensitivity,
                                        {
                                            sensitivity = it
                                            prefs.edit().putInt("sensitivity", it).apply()
                                        },
                                        names,
                                        disabled,
                                        { n, on ->
                                            engine.scope.launch {
                                                try {
                                                    engine.profiles.write { enable(n, on) }
                                                } catch (_: java.io.IOException) {
                                                    message =
                                                        "Could not change the sound. Check free space and try again."
                                                }
                                                if (
                                                    names.all {
                                                        it in engine.profiles.disabled.value
                                                    }
                                                )
                                                    changeSession(activity, false)
                                            }
                                        },
                                        ::teach,
                                        ::startTeach,
                                        {
                                            profileName = it
                                            profileFrom = Screen.Settings
                                            go(Screen.Profile)
                                        },
                                        engine::simulateKnock,
                                        { go(Screen.Welcome) },
                                        { go(Screen.Masks) },
                                        { go(Screen.FieldTest) },
                                        {
                                            fallbackPreview = true
                                            engine.simulateKnock()
                                        },
                                        message,
                                    )
                                }
                            Screen.FieldTest ->
                                FieldTestScreen(
                                    engine,
                                    ::back,
                                    { toggle() },
                                    { if (engine.field.available) go(Screen.SelfTest) },
                                    { go(Screen.RoomList) },
                                    message.ifEmpty { captureError },
                                )
                            Screen.SelfTest ->
                                if (engine.field.available)
                                    SelfTestScreen(
                                        engine,
                                        ::back,
                                        { toggle(true) },
                                        message.ifEmpty { captureError },
                                    )
                            Screen.Teach ->
                                NameSound(
                                    name,
                                    { name = it },
                                    names,
                                    knock,
                                    { knock = it },
                                    message,
                                    ::back,
                                    {
                                        name = name.trim()
                                        example = 1
                                        if (
                                            activity.checkSelfPermission(
                                                Manifest.permission.RECORD_AUDIO
                                            ) == PackageManager.PERMISSION_GRANTED
                                        )
                                            go(Screen.Example)
                                        else {
                                            teachingGrant = true
                                            mic.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    },
                                )
                            Screen.Example ->
                                key(example) {
                                    Example(
                                        name,
                                        example,
                                        engine,
                                        draft,
                                        knock,
                                        alone,
                                        { alone = it },
                                        ::back,
                                    ) {
                                        if (example < 3) example++
                                        else {
                                            go(Screen.Done)
                                        }
                                    }
                                }
                            Screen.Done ->
                                SoundAdded(name, { go(Screen.Hearing) }) { go(Screen.Home) }
                            Screen.History -> HistoryScreen(records, message, ::missed)
                            Screen.Missed ->
                                MissedReview(engine, heldId, heldAt, ::back) {
                                    go(Screen.History)
                                    message = "Miss recorded."
                                }
                            Screen.Profile -> ProfileScreen(engine, profileName, ::back)
                            Screen.Hearing ->
                                HearingScreen(
                                    engine,
                                    ::back,
                                    { toggle() },
                                    message.ifEmpty { captureError },
                                )
                            Screen.RoomList ->
                                RoomLibrary(
                                    engine,
                                    ::back,
                                    { go(Screen.RoomSetup) },
                                    {
                                        roomFolder = it
                                        go(Screen.RoomReport)
                                    },
                                    { go(Screen.RoomLive) },
                                )
                            Screen.RoomSetup ->
                                RoomSetupScreen(engine, ::back) { go(Screen.RoomLive) }
                            Screen.RoomLive ->
                                RoomLive(engine, ::back) {
                                    roomFolder = it
                                    go(Screen.RoomReport)
                                }
                            Screen.RoomReport ->
                                RoomReport(engine, roomFolder, ::back) { go(Screen.RoomSetup) }
                            Screen.Banner ->
                                event?.let {
                                    Film(
                                        it,
                                        playback,
                                        { go(Screen.Alert) },
                                        {
                                            feedback("No")
                                            resume()
                                        },
                                        ::resume,
                                    )
                                }
                            Screen.Alert ->
                                event?.let {
                                    Alert(
                                        it,
                                        engine.presenter.strongAlert || fallbackPreview,
                                        playback,
                                        answer,
                                        ::feedback,
                                        ::resume,
                                    )
                                }
                            Screen.Masks -> Masks(::back)
                        }
                    }
                    if (page in listOf(Screen.Home, Screen.History, Screen.Settings))
                        Navigation(page, ::go)
                }
            }
        }
    }
}

@Composable
private fun Header(toggle: () -> Unit) {
    val density = LocalDensity.current
    val top = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val headerHeight = (96.dp - top).coerceIn(48.dp, 72.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = headerHeight).padding(start = 24.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Glyph(R.drawable.mark, p.accent, 32)
        Label("Listen For", if (largeType) 24 else 32, serif = true, mod = Modifier.weight(1f))
        Box(Modifier.size(48.dp).touch(click = toggle), contentAlignment = Alignment.Center) {
            Glyph(
                if (p.dark) R.drawable.ic_sun else R.drawable.ic_moon,
                desc = if (p.dark) "Use light theme" else "Use dark theme",
            )
        }
    }
}

@Composable
private fun Navigation(current: Screen, go: (Screen) -> Unit) {
    Line()
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        for ((tab, id) in
            listOf(
                Screen.Home to R.drawable.ic_home,
                Screen.History to R.drawable.ic_history,
                Screen.Settings to R.drawable.ic_settings,
            )) {
            val active = tab == current
            val color = if (active) p.accent else p.muted
            Column(
                Modifier.weight(1f)
                    .semantics { selected = active }
                    .touch(role = Role.Tab) { go(tab) }
                    .heightIn(min = 64.dp)
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Glyph(id, color)
                Label(tab.name, 13, color, active)
            }
        }
    }
}
