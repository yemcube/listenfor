package com.littyl.listenfor

import androidx.compose.runtime.*

@Composable
internal fun ProfileScreen(app: ListenFor, name: String, back: () -> Unit) {
    var offset by remember(name) { mutableFloatStateOf(app.profiles.offset(name)) }
    Page {
        Back("Sounds", back)
        Title(name)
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
