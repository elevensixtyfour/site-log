package app.sitelog

import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Bottom tabs on the home screen: the officer's own sites, and the portal's live applications. */
@Composable
fun HomeTabs(
    openSite: (String) -> Unit,
    openCamera: (String) -> Unit,
    openSettings: () -> Unit,
    openVisits: () -> Unit,
    openPortal: (String, String) -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(0) }
    val mode by Store.mode.collectAsState()
    // Building Control and Enforcement don't use the planning portal, so there's no Applications tab.
    if (mode != WorkMode.PLANNING) {
        Box(Modifier.fillMaxSize().navigationBarsPadding()) { HomeScreen(openSite, openCamera, openSettings, openVisits) }
        return
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            if (tab == 0) HomeScreen(openSite, openCamera, openSettings, openVisits)
            else ApplicationsScreen(openPortal, openVisits, openSettings)
        }
        Box(Modifier.fillMaxWidth().background(Ink.Paper)) { DotRule() }
        Row(Modifier.fillMaxWidth().background(Ink.Paper).navigationBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp)) {
            listOf("My sites", "Applications").forEachIndexed { i, label ->
                val on = tab == i
                Box(
                    Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(22.dp))
                        .background(if (on) Ink.Black else Color.Transparent).clickable { tab = i },
                    contentAlignment = Alignment.Center,
                ) {
                    FitText(label.uppercase(), MaterialTheme.typography.labelLarge, Modifier.padding(horizontal = 10.dp), color = if (on) Ink.OnInk else Ink.Grey)
                }
            }
        }
    }
}

