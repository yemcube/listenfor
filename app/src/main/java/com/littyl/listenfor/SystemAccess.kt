package com.littyl.listenfor

import android.Manifest
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

/** What Android currently allows, and the settings page that changes it. */
internal object Access {
    fun mic(context: Context) =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun notifications(context: Context) =
        context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    /** Notifications on, and neither of the door alert channels switched off. */
    fun alerts(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        return manager.areNotificationsEnabled() &&
            listOf(GENTLE, "maybe-door").none {
                manager.getNotificationChannel(it)?.importance == NotificationManager.IMPORTANCE_NONE
            }
    }

    fun fullScreen(context: Context) =
        Build.VERSION.SDK_INT < 34 ||
            context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

    /** "Display over other apps", for the glow over a film. */
    fun overlay(context: Context) = Settings.canDrawOverlays(context)

    fun overlaySettings(context: Context) =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, app(context))

    /** True once Android won't put the app to sleep in the background. */
    fun battery(context: Context): Boolean {
        val unrestricted =
            context
                .getSystemService(PowerManager::class.java)
                .isIgnoringBatteryOptimizations(context.packageName)
        val restricted =
            Build.VERSION.SDK_INT >= 28 &&
                context.getSystemService(ActivityManager::class.java).isBackgroundRestricted
        return unrestricted && !restricted
    }

    private fun app(context: Context) = Uri.fromParts("package", context.packageName, null)

    fun appDetails(context: Context) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app(context))

    fun notificationSettings(context: Context) =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

    fun fullScreenSettings(context: Context) =
        if (Build.VERSION.SDK_INT >= 34)
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, app(context))
        else notificationSettings(context)

    fun storageSettings() = Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)

    /** Open a settings page, falling back to the app's own page on phones that lack it. */
    fun open(context: Context, intent: Intent) {
        for (candidate in listOf(intent, appDetails(context), Intent(Settings.ACTION_SETTINGS))) {
            try {
                context.startActivity(candidate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: android.content.ActivityNotFoundException) {} catch (_: SecurityException) {}
        }
    }
}

/** The owner had the light on and Android no longer lets it draw. */
internal fun glowRevoked(context: Context): Boolean {
    val prefs = context.engine.preferences
    if (!prefs.getBoolean(ORB, false)) return false
    if (!Access.overlay(context)) return prefs.getBoolean(ORB_GRANTED, false)
    if (!prefs.getBoolean(ORB_GRANTED, false)) prefs.edit().putBoolean(ORB_GRANTED, true).apply()
    return false
}

/** Plain steps to the background setting on each maker's phone, from the app's info page. */
internal data class MakerGuide(val maker: String, val steps: List<String>)

internal fun makerGuide(manufacturer: String): MakerGuide {
    val open = "Tap Open settings below."
    return when (manufacturer.lowercase()) {
        "samsung" ->
            MakerGuide("Samsung", listOf(open, "Tap Battery.", "Choose Unrestricted."))
        "xiaomi",
        "redmi",
        "poco" ->
            MakerGuide(
                "Xiaomi",
                listOf(
                    open,
                    "Tap Battery saver, then No restrictions.",
                    "Go back and turn on Autostart.",
                ),
            )
        "oneplus" ->
            MakerGuide(
                "OnePlus",
                listOf(open, "Tap Battery usage.", "Turn on Allow background activity."),
            )
        "oppo",
        "realme" ->
            MakerGuide(
                if (manufacturer.equals("oppo", true)) "Oppo" else "Realme",
                listOf(open, "Tap Battery usage.", "Turn on Allow background activity."),
            )
        "vivo",
        "iqoo" ->
            MakerGuide(
                "Vivo",
                listOf(
                    open,
                    "Tap Battery, then Background power consumption.",
                    "Choose Don’t restrict.",
                ),
            )
        "huawei",
        "honor" ->
            MakerGuide(
                "Huawei",
                listOf(
                    open,
                    "Tap Battery, then App launch.",
                    "Choose Manage manually and turn all three on.",
                ),
            )
        "google" ->
            MakerGuide("Pixel", listOf(open, "Tap App battery usage.", "Choose Unrestricted."))
        else ->
            MakerGuide(
                "your phone",
                listOf(open, "Tap Battery or App battery usage.", "Choose Unrestricted."),
            )
    }
}

/** A value read from Android, read again each time the user comes back to the app. */
@Composable
internal fun <T> rememberOnResume(read: (Context) -> T): State<T> {
    val context = LocalContext.current
    val state = remember { mutableStateOf(read(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { state.value = read(context) }
    return state
}
