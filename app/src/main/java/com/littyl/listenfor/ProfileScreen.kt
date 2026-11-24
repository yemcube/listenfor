package com.littyl.listenfor

import androidx.compose.runtime.*

@Composable
internal fun ProfileScreen(app: ListenFor, name: String, back: () -> Unit) {
    var offset by remember(name) { mutableFloatStateOf(app.profiles.offset(name)) }
    Page {
        Back("Sounds", back)
        Title(name)
        val id = app.profiles.soundId(name)
        if (
            app.profiles.info(name)?.knock == true ||
                app.doors.current[name]?.profile?.kind == "knock"
        ) {
            var single by remember {
                mutableStateOf(app.preferences.getBoolean("single-$id", false))
            }
            Choice(
                "Listen for one knock",
                "One matching tap can alert. Other taps may sound alike.",
                single,
                true,
            ) {
                single = !single
                app.preferences.edit().putBoolean("single-$id", single).apply()
                app.profiles.revision.value++
            }
        }
        app.doors.current[name]?.spot?.takeIf { it.isNotBlank() }?.let { Label("Tuned for $it") }
        Group("Sensitivity")
        for ((value, label) in listOf(.05f to "Low", 0f to "Normal", -.05f to "High")) {
            Choice(
                label,
                when (value) {
                    .05f -> "Fewer alerts"
                    -.05f -> "Hear quieter sounds"
                    else -> "Usual alert level"
                },
                value == offset,
            ) {
                app.profiles.setOffset(name, value)
                offset = value
            }
        }
    }
}