private val syncTime = SimpleDateFormat("d MMM, HH:mm", Locale.UK)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ApplicationsScreen(openPortal: (String, String) -> Unit, openVisits: () -> Unit, openSettings: () -> Unit) {
    val updater by Updater.state.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val apps by Applications.all.collectAsState()
    val syncedAt by Applications.syncedAt.collectAsState()
    val mine by Store.myOfficer.collectAsState()
    // Opens on the user's own cases every time; picking someone else only lasts until the tab is left.
    var officer by rememberSaveable(mine) { mutableStateOf(mine) }
    val fields by Store.appFields.collectAsState()
    val sort by Store.appSort.collectAsState()
    val visits by Visits.all.collectAsState()
    val sites by Repo.sites.collectAsState()

    var query by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var syncing by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0 to 0) }
    var problem by remember { mutableStateOf<String?>(null) }
    var showOptions by rememberSaveable { mutableStateOf(false) }

    fun sync() {
        if (syncing) return
        syncing = true; problem = null; progress = 0 to 0
        scope.launch {
            try {
                Applications.sync { d, t -> progress = d to t }
            } catch (e: Exception) {
                Diag.error("APPS", "sync failed", e)
                problem = "Couldn't reach the planning portal. Check your connection and try again."
            }
            syncing = false
        }
    }
    LaunchedEffect(Unit) { if (System.currentTimeMillis() - syncedAt > Applications.STALE_MS) sync() }

    val officers = remember(apps) { Applications.officers(apps) }
    // First load: if the cover-page name matches an officer on the portal, that's the user.
    LaunchedEffect(officers) {
        if (Store.myOfficer.value == null) Applications.matchOfficer(officers, Store.officer.value)?.let { Store.setMyOfficer(it) }
    }
    // Sites already visited with their PDF uploaded are ticked off and kept out of the list unless asked for.
    val visited = remember(sites) { Applications.visitedRefs(sites) }
    var showVisited by rememberSaveable { mutableStateOf(false) }
    val matching = remember(apps, officer, query, sort) { Applications.sort(Applications.filter(apps, officer, query), sort) }
    val hiddenCount = matching.count { it.ref in visited }
    val shown = if (showVisited) matching else matching.filterNot { it.ref in visited }
    val today = Visits.day(System.currentTimeMillis())
    val tomorrow = Visits.day(System.currentTimeMillis() + 24L * 60 * 60 * 1000)
    val plannedToday = remember(visits) { visits.filter { it.day == today }.map { it.ref }.toSet() }
    val plannedTomorrow = remember(visits) { visits.filter { it.day == tomorrow }.map { it.ref }.toSet() }
    val mySites = remember(sites) { sites.map { it.ref }.toSet() }
    val suggestions = if (query.isBlank()) emptyList() else officers.filter { it.contains(query.trim(), ignoreCase = true) && it != officer }.take(6)

    fun add(day: String, label: String) {
        val chosen = apps.filter { it.id in selected }
        val created = Applications.addToVisits(chosen, day)
        val n = chosen.size
        Toast.makeText(ctx, "Added ${if (n == 1) "1 application" else "$n applications"} to $label's visits" +
            if (created > 0) " ($created new on My sites)" else "", Toast.LENGTH_LONG).show()
        selected = emptySet()
    }

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Applications") {
            IconAction(androidx.compose.material.icons.Icons.Filled.DateRange, "Visits", onClick = openVisits)
            IconAction(androidx.compose.material.icons.Icons.Filled.Refresh, "Refresh", enabled = !syncing) { sync() }
            IconAction(androidx.compose.material.icons.Icons.Filled.Settings, "Settings", dot = updater.updateAvailable, onClick = openSettings)
        }
        if (syncing) {
            val (d, t) = progress
            if (t > 0) LinearProgressIndicator(progress = { d / t.toFloat() }, color = Ink.Accent, trackColor = Ink.LightGrey, modifier = Modifier.fillMaxWidth().height(2.dp))
            else LinearProgressIndicator(color = Ink.Accent, trackColor = Ink.LightGrey, modifier = Modifier.fillMaxWidth().height(2.dp))
        } else Box(Modifier.height(2.dp))

        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            item {
                val status = when {
                    syncing && progress.second > 0 -> "Loading details ${progress.first} of ${progress.second}…"
                    syncing -> "Fetching live applications from the planning portal…"
                    syncedAt == 0L -> "Live applications from the planning portal."
                    else -> "${apps.size} live applications · updated ${syncTime.format(Date(syncedAt))}"
                }
                Text(status, style = MaterialTheme.typography.bodySmall, color = Ink.Grey, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
                problem?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = Ink.Accent, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Ink.AccentSoft).padding(12.dp))
                    Spacer(Modifier.height(10.dp))
                }
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    label = { Text("Search officer, reference, address…") },
                    singleLine = true, colors = fqFieldColors(), modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    trailingIcon = if (query.isNotEmpty()) ({ SmallAction("✕") { query = "" } }) else null,
                )
                // Officer filter: the chosen one, then matches for what's typed.
                val others = mine != null && officer != mine
                if (officer != null || suggestions.isNotEmpty() || others) {
                    FlowRow(
                        Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        officer?.let { Chip(if (it == mine) "My cases: $it  ✕" else "Officer: $it  ✕", on = true) { officer = null } }
                        if (others) Chip("Back to my cases", on = false) { officer = mine; query = "" }
                        if (officer != null && officer != mine) SmallAction("Set as me", Ink.Accent) { Store.setMyOfficer(officer) }
                        suggestions.forEach { name ->
                            Chip("Officer: $name", on = false) { officer = name; query = ""; focus.clearFocus() }
                        }
                    }
                }
                if (officer == null && query.isBlank() && officers.isNotEmpty()) {
                    Text(
                        if (mine == null) "Officers · pick yours and tap Set as me, or set it in Settings" else "Officers",
                        style = MaterialTheme.typography.labelSmall, color = Ink.Grey, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp),
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(officers) { name -> Chip(name, on = false) { officer = name } }
                    }
                }

                Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    FitText(
                        if (shown.size == 1) "1 application" else "${shown.size} applications",
                        MaterialTheme.typography.titleMedium, Modifier.weight(1f).padding(end = 8.dp),
                    )
                    SmallAction(if (showOptions) "Done" else "Sort & show", Ink.Accent) { showOptions = !showOptions }
                }
                if (hiddenCount > 0) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (showVisited) "Including $hiddenCount visited (PDF uploaded)"
                        else "$hiddenCount visited with PDF uploaded · hidden",
                        style = MaterialTheme.typography.bodySmall, color = Ink.Grey, modifier = Modifier.weight(1f),
                    )
                    SmallAction(if (showVisited) "Hide" else "Show", Ink.Accent) { showVisited = !showVisited }
                }
                if (showOptions) {
                    Text("Sort by", style = MaterialTheme.typography.labelSmall, color = Ink.Grey, modifier = Modifier.padding(top = 8.dp, bottom = 6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppSort.entries.forEach { s -> Chip(s.label, on = sort == s) { Store.setAppSort(s) } }
                    }
                    Text("Show", style = MaterialTheme.typography.labelSmall, color = Ink.Grey, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppField.entries.forEach { f ->
                            Chip(f.label, on = f in fields) { Store.setAppFields(if (f in fields) fields - f else fields + f) }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
                if (shown.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                    val allOn = shown.all { it.id in selected }
                    SmallAction(if (allOn) "Clear selection" else "Select all ${shown.size}") {
                        selected = if (allOn) selected - shown.map { it.id }.toSet() else selected + shown.map { it.id }
                    }
                }
            }
            if (shown.isEmpty() && !syncing) item {
                Text(
                    if (apps.isEmpty()) "Nothing loaded yet. Tap Refresh to fetch the live applications."
                    else if (hiddenCount > 0) "All done: every matching application has been visited and its PDF uploaded."
                    else "No live applications match.",
                    style = MaterialTheme.typography.bodyMedium, color = Ink.Grey, modifier = Modifier.padding(vertical = 16.dp),
                )
            }
            items(shown, key = { it.id }) { a ->
                AppCard(
                    a, fields,
                    selected = a.id in selected,
                    badge = when {
                        a.ref in visited -> "VISITED ✓"
                        a.ref in plannedToday -> "TODAY"
                        a.ref in plannedTomorrow -> "TOMORROW"
                        a.ref in mySites -> "ON MY SITES"
                        else -> null
                    },
                    today = today,
                    onToggle = { selected = if (a.id in selected) selected - a.id else selected + a.id },
                    onOpen = { openPortal(a.ref, a.id) },
                )
            }
        }

        if (selected.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().background(Ink.PaperDeep).padding(horizontal = 20.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FitText(
                        "Add ${if (selected.size == 1) "1 application" else "${selected.size} applications"} to visits",
                        MaterialTheme.typography.titleMedium, Modifier.weight(1f).padding(end = 8.dp),
                    )
                    SmallAction("Cancel", Ink.Grey) { selected = emptySet() }
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton("Today", { add(today, "today") }, Modifier.weight(1f), color = Ink.Accent)
                    PillButton("Tomorrow", { add(tomorrow, "tomorrow") }, Modifier.weight(1f), filled = false)
                }
            }
        }
    }
}

