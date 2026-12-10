package com.littyl.listenfor

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

internal const val LAST_HEARD_MS = 12 * 60 * 60 * 1000L

/** The newest alert, if it still waits for an answer and is recent enough to remember. */
internal fun lastHeard(records: List<Entry>, now: Long): Entry? =
    records
        .filter { it.heldSeconds < 0 }
        .maxByOrNull { it.at }
        ?.takeIf { it.answer == "Unanswered" && now - it.at < LAST_HEARD_MS }

internal fun heardTitle(entry: Entry) =
    when {
        !entry.headsUp -> entry.name
        entry.name == "Knock" -> "Maybe a knock"
        else -> "Maybe ${entry.name}"
    }

/** "Knock at 3:05 · Right?", so an alert doesn't vanish into History. */
@Composable
internal fun LastHeard() {
    val app = LocalContext.current.engine
    // Decoded off the main thread, delivered on it.
    val saved = remember(app) { app.history.records.flowOn(Dispatchers.Default) }
    val records by
        saved.collectAsStateWithLifecycle(emptyList(), context = Dispatchers.Main.immediate)
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { now = System.currentTimeMillis() }
    val entry = lastHeard(records, now) ?: return
    LaunchedEffect(entry.id) {
        delay((entry.at + LAST_HEARD_MS - System.currentTimeMillis()).coerceAtLeast(0))
        now = System.currentTimeMillis()
    }
    fun answer(value: String) {
        // The notification and any paused film belong to the same alert.
        if (app.presenter.active.value?.id == entry.id) {
            if (value == "No") app.presenter.releasePlayback()
            app.presenter.dismiss()
        }
        app.scope.launch { app.feedback(entry.id, value) }
    }
    Panel {
        Row(
            Modifier.semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Glyph(soundIcon(entry.name), p.accent, 22)
            Label("${heardTitle(entry)} at ${eventTime(entry.at)} · Right?", bold = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Action("Yes", style = ButtonKind.Link, kind = Touch.Confirm, full = false) {
                answer("Yes")
            }
            Action(
                rejectLabel(entry.name, entry.headsUp),
                style = ButtonKind.Link,
                kind = Touch.Reject,
                full = false,
            ) {
                answer("No")
            }
        }
    }
}
