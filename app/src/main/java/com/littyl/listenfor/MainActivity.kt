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
    Setup,
    Home,
    History,
    Settings,
    Teach,
    TryIt,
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
            Screen.Setup -> 1
            Screen.Teach,
            Screen.TryIt,
            Screen.Missed,
            Screen.Masks,
            Screen.FieldTest,
            Screen.Banner -> 2
            Screen.Example,
            Screen.SelfTest,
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
        mutableStateOf(if (prefs.getBoolean("onboarded", false)) Screen.Home else Screen.Setup)
    }
    // Someone who was part-way through the longer setup continues here, not from its start.
    var setupStep by rememberSaveable {
        mutableStateOf(resumeStep(prefs.getString(SETUP_STEP, null), Access.mic(activity)))
    }
    // Replayed from Settings, as opposed to the first run.
    var replay by rememberSaveable { mutableStateOf(false) }
    // Quick teach was opened from setup, and finishes it.
    var fromSetup by rememberSaveable { mutableStateOf(false) }
    // Home has its own shortcut into room training, so Back from there returns to Home.
    var roomFromHome by rememberSaveable { mutableStateOf(false) }
    // Where Try it was opened from, so Back returns there.
    var tryFrom by rememberSaveable { mutableStateOf(Screen.Home) }
    // Setup just finished with listening on: Home says so for a moment.
    var justStarted by rememberSaveable { mutableStateOf(false) }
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
    val event by engine.presenter.active.collectAsStateWithLifecycle()
    fun go(next: Screen) {
        message = ""
        if (next != Screen.Home) justStarted = false
        screen = next
    }
    fun step(next: SetupStep) {
        setupStep = next
        prefs.edit().putString(SETUP_STEP, next.name).apply()
    }
    fun finishSetup(start: Boolean) {
        // The step stays as it is, so the page doesn't change under the leaving animation.
        prefs.edit().putBoolean("onboarded", true).putBoolean(SETUP_V2, true).remove(SETUP_STEP).apply()
        fromSetup = false
        replay = false
        go(Screen.Home)
        // Without the microphone there is nothing to start; Home says what is missing.
        if (start && Access.mic(activity)) {
            if (session == null) changeSession(activity, true)
            justStarted = true
        }
    }
    fun strength(value: Boolean) {
        strong = value
        prefs.edit().putBoolean("strong", value).apply()
    }
    fun playWith(value: String) {
        playback = value
        prefs.edit().putString("playback", value).apply()
    }
    /** Back out of Quick teach to the question. */
    fun backToSetup() {
        fromSetup = false
        go(Screen.Setup)
    }
    /** "Skip, teach later" on Quick teach: listening starts with the built-in sounds. */
    fun skipTeaching() {
        val discarded = draft
        engine.scope.launch(kotlinx.coroutines.Dispatchers.IO) { engine.profiles.abandon(discarded) }
        prefs.leave(Later.Teach, true)
        finishSetup(true)
    }
    fun openTryIt() {
        tryFrom = screen
        go(Screen.TryIt)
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
        engine.presenter.answer()
        go(Screen.Home)
    }
    fun feedback(value: String) {
        val id = event?.id ?: return
        if (value == "No") engine.presenter.releasePlayback()
        engine.listening.answered()
        answer = value
        engine.scope.launch { engine.feedback(id, value) }
    }
    // Where an in-app back leads, so the predictive gesture can show it underneath.
    val under: Screen? =
        when (screen) {
            Screen.Home,
            Screen.Banner,
            Screen.Alert -> null
            Screen.Setup -> if (replay) Screen.Settings else null
            Screen.Teach -> origin
            Screen.TryIt -> tryFrom
            Screen.Example -> if (example == 1) Screen.Teach else null
            Screen.Missed -> missedFrom
            Screen.SelfTest,
            Screen.RoomList -> Screen.FieldTest
            Screen.RoomSetup,
            Screen.RoomLive,
            Screen.RoomReport -> if (roomFromHome) Screen.Home else Screen.RoomList
            Screen.Profile -> profileFrom
            Screen.Masks,
            Screen.FieldTest -> Screen.Settings
            Screen.Done -> Screen.Home
            else -> Screen.Home
        }
    fun back() {
        when (screen) {
            Screen.Home -> activity.finish()
            Screen.Setup -> go(Screen.Settings)
            Screen.Done -> if (fromSetup) finishSetup(true) else go(Screen.Home)
            Screen.TryIt -> go(tryFrom)
            Screen.Teach -> {
                val discarded = draft
                engine.scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    engine.profiles.abandon(discarded)
                }
                if (origin == Screen.Setup) backToSetup() else go(origin)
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
            Screen.RoomReport -> go(if (roomFromHome) Screen.Home else Screen.RoomList)
            Screen.Profile -> go(profileFrom)
            Screen.Masks,
            Screen.FieldTest -> go(Screen.Settings)
            else -> go(Screen.Home)
        }
    }
    // What the back arrow on the training screens says it leads to.
    val roomBack = if (roomFromHome) "Home" else "Room checks"
    // On the first run, back from the first setup step leaves the app and setup resumes next time.
    val handlesBack = screen != Screen.Home && !(screen == Screen.Setup && !replay)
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
            }
        }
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
        justStarted = false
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
        Box(Modifier.fillMaxSize().background(p.bg)) {
            MovingPage(
                screen,
                depth = { it.depth },
                alert = { it == Screen.Alert || it == Screen.Banner },
                previous = under,
                onBack = if (handlesBack) ::back else null,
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
                    if (page != Screen.Banner && page != Screen.Setup)
                        Header {
                            dark = !dark
                            prefs.edit().putBoolean("dark", dark).apply()
                        }
                    Box(Modifier.weight(1f)) {
                        when (page) {
                            Screen.Home -> {
                                val armed =
                                    remember(names, disabled) {
                                        names.filterNot { it in disabled }
                                    }
                                Home(
                                    session,
                                    engine.listening.roomLevel,
                                    armed,
                                    strong,
                                    message.ifEmpty { captureError },
                                    { toggle() },
                                    ::teach,
                                    ::missed,
                                    { go(Screen.Settings) },
                                    engine::simulateKnock,
                                    { go(Screen.Hearing) },
                                    {
                                        roomFromHome = true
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
                                    rememberCardIssues(engine, strong),
                                    engine.listening.events,
                                    tryIt = ::openTryIt,
                                    tryOffered =
                                        remember(screen, session) {
                                            tryItOffered(
                                                prefs.getBoolean(SETUP_V2, false),
                                                prefs.getBoolean(TRIED, false),
                                            )
                                        },
                                    welcome = justStarted,
                                    welcomed = { justStarted = false },
                                )
                            }
                            Screen.Setup ->
                                Setup(
                                    engine,
                                    setupStep,
                                    replay,
                                    SetupActions(
                                        go = ::step,
                                        leave = ::back,
                                        teach = {
                                            fromSetup = true
                                            startTeach(null)
                                            name = "My door"
                                            knock = true
                                        },
                                        finish = ::finishSetup,
                                        skipAll = {
                                            prefs.leave(Later.Teach, true)
                                            finishSetup(false)
                                        },
                                    ),
                                )
                            Screen.Settings ->
                                settingsState.SaveableStateProvider("settings") {
                                    SettingsScreen(
                                        strong,
                                        ::strength,
                                        playback,
                                        ::playWith,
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
                                        {
                                            replay = true
                                            step(SetupStep.Welcome)
                                            go(Screen.Setup)
                                        },
                                        { go(Screen.Masks) },
                                        { go(Screen.FieldTest) },
                                        {
                                            fallbackPreview = true
                                            engine.simulateKnock()
                                        },
                                        message,
                                        ::openTryIt,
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
                                    skip = if (fromSetup) ::skipTeaching else null,
                                    next = {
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
                            Screen.TryIt ->
                                TryIt(
                                    engine,
                                    if (tryFrom == Screen.Settings) "Settings" else "Home",
                                    ::back,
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
                            Screen.Done -> {
                                val viaSetup = remember { fromSetup }
                                SoundAdded(name, viaSetup, { go(Screen.Hearing) }) { back() }
                            }
                            Screen.History -> {
                                val records by
                                    engine.history.records.collectAsStateWithLifecycle(emptyList())
                                HistoryScreen(records, message, ::missed)
                            }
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
                                    {
                                        roomFromHome = false
                                        go(Screen.RoomSetup)
                                    },
                                    {
                                        roomFromHome = false
                                        roomFolder = it
                                        go(Screen.RoomReport)
                                    },
                                    {
                                        roomFromHome = false
                                        go(Screen.RoomLive)
                                    },
                                )
                            Screen.RoomSetup ->
                                RoomSetupScreen(engine, ::back, { go(Screen.RoomLive) }, roomBack)
                            Screen.RoomLive ->
                                RoomLive(
                                    engine,
                                    ::back,
                                    {
                                        roomFolder = it
                                        go(Screen.RoomReport)
                                    },
                                    roomBack,
                                )
                            Screen.RoomReport ->
                                RoomReport(engine, roomFolder, ::back, { go(Screen.RoomSetup) }, roomBack)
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
                                        engine.presenter.playing,
                                        engine.presenter.interrupted,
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
        Label("Vinu", if (largeType) 24 else 32, serif = true, mod = Modifier.weight(1f))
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
