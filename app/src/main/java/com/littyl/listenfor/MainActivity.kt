package com.littyl.listenfor

import android.Manifest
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
            Screen.Banner -> 2
            Screen.Example,
            Screen.Notifications,
            Screen.Alert -> 3
            Screen.Done -> 4
        }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { MotionProvider { App() } }
    }
}

@Composable
fun App() {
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
    var held by rememberSaveable { mutableIntStateOf(0) }
    var heldId by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var example by rememberSaveable { mutableIntStateOf(1) }
    var answer by rememberSaveable { mutableStateOf("") }
    var message by rememberSaveable { mutableStateOf("") }
    var startAfterGrant by rememberSaveable { mutableStateOf(false) }
    var savedEventId by rememberSaveable { mutableStateOf("") }
    var fallbackPreview by rememberSaveable { mutableStateOf(false) }
    val session by engine.listening.session.collectAsStateWithLifecycle()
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
    fun teach() {
        origin = screen
        name = ""
        example = 1
        go(Screen.Teach)
    }
    fun missed() {
        missedFrom = screen
        heldId = UUID.randomUUID().toString()
        held = engine.listening.holdRecent(heldId)
        go(Screen.Missed)
    }
    fun resume() {
        fallbackPreview = false
        engine.presenter.dismiss()
        go(Screen.Home)
    }
    fun feedback(value: String) {
        val id = event?.id ?: return
        answer = value
        engine.scope.launch { engine.history.answer(id, value) }
    }
    fun back() {
        when (screen) {
            Screen.Home -> activity.finish()
            Screen.Welcome -> home()
            Screen.Microphone -> go(Screen.Welcome)
            Screen.Notifications -> go(Screen.Microphone)
            Screen.Teach -> go(origin)
            Screen.Example -> if (example == 1) go(Screen.Teach) else example--
            Screen.Missed -> go(missedFrom)
            Screen.Banner,
            Screen.Alert -> resume()
            Screen.Masks -> go(Screen.Settings)
            else -> go(Screen.Home)
        }
    }
    val backGesture = backGesture(enabled = screen != Screen.Home, onBack = ::back)
    val mic =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (startAfterGrant) {
                startAfterGrant = false
                if (granted) changeSession(activity, true)
                else
                    message = "Microphone access is off. Allow it in Android app settings to start."
            } else go(Screen.Notifications)
        }
    val notifications =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { home() }
    LaunchedEffect(event?.id) {
        event?.let {
            if (it.id != savedEventId) {
                savedEventId = it.id
                answer = ""
                go(if (strong && !fallbackPreview) Screen.Alert else Screen.Banner)
            }
        } ?: run { if (screen == Screen.Alert || screen == Screen.Banner) go(Screen.Home) }
    }
    fun toggle() {
        if (session != null) {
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
            startAfterGrant = true
            mic.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            message = ""
            changeSession(activity, true)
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
                                    message,
                                    ::toggle,
                                    ::teach,
                                    ::missed,
                                    { go(Screen.Settings) },
                                    engine::simulateKnock,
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
                                        engine.profiles.enable(n, on)
                                        if (
                                            engine.profiles.names.value.all {
                                                it in engine.profiles.disabled.value
                                            }
                                        )
                                            changeSession(activity, false)
                                    },
                                    ::teach,
                                    engine::simulateKnock,
                                    { go(Screen.Welcome) },
                                    { go(Screen.Masks) },
                                    {
                                        fallbackPreview = true
                                        engine.simulateKnock()
                                    },
                                    message,
                                )
                            Screen.Teach ->
                                NameSound(
                                    name,
                                    { name = it },
                                    names,
                                    ::back,
                                    {
                                        name = name.trim()
                                        example = 1
                                        go(Screen.Example)
                                    },
                                )
                            Screen.Example ->
                                key(example) {
                                    Example(name, example, engine.recorder, ::back) {
                                        if (example < 3) example++
                                        else {
                                            engine.profiles.save(name)
                                            go(Screen.Done)
                                        }
                                    }
                                }
                            Screen.Done -> SoundAdded(name) { go(Screen.Home) }
                            Screen.History -> HistoryScreen(records, message, ::missed)
                            Screen.Missed ->
                                MissedSound(
                                    names,
                                    session != null,
                                    held,
                                    ::back,
                                    { go(Screen.Home) },
                                ) { selected ->
                                    val row =
                                        Entry(
                                            heldId,
                                            selected,
                                            System.currentTimeMillis(),
                                            "Missed",
                                            held,
                                        )
                                    engine.scope.launch { engine.history.insert(row) }
                                    go(Screen.History)
                                    message = "Saved missed sound."
                                }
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
                                        strong || fallbackPreview,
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
