package com.littyl.listenfor

import android.Manifest
import android.app.Activity
import android.content.Context
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** The words and the fix for each problem. W1 detects them; this file only shows them. */
internal data class IssueText(val title: String, val why: String, val fix: String, val icon: Int)

/** The reason listening stopped arrives as the capture error, ending in this. */
internal const val STOP_HINT = ". Tap Start listening."

/** Why a running session is not hearing. It comes back by itself, so there is no button to press. */
private fun held(pause: Pause) = IssueText(pause.title, pause.detail, "", R.drawable.ic_mic)

internal fun issueText(issue: HealthIssue, error: String = "", pause: Pause? = null): IssueText =
    if (issue == HealthIssue.MicInUseByAnotherApp && pause != null) held(pause)
    else when (issue) {
        HealthIssue.MicPermissionMissing ->
            IssueText(
                "Microphone is off",
                "Vinu can’t hear your door without it.",
                "Allow microphone",
                R.drawable.ic_mic,
            )
        HealthIssue.NotificationsBlocked ->
            IssueText(
                "Notifications are off",
                "You won’t see who’s at the door.",
                "Turn on notifications",
                R.drawable.ic_bell,
            )
        HealthIssue.FullScreenAlertsBlocked ->
            IssueText(
                "Full-screen alerts are off",
                "Strong alerts arrive as a notification only.",
                "Allow full screen",
                R.drawable.ic_phone,
            )
        HealthIssue.BatteryRestricted ->
            IssueText(
                "Your phone may stop listening",
                "Battery saving can close the app mid-film.",
                "Fix battery setting",
                R.drawable.ic_battery,
            )
        HealthIssue.MicInUseByAnotherApp ->
            IssueText(
                "Another app has the microphone",
                "End the call or recording, then start again.",
                "Try again",
                R.drawable.ic_mic,
            )
        HealthIssue.StoppedBySystem ->
            IssueText(
                error.takeIf { it.endsWith(STOP_HINT) }?.removeSuffix(STOP_HINT)
                    ?: "Listening stopped",
                "Resume now. If it keeps happening, check battery settings.",
                "Resume",
                R.drawable.ic_stop,
            )
        HealthIssue.NoDoorSoundTaught ->
            IssueText(
                "Teach your door",
                "Your own knock or bell means fewer misses.",
                "Teach my door",
                R.drawable.ic_knock,
            )
        HealthIssue.StorageLow ->
            IssueText(
                "Your phone is nearly full",
                "New sounds and recordings may not save.",
                "Free some space",
                R.drawable.ic_phone,
            )
        HealthIssue.GlowRevoked ->
            IssueText(
                "The light can’t show",
                "You turned it on, but “Display over other apps” is off now.",
                "Allow it again",
                R.drawable.ic_sun,
            )
        HealthIssue.GlowOffer ->
            IssueText(
                "See it over your film",
                "A soft light shows over the film when someone’s at the door.",
                "Turn on the light",
                R.drawable.ic_sun,
            )
    }

/** What Android allows right now, for the reminders left by skipped setup steps. */
internal data class Allowed(
    val mic: Boolean = true,
    val notifications: Boolean = true,
    val fullScreen: Boolean = true,
    val battery: Boolean = true,
    val taught: Boolean = true,
    val glow: Boolean = true,
)

/** Reported problems plus whatever the user skipped in setup and still hasn't done. */
internal fun cardIssues(
    reported: List<HealthIssue>,
    skipped: Set<Later>,
    allowed: Allowed,
    strong: Boolean,
    snoozed: Set<HealthIssue> = emptySet(),
    /** The light was never offered or chosen. Once it's turned on or off this stays false. */
    glowOffer: Boolean = false,
): List<HealthIssue> {
    val reminders = buildList {
        // Without these nothing works, so they show however they came to be off.
        if (!allowed.mic) add(HealthIssue.MicPermissionMissing)
        if (!allowed.notifications) add(HealthIssue.NotificationsBlocked)
        if (strong && Later.FullScreen in skipped && !allowed.fullScreen)
            add(HealthIssue.FullScreenAlertsBlocked)
        if (Later.Battery in skipped && !allowed.battery) add(HealthIssue.BatteryRestricted)
        if (Later.Teach in skipped && !allowed.taught) add(HealthIssue.NoDoorSoundTaught)
        if (!allowed.glow) add(HealthIssue.GlowRevoked)
        if (glowOffer) add(HealthIssue.GlowOffer)
    }
    return (reported + reminders)
        .distinct()
        // Only problems that don't stop listening can be put off.
        .filter { it.blocking || it !in snoozed }
        .sortedWith(compareByDescending<HealthIssue> { it.blocking }.thenBy { it.ordinal })
}