@Composable
private fun Chip(text: String, on: Boolean, onClick: () -> Unit) {
    Text(
        text, style = MaterialTheme.typography.labelMedium, color = if (on) Ink.OnInk else Ink.Black,
        modifier = Modifier.clip(RoundedCornerShape(16.dp))
            .then(if (on) Modifier.background(Ink.Black) else Modifier.border(1.dp, Ink.LightGrey, RoundedCornerShape(16.dp)))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppCard(
    a: PortalApp, fields: Set<AppField>, selected: Boolean, badge: String?, today: String,
    onToggle: () -> Unit, onOpen: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(20.dp))
            .background(if (selected) Ink.AccentSoft else Ink.Card)
            .then(if (selected) Modifier.border(1.5.dp, Ink.Accent, RoundedCornerShape(20.dp)) else Modifier)
            .clickable(onClick = onToggle).padding(start = 12.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
    ) {
        // Selection box.
        Box(
            Modifier.padding(top = 4.dp).size(22.dp).clip(RoundedCornerShape(6.dp))
                .then(if (selected) Modifier.background(Ink.Accent) else Modifier.border(1.5.dp, Ink.Black, RoundedCornerShape(6.dp))),
            contentAlignment = Alignment.Center,
        ) { if (selected) Text("✓", color = Color.White, style = MaterialTheme.typography.labelLarge) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // The reference links to the application's page on the portal.
                Text(
                    a.ref + " ›", style = MaterialTheme.typography.titleMedium, color = Ink.Accent,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onOpen).padding(vertical = 2.dp),
                )
                Spacer(Modifier.weight(1f))
                badge?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = Ink.Accent) }
            }
            if (AppField.Address in fields && a.address.isNotBlank())
                Text(a.oneLineAddress, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (AppField.Proposal in fields && a.proposal.isNotBlank())
                Text(a.proposal, style = MaterialTheme.typography.bodySmall, color = Ink.Grey, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            val facts = buildList {
                if (AppField.Officer in fields) add("Officer" to a.officer.ifBlank { if (a.detailed) "Unassigned" else "–" })
                if (AppField.Type in fields) add("Type" to a.type.ifBlank { "–" })
                if (AppField.Received in fields) add("Received" to Applications.pretty(a.received))
                if (AppField.Valid in fields) add("Valid" to Applications.pretty(a.valid))
                if (AppField.Target in fields) add("Decision due" to Applications.pretty(a.target))
                if (AppField.Comments in fields) add("Comments by" to Applications.pretty(a.comments))
                if (AppField.Status in fields) add("Status" to a.status.ifBlank { "–" })
                if (AppField.Decision in fields) add("Decision" to a.decision.ifBlank { "–" } + if (a.decided.isNotEmpty()) " (${Applications.pretty(a.decided)})" else "")
                if (AppField.Ward in fields) add("Ward" to a.ward.ifBlank { "–" })
                if (AppField.Parish in fields) add("Parish" to a.parish.ifBlank { "–" })
            }
            if (facts.isNotEmpty()) FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                facts.forEach { (k, v) ->
                    val overdue = k == "Decision due" && a.target.isNotEmpty() && a.target < today
                    Column {
                        Text(k.uppercase(), style = MaterialTheme.typography.labelSmall, color = Ink.Grey)
                        Text(v + if (overdue) " · overdue" else "", style = MaterialTheme.typography.bodySmall, color = if (overdue) Ink.Accent else Ink.Black)
                    }
                }
            }
        }
    }
}
