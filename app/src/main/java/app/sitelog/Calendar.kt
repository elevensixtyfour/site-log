package app.sitelog

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** Month calendar of site visits; pick a day to see the sites visited, add a visit by hand or share the month. */
@Composable
fun CalendarScreen(onBack: () -> Unit, openSite: (String) -> Unit) {
    val ctx = LocalContext.current
    val mode by Store.mode.collectAsState()
    val allVisits by Visits.all.collectAsState()
    val allSites by Repo.sites.collectAsState()
    // Each mode keeps its own visits and sites.
    val visits = allVisits.filter { it.mode == mode }
    val sites = allSites.filter { it.mode == mode }
    val today = remember { Visits.day(System.currentTimeMillis()) }
    var month by remember { mutableStateOf(Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1) }.timeInMillis) }
    var selected by remember { mutableStateOf(today) }
    var adding by remember { mutableStateOf(false) }
    // The visit (day + ref) whose ✕ is showing after a long press.
    var armed by remember { mutableStateOf<Pair<String, String>?>(null) }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current

    val cal = Calendar.getInstance().apply { timeInMillis = month }
    val monthKey = SimpleDateFormat("yyyy-MM", Locale.UK).format(cal.time)
    val monthName = SimpleDateFormat("MMMM yyyy", Locale.UK).format(cal.time)
    val inMonth = visits.filter { it.day.startsWith(monthKey) }
    val byDay = inMonth.groupBy { it.day }

    fun shift(n: Int) { month = Calendar.getInstance().apply { timeInMillis = month; add(Calendar.MONTH, n) }.timeInMillis }

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Visits", onBack) {
            SmallAction("Share") {
                val text = monthText(monthName, inMonth)
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Site visits – $monthName").putExtra(Intent.EXTRA_TEXT, text), "Share $monthName visits"))
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SmallAction("‹") { shift(-1) }
                Text(monthName, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                SmallAction("›") { shift(1) }
            }
            Text(
                plural(inMonth.map { it.ref }.distinct().size, "site") + " · " + plural(inMonth.size, "visit") + " · " + plural(byDay.size, "day") + " out",
                style = MaterialTheme.typography.labelSmall, color = Ink.Grey, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            )
            // Weekday header, Monday first.
            Row(Modifier.fillMaxWidth()) {
                listOf("M", "T", "W", "T", "F", "S", "S").forEach {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = Ink.Grey, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                }
            }
            val days = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
            val lead = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 // Monday = 0
            val cells = List(lead) { 0 } + (1..days).toList()
            cells.chunked(7).forEach { week ->
                Row(Modifier.fillMaxWidth()) {
                    week.forEach { d ->
                        val key = if (d == 0) "" else "%s-%02d".format(monthKey, d)
                        val count = byDay[key]?.size ?: 0
                        val isSel = key == selected
                        Box(
                            Modifier.weight(1f).aspectRatio(1f).padding(3.dp).clip(RoundedCornerShape(12.dp))
                                .background(if (isSel) Ink.Black else if (count > 0) Ink.AccentSoft else Color.Transparent)
                                .then(if (key == today && !isSel) Modifier.border(1.5.dp, Ink.Accent, RoundedCornerShape(12.dp)) else Modifier)
                                .then(if (d > 0) Modifier.clickable { selected = key } else Modifier),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (d > 0) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("$d", style = MaterialTheme.typography.labelLarge, color = if (isSel) Ink.OnInk else Ink.Black)
                                if (count > 0) Box(Modifier.padding(top = 2.dp).size(if (count > 1) 14.dp else 6.dp).clip(CircleShape).background(Ink.Accent), contentAlignment = Alignment.Center) {
                                    if (count > 1) Text("$count", style = MaterialTheme.typography.labelSmall, color = Color.White)
                                }
                            }
                        }
                    }
                    repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
                }
            }

            val selDate = remember(selected) { runCatching { SimpleDateFormat("yyyy-MM-dd", Locale.UK).parse(selected) }.getOrNull() }
            SectionHeader(selDate?.let { SimpleDateFormat("EEEE d MMMM", Locale.UK).format(it) } ?: selected) {
                SmallAction("+ Add visit", Ink.Accent) { adding = true }
            }
            val dayVisits = visits.filter { it.day == selected }
            if (dayVisits.isEmpty()) Text("No site visits logged.", style = MaterialTheme.typography.bodyMedium, color = Ink.Grey, modifier = Modifier.padding(vertical = 8.dp))
            dayVisits.forEach { v ->
                val exists = sites.any { it.ref == v.ref }
                val isArmed = armed == (v.day to v.ref)
                // Tap opens the site; long press shows a ✕ that removes the visit from this day (photos are kept).
                @OptIn(ExperimentalFoundationApi::class)
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(16.dp)).background(Ink.Card)
                        .then(if (isArmed) Modifier.border(1.5.dp, Ink.Accent, RoundedCornerShape(16.dp)) else Modifier)
                        .combinedClickable(
                            onClick = { if (armed != null) armed = null else if (exists) openSite(v.ref) },
                            onLongClick = { haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); armed = v.day to v.ref },
                        ).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(v.ref, style = MaterialTheme.typography.titleMedium)
                        if (v.address.isNotBlank()) Text(v.address, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            (if (v.photos > 0) "${v.photos} PHOTO${if (v.photos == 1) "" else "S"}" else "VISITED, NO PHOTOS") + if (!exists) " · REMOVED FROM PHONE" else "",
                            style = MaterialTheme.typography.labelSmall, color = Ink.Grey, modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    if (isArmed) Box(
                        Modifier.padding(start = 10.dp).size(36.dp).clip(CircleShape).background(Ink.Accent)
                            .clickable {
                                Visits.remove(v); armed = null
                                Diag.log("SITE", "visit to ${v.ref} removed from ${v.day}")
                                android.widget.Toast.makeText(ctx, "Removed ${v.ref} from this day", android.widget.Toast.LENGTH_SHORT).show()
                            },
                        contentAlignment = Alignment.Center,
                    ) { Text("✕", color = Color.White, style = MaterialTheme.typography.labelLarge) }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (adding) {
        AlertDialog(
            onDismissRequest = { adding = false }, containerColor = Ink.Paper,
            title = { Text("Add visit", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Which site did you visit on this day?", style = MaterialTheme.typography.bodyMedium, color = Ink.Grey, modifier = Modifier.padding(bottom = 8.dp))
                    if (sites.isEmpty()) Text("Add the site first.", style = MaterialTheme.typography.bodyMedium)
                    sites.sortedBy { it.ref }.forEach { s ->
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                            Visits.addManual(selected, s.ref, s.address)
                            Diag.log("SITE", "visit to ${s.ref} logged by hand for $selected")
                            adding = false
                        }.padding(vertical = 10.dp, horizontal = 6.dp)) {
                            Text(s.ref, style = MaterialTheme.typography.titleMedium)
                            if (s.address.isNotBlank()) Text(s.address, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { adding = false }) { Text("CANCEL", color = Ink.Grey, style = MaterialTheme.typography.labelLarge) } },
        )
    }
}

/** Plain-text list of a month's visits, day by day (for timesheets or e-mail). */
fun monthText(monthName: String, visits: List<Visit>): String = buildString {
    appendLine("Site visits – $monthName")
    appendLine()
    val fmtIn = SimpleDateFormat("yyyy-MM-dd", Locale.UK)
    val fmtOut = SimpleDateFormat("EEE d MMM", Locale.UK)
    visits.groupBy { it.day }.toSortedMap().forEach { (day, vs) ->
        appendLine(runCatching { fmtOut.format(fmtIn.parse(day)!!) }.getOrDefault(day))
        vs.forEach { v ->
            append("  ${v.ref}")
            if (v.address.isNotBlank()) append(" – ${v.address}")
            append(if (v.photos > 0) " (${plural(v.photos, "photo")})" else " (no photos)")
            appendLine()
        }
    }
    if (visits.isEmpty()) appendLine("No visits logged.")
}

private fun plural(n: Int, word: String) = "$n $word" + if (n == 1) "" else "s"
