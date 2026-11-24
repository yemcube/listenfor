package com.littyl.listenfor

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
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
    val alerts = records.filter { it.heldSeconds < 0 }
    val today = LocalDate.now()
    val week = alerts.filter { !day(it.at).isBefore(today.minusDays(6)) }
    Page {
        Title("History.")
        Panel {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Label("${week.size}", 56, p.accent, serif = true)
                Label("alerts this week", 22, serif = true)
            }
            Label(
                "${week.count { it.answer=="Yes" }} marked right · ${week.count { it.answer=="No" }} marked wrong",
                color = p.muted,
            )
        }
        Action("Missed a sound", R.drawable.ic_plus, ButtonKind.Secondary, click = missed)
        if (message.isNotEmpty()) Label(message, color = p.accent)
        Column(Modifier.entrance()) {
            val rows = if (expanded) alerts else alerts.take(4)
            for ((date, entries) in rows.groupBy { day(it.at) }) {
                Gap(12)
                Group(
                    when (date) {
                        today -> "Today"
                        today.minusDays(1) -> "Yesterday"
                        else -> date.format(DateTimeFormatter.ofPattern("EEEE, MMM d"))
                    }
                )
                entries.forEach { entry ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 8.dp),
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
                        Label(entry.answer, 14, p.muted)
                    }
                    if (entry.answer == "Unanswered")
                        Row {
                            for ((label, value) in
                                listOf("Yes, it was" to "Yes", "Not a knock" to "No")) Action(
                                label,
                                style = ButtonKind.Link,
                                full = false,
                            ) {
                                scope.launch { app.feedback(entry.id, value) }
                            }
                        }
                    Line()
                }
            }
            if (alerts.size > 4)
                Action(
                    if (expanded) "Show fewer" else "Show all alerts",
                    style = ButtonKind.Link,
                    full = false,
                ) {
                    expanded = !expanded
                }
        }
        val saved = records.filter { it.heldSeconds >= 0 }
        if (saved.isNotEmpty())
            Column {
                Group("Saved missed sounds")
                saved.forEach {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 12.dp),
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
