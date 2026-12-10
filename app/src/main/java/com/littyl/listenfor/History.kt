package com.littyl.listenfor

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Date
import kotlinx.coroutines.launch

fun eventTime(at: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(at))

private fun day(at: Long): LocalDate =
    Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()

@Composable
fun HistoryScreen(records: List<Entry>, message: String, missed: () -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val app = androidx.compose.ui.platform.LocalContext.current.engine
    val scope = rememberCoroutineScope()
    val alerts = remember(records) { records.filter { it.heldSeconds < 0 } }
    val saved = remember(records) { records.filter { it.heldSeconds >= 0 } }
    val today = LocalDate.now()
    val week = remember(alerts, today) { alerts.filter { !day(it.at).isBefore(today.minusDays(6)) } }
    // Only the rows on screen are composed, so a long history scrolls as well as a short one.
    val days =
        remember(alerts, expanded) {
            (if (expanded) alerts else alerts.take(4)).groupBy { day(it.at) }
        }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item("title") { Title("History.") }
        if (alerts.isEmpty())
            item("empty") {
                Column(
                    Modifier.entrance().fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Emblem(R.drawable.ic_ear)
                    Label("All quiet so far.", 28, serif = true, center = true)
                    Label(
                        "Knocks and rings show up here, so you can say which ones were right.",
                        color = p.muted,
                        center = true,
                    )
                }
            }
        else
            item("week") {
                Panel {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Label("${week.size}", 56, p.accent, serif = true)
                        Label(
                            if (week.size == 1) "alert this week" else "alerts this week",
                            22,
                            serif = true,
                        )
                    }
                    Label(
                        "${week.count { it.answer=="Yes" }} marked right · ${week.count { it.answer=="No" }} marked wrong",
                        color = p.muted,
                    )
                }
            }
        item("missed") {
            Action("Missed a sound", R.drawable.ic_plus, ButtonKind.Secondary, click = missed)
        }
        if (message.isNotEmpty()) item("message") { Label(message, color = p.accent) }
        for ((date, entries) in days) {
            item("day-$date", "day") {
                Group(
                    when (date) {
                        today -> "Today"
                        today.minusDays(1) -> "Yesterday"
                        else -> date.format(DateTimeFormatter.ofPattern("EEEE, MMM d"))
                    }
                )
            }
            items(entries, { it.id }, { "alert" }) { entry ->
                Column(Modifier.animateItem()) {
                    Row(
                        Modifier.fillMaxWidth()
                            .heightIn(min = 64.dp)
                            .padding(bottom = 8.dp)
                            .semantics(mergeDescendants = true) {},
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier.size(40.dp).background(p.panel, corner),
                            contentAlignment = Alignment.Center,
                        ) {
                            Glyph(soundIcon(entry.name), p.accent)
                        }
                        Column(Modifier.weight(1f)) {
                            Label(entry.name, bold = true)
                            Label(
                                (if (entry.headsUp) "Heads-up" else "Alert") +
                                    " · " +
                                    eventTime(entry.at),
                                14,
                                p.muted,
                            )
                        }
                        Glyph(
                            when (entry.answer) {
                                "Yes" -> R.drawable.ic_check
                                "No" -> R.drawable.ic_no
                                else -> R.drawable.ic_circle
                            },
                            p.muted,
                            17,
                        )
                        Label(
                            if (entry.answer == "Unanswered") "No reply yet" else entry.answer,
                            14,
                            p.muted,
                        )
                    }
                    if (entry.answer == "Unanswered")
                        Row {
                            for ((label, value) in
                                listOf(
                                    "Yes, it was" to "Yes",
                                    rejectLabel(entry.name, entry.headsUp) to "No",
                                )) Action(
                                label,
                                style = ButtonKind.Link,
                                kind = if (value == "Yes") Touch.Confirm else Touch.Reject,
                                full = false,
                            ) {
                                scope.launch { app.feedback(entry.id, value) }
                            }
                        }
                    Line()
                }
            }
        }
        if (alerts.size > 4)
            item("more") {
                Action(
                    if (expanded) "Show fewer" else "Show all alerts",
                    style = ButtonKind.Link,
                    full = false,
                ) {
                    expanded = !expanded
                }
            }
        if (saved.isNotEmpty()) {
            item("saved") { Group("Saved missed sounds") }
            items(saved, { "saved-" + it.id }, { "saved" }) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Glyph(soundIcon(it.name))
                    Label(it.name, bold = true, mod = Modifier.weight(1f))
                    Label("${it.heldSeconds} s", 14, p.muted)
                }
            }
        }
    }
}
