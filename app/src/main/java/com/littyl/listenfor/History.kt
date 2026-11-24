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

fun eventTime(at: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(at))

private fun day(at: Long): LocalDate =
    Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()

@Composable
fun HistoryScreen(records: List<Entry>, message: String, missed: () -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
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
        Action("Missed one?", R.drawable.ic_plus, ButtonKind.Secondary, click = missed)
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
                            Label(eventTime(entry.at), 14, p.muted)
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

@Composable
fun MissedSound(
    names: List<String>,
    live: Boolean,
    held: Int,
    back: () -> Unit,
    home: () -> Unit,
    save: (String) -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf(names.first()) }
    var open by remember { mutableStateOf(false) }
    val length = "$held second" + if (held == 1) "" else "s"
    Page(
        footer = {
            if (live)
                Action("Save last $length", R.drawable.ic_check, kind = Touch.Confirm) {
                    save(selected)
                }
            else Action("Go to Home", R.drawable.ic_home, click = home)
            Action("Cancel", style = ButtonKind.Link, click = back)
        }
    ) {
        Back("History", back)
        Title(
            "Missed a sound?",
            if (live)
                "We’ve held the last $length from your phone’s microphone. Which sound did you hear?"
            else "The last 30 seconds are available while Listen For is listening.",
        )
        if (live)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Label("Which sound?")
                Box {
                    Row(
                        Modifier.fillMaxWidth()
                            .background(p.panel, corner)
                            .border(1.dp, p.line, corner)
                            .touch { open = true }
                            .heightIn(min = 52.dp)
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Label(selected, mod = Modifier.weight(1f))
                        Glyph(R.drawable.ic_down, size = 16)
                    }
                    DropdownMenu(open, { open = false }, containerColor = p.panel) {
                        names.forEach { n ->
                            Box(
                                Modifier.fillMaxWidth()
                                    .touch {
                                        selected = n
                                        open = false
                                    }
                                    .padding(16.dp)
                            ) {
                                Label(n)
                            }
                        }
                    }
                }
            }
        Note(R.drawable.ic_mic, "Saved audio stays on this phone.")
    }
}