private const val SNOOZE_MS = 7 * 24 * 60 * 60 * 1000L

private fun snoozed(context: Context): Set<HealthIssue> {
    val prefs = context.engine.preferences
    val now = System.currentTimeMillis()
    return HealthIssue.entries.filter { now - prefs.getLong("snooze-${it.name}", 0) < SNOOZE_MS }
        .toSet()
}

/** The live list behind the card. Re-read on every return to the app. */
@Composable
internal fun rememberCardIssues(app: ListenFor, strong: Boolean): List<HealthIssue> {
    val context = LocalContext.current
    val health by HealthBus.health.collectAsStateWithLifecycle()
    val names by app.profiles.names.collectAsStateWithLifecycle()
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val taught = rememberDoorTaught(app)
    return remember(health, names, strong, tick, taught) {
        cardIssues(
            health.issues,
            app.preferences.leftForLater(),
            Allowed(
                Access.mic(context),
                Access.alerts(context),
                Access.fullScreen(context),
                Access.battery(context),
                taught,
                !glowRevoked(context),
            ),
            strong,
            snoozed(context),
            glowOffered(
                app.preferences.getBoolean(SETUP_V2, false),
                app.preferences.contains(ORB),
            ),
        )
    }
}

/** A calm list of what's in the way, each with a one-tap fix. */
@Composable
internal fun AttentionCard(
    issues: List<HealthIssue>,
    listen: () -> Unit,
    teach: () -> Unit,
) {
    if (issues.isEmpty()) return
    val context = LocalContext.current
    val activity = LocalActivity.current as Activity
    val error by context.engine.listening.error.collectAsStateWithLifecycle()
    val pause by context.engine.reliability.pause.collectAsStateWithLifecycle()
    var expanded by remember { mutableStateOf(false) }
    var guide by remember { mutableStateOf(false) }
    var hidden by remember { mutableStateOf(emptySet<HealthIssue>()) }
    fun request(permission: String, denied: () -> Unit, launch: (String) -> Unit) {
        // Android stops asking after two refusals; its settings page is then the only way.
        val asked = context.engine.preferences.getBoolean("asked-$permission", false)
        if (asked && !activity.shouldShowRequestPermissionRationale(permission)) denied()
        else {
            context.engine.preferences.edit().putBoolean("asked-$permission", true).apply()
            launch(permission)
        }
    }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    fun fix(issue: HealthIssue) {
        when (issue) {
            HealthIssue.MicPermissionMissing ->
                request(
                    Manifest.permission.RECORD_AUDIO,
                    { Access.open(context, Access.appDetails(context)) },
                    permission::launch,
                )
            HealthIssue.NotificationsBlocked ->
                if (
                    Build.VERSION.SDK_INT >= 33 &&
                        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                            android.content.pm.PackageManager.PERMISSION_GRANTED
                )
                    request(
                        Manifest.permission.POST_NOTIFICATIONS,
                        { Access.open(context, Access.notificationSettings(context)) },
                        permission::launch,
                    )
                else Access.open(context, Access.notificationSettings(context))
            HealthIssue.FullScreenAlertsBlocked ->
                Access.open(context, Access.fullScreenSettings(context))
            HealthIssue.BatteryRestricted -> guide = true
            HealthIssue.MicInUseByAnotherApp,
            HealthIssue.StoppedBySystem -> listen()
            HealthIssue.NoDoorSoundTaught -> teach()
            HealthIssue.StorageLow -> Access.open(context, Access.storageSettings())
            HealthIssue.GlowRevoked -> Access.open(context, Access.overlaySettings(context))
            HealthIssue.GlowOffer -> {
                // Chosen now; the permission is Android's own page, and Settings says if it isn't given.
                context.engine.preferences.edit().putBoolean(ORB, true).apply()
                hidden = hidden + issue
                if (!Access.overlay(context)) Access.open(context, Access.overlaySettings(context))
            }
        }
    }
    val visible = issues.filterNot { it in hidden }
    if (visible.isEmpty()) return
    val urgent = visible.any { it.blocking }
    val shown = if (expanded) visible else visible.take(if (urgent) 2 else 1)
    Column(
        Modifier.entrance()
            .fillMaxWidth()
            .background(p.panel, corner)
            .border(if (urgent) 2.dp else 1.dp, if (urgent) p.accent else p.line, corner)
            .then(if (Reduced.current) Modifier else Modifier.animateContentSize(Motion.smooth()))
            .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Label(
            if (urgent) "Needs attention" else "Worth a look",
            14,
            p.accent,
            true,
            Modifier.semantics { heading() },
        )
        shown.forEach { issue ->
            val text = issueText(issue, error, pause)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FactIcon(text.icon)
                Column(Modifier.weight(1f)) {
                    Column(Modifier.semantics(mergeDescendants = true) {}) {
                        Label(text.title, bold = true)
                        Label(text.why, 14, p.muted)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (text.fix.isNotEmpty())
                            Action(text.fix, style = ButtonKind.Link, full = false) { fix(issue) }
                        if (issue == HealthIssue.StoppedBySystem) {
                            Spacer(Modifier.weight(1f))
                            Box(
                                Modifier.touch {
                                        // Stopping is the owner's own choice, so it clears.
                                        changeSession(context, false)
                                        context.engine.listening.error.value = ""
                                    }
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 8.dp)
                                    .semantics { contentDescription = "Dismiss: ${text.title}" },
                                contentAlignment = Alignment.Center,
                            ) {
                                Label("Dismiss", 14, p.muted)
                            }
                        }
                        if (!issue.blocking) {
                            Spacer(Modifier.weight(1f))
                            Box(
                                Modifier.touch {
                                        context.engine.preferences
                                            .edit()
                                            .putLong(
                                                "snooze-${issue.name}",
                                                System.currentTimeMillis(),
                                            )
                                            // The light isn't a problem: declining it once is final.
                                            .apply {
                                                if (issue == HealthIssue.GlowOffer)
                                                    putBoolean(ORB, false)
                                            }
                                            .apply()
                                        hidden = hidden + issue
                                    }
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 8.dp)
                                    .semantics { contentDescription = "Not now: ${text.title}" },
                                contentAlignment = Alignment.Center,
                            ) {
                                Label("Not now", 14, p.muted)
                            }
                        }
                    }
                }
            }
        }
        if (visible.size > shown.size || expanded)
            Action(
                if (expanded) "Show less" else "${visible.size - shown.size} more",
                if (expanded) R.drawable.ic_up else R.drawable.ic_down,
                ButtonKind.Link,
                full = false,
            ) {
                expanded = !expanded
            }
    }
    if (guide) BatteryGuide { guide = false }
}

@Composable
private fun BatteryGuide(close: () -> Unit) {
    val context = LocalContext.current
    val maker = remember { makerGuide(Build.MANUFACTURER) }
    AlertDialog(
        onDismissRequest = close,
        title = { Label("On ${maker.maker}", 20, bold = true) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                maker.steps.forEachIndexed { i, step -> Label("${i + 1}. $step") }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    close()
                    Access.open(context, Access.appDetails(context))
                }
            ) {
                Text("Open settings")
            }
        },
        dismissButton = { TextButton(onClick = close) { Text("Close") } },
        containerColor = p.bg,
    )
}
