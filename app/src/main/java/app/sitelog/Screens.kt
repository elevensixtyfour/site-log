package app.sitelog

import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val shortTime = SimpleDateFormat("d MMM, HH:mm", Locale.UK)
private val longTime = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.UK)

fun statusLine(site: Site): String {
    val n = site.photos.size
    val photos = if (n == 1) "1 PHOTO" else "$n PHOTOS"
    val tag = if (Ref.isPre(site.ref)) "PRE-APP · " else ""
    return tag + when {
        n == 0 -> "NO PHOTOS YET"
        site.isDone -> "$photos · SAVED ${shortTime.format(Date(site.uploadedAt!!)).uppercase()} · ${site.uploadedTo?.uppercase()}"
        site.uploadedAt != null && n > site.uploadedPhotos -> "$photos · ${n - site.uploadedPhotos} NEW SINCE LAST SAVE"
        site.uploadedAt != null -> "$photos · CHANGED SINCE LAST SAVE"
        else -> "$photos · NOT SAVED YET"
    }
}

@Composable
fun ScreenTitle(title: String, onBack: (() -> Unit)? = null, actions: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            Text(
                "‹", style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onBack).padding(horizontal = 12.dp, vertical = 2.dp),
            )
        } else Spacer(Modifier.width(12.dp))
        // Shrinks to fit rather than cutting the title off (large system font sizes, narrow phones).
        val base = MaterialTheme.typography.titleLarge
        var scale by remember(title) { mutableStateOf(1f) }
        Text(
            title, style = base.copy(fontSize = base.fontSize * scale), modifier = Modifier.weight(1f), maxLines = 1, softWrap = false,
            overflow = if (scale <= 0.6f) TextOverflow.Ellipsis else TextOverflow.Clip,
            onTextLayout = { if (it.hasVisualOverflow && scale > 0.6f) scale -= 0.05f },
        )
        actions()
    }
}

/** A round icon button for the title bar; [dot] marks something new (an update for Settings). */
@Composable
fun IconAction(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, dot: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(22.dp)).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.material3.Icon(icon, contentDescription = description, tint = if (enabled) Ink.Black else Ink.Grey, modifier = Modifier.size(24.dp))
        if (dot) Box(Modifier.align(Alignment.TopEnd).padding(top = 9.dp, end = 9.dp).size(8.dp).clip(RoundedCornerShape(4.dp)).background(Ink.Accent))
    }
}

/** One line of text that shrinks (down to 60%) to fit its space instead of wrapping or being cut off. */
@Composable
fun FitText(
    text: String, style: androidx.compose.ui.text.TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified,
    minScale: Float = 0.6f,
) {
    var scale by remember(text) { mutableStateOf(1f) }
    Text(
        text, style = style.copy(fontSize = style.fontSize * scale), color = color, modifier = modifier, maxLines = 1, softWrap = false,
        overflow = if (scale <= minScale) TextOverflow.Ellipsis else TextOverflow.Clip,
        onTextLayout = { if (it.hasVisualOverflow && scale > minScale) scale -= 0.05f },
    )
}

@Composable
fun SmallAction(text: String, color: Color = Ink.Black, onClick: () -> Unit) {
    Text(
        text.uppercase(), color = color, style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
    )
}

// ---------------------------------------------------------------- Home

@Composable
fun HomeScreen(openSite: (String) -> Unit, openCamera: (String) -> Unit, openSettings: () -> Unit, openVisits: () -> Unit) {
    val allSites by Repo.sites.collectAsState()
    val mode by Store.mode.collectAsState()
    val sites = allSites.filter { it.mode == mode }
    val updater by Updater.state.collectAsState()
    var adding by remember { mutableStateOf(false) }
    val active = sites.filterNot { it.isDone }.sortedByDescending { it.createdAt }
    val done = sites.filter { it.isDone }.sortedByDescending { it.uploadedAt }

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Site Log") {
            IconAction(androidx.compose.material.icons.Icons.Filled.DateRange, "Visits", onClick = openVisits)
            IconAction(androidx.compose.material.icons.Icons.Filled.Settings, "Settings", dot = updater.updateAvailable, onClick = openSettings)
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
        ) {
            item {
                if (mode != WorkMode.PLANNING) Text(
                    "${mode.label.uppercase()} MODE", style = MaterialTheme.typography.labelMedium, color = Ink.Accent, modifier = Modifier.padding(top = 4.dp),
                )
                Text(
                    if (mode == WorkMode.PLANNING) "Add application references before you go out, then pick one on site to take its photos."
                    else "Add ${mode.label.lowercase().replace("planning ", "")} references, addresses and descriptions before you go out, then pick one on site to take its photos.",
                    style = MaterialTheme.typography.bodyMedium, color = Ink.Grey, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
                )
                PillButton("+ Add site", { adding = true }, Modifier.fillMaxWidth(), color = Ink.Accent)
            }
            item { SectionHeader("To visit · ${active.size}") }
            if (active.isEmpty()) item {
                Text(if (mode == WorkMode.PLANNING) "Nothing waiting. Add a reference like WL/2026/01234." else "Nothing waiting. Tap + Add site to add a ${mode.label} case.", style = MaterialTheme.typography.bodyMedium, color = Ink.Grey, modifier = Modifier.padding(vertical = 12.dp))
            }
            items(active, key = { it.ref }) { SiteCard(it, { openSite(it.ref) }, { openCamera(it.ref) }) }
            if (done.isNotEmpty()) {
                item { SectionHeader("Saved · ${done.size}") }
                items(done, key = { it.ref }) { SiteCard(it, { openSite(it.ref) }, null) }
            }
        }
    }
    if (adding) SiteDialog(null, onDismiss = { adding = false })
}

@Composable
private fun SiteCard(site: Site, onClick: () -> Unit, onCamera: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(20.dp)).background(Ink.Card)
            .clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            // Always one line: shrinks to fit beside the Camera button, at any font size.
            FitText(site.ref, MaterialTheme.typography.displaySmall, minScale = 0.4f)
            if (site.address.isNotBlank()) Text(site.address, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(statusLine(site), style = MaterialTheme.typography.labelSmall, color = if (site.isDone) Ink.Accent else Ink.Grey, modifier = Modifier.padding(top = 6.dp))
        }
        if (onCamera != null) {
            Spacer(Modifier.width(12.dp))
            PillButton("Camera", onCamera, color = Ink.Black)
        }
    }
}

// ---------------------------------------------------------------- Add / edit site

/** Shows the 9 typed digits as 2026/01234 (the WL/ is the field's fixed prefix). */
private object RefDigitsTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val d = text.text
        val out = if (d.length > 4) d.take(4) + "/" + d.drop(4) else d
        return TransformedText(AnnotatedString(out), object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = if (offset > 4) offset + 1 else offset
            override fun transformedToOriginal(offset: Int) = if (offset > 4) offset - 1 else offset
        })
    }
}

@Composable
fun SiteDialog(existing: Site?, onDismiss: () -> Unit, onRenamed: (String) -> Unit = {}) {
    val ctx = LocalContext.current
    var field by remember {
        val d = existing?.let { Ref.digits(it.ref) } ?: Ref.currentYearDigits()
        mutableStateOf(TextFieldValue(d, TextRange(d.length)))
    }
    val digits = field.text
    // WL = planning application (looked up on the portal); PRE = pre-app (internal: address and description typed in).
    var kind by remember { mutableStateOf(existing?.let { Ref.prefix(it.ref) } ?: Ref.WL) }
    val pre = kind == Ref.PRE
    // Building Control / Enforcement: a free-text reference; like pre-apps, nothing comes from the portal.
    val mode = existing?.mode ?: Store.mode.value
    val planning = mode == WorkMode.PLANNING
    var freeRef by remember { mutableStateOf(if (planning) "" else existing?.ref ?: "") }
    val manual = pre || !planning
    // Typed text is kept as-is (rewriting it while typing fights the keyboard); it's tidied to upper case here.
    fun currentRef() = if (planning) Ref.format(digits, kind) else Ref.tidyFree(freeRef).trim()
    var description by remember { mutableStateOf(existing?.proposal ?: "") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (existing == null) runCatching { focus.requestFocus() } }
    var address by remember { mutableStateOf(existing?.address ?: "") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    var added by remember { mutableStateOf(0) }
    val problem = if (planning) Ref.problem(digits) else Ref.problemFree(Ref.tidyFree(freeRef))
    // Once the reference is complete, look it up on the planning portal and offer its address.
    var found by remember { mutableStateOf<Portal.App?>(null) }
    var lookupNote by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(digits, kind) {
        found = null; lookupNote = null
        val ref = Ref.format(digits, kind)
        if (manual || !Ref.isValid(ref)) return@LaunchedEffect
        kotlinx.coroutines.delay(300)
        lookupNote = "Looking up on the planning portal…"
        lookupNote = try {
            val app = Portal.lookup(ref)
            found = app
            if (app != null && address.isBlank()) address = app.oneLineAddress
            if (app == null) "Not on the planning portal yet." else null
        } catch (e: Exception) { "Planning portal not reachable – enter the address by hand." }
    }

    fun save(): Boolean {
        val ref = currentRef()
        if (!(if (planning) Ref.isValid(ref) else Ref.isValidFree(ref))) { error = problem; return false }
        if (manual && address.isBlank()) { error = "Enter the site address: ${if (pre) "pre-apps" else "these cases"} aren't on the planning portal"; return false }
        val portal = found?.takeIf { !manual && it.ref.equals(ref, true) }
        val ok = if (existing == null) Repo.add(Site(ref, address.trim(), notes.trim(), portalId = portal?.id, proposal = if (manual) description.trim() else portal?.proposal.orEmpty(), mode = mode))
        else Repo.edit(existing.ref, ref, address.trim(), notes.trim(), proposal = if (manual) description.trim() else null)
        if (!ok) {
            val other = Repo.site(ref)?.mode
            error = if (other != null && other != mode) "$ref is already in ${other.label} mode" else "$ref is already in the list"
            return false
        }
        Diag.log("SITE", if (existing == null) "added $ref" else "edited ${existing.ref}" + (if (existing.ref != ref) " → $ref" else ""))
        if (existing != null && existing.ref != ref) onRenamed(ref)
        return true
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.Paper,
        title = { Text(if (existing == null) "Add site" else "Edit site", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (planning) Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(Ref.WL to "WL app", Ref.PRE to "Pre-app").forEach { (k, label) ->
                        PillButton(label, { kind = k; error = null }, Modifier.weight(1f), filled = kind == k, color = if (kind == k) Ink.Accent else Ink.Black)
                    }
                }
                if (planning) OutlinedTextField(
                    value = field,
                    onValueChange = {
                        val d = Ref.digits(it.text)
                        field = TextFieldValue(d, TextRange(it.selection.end.coerceAtMost(d.length)))
                        error = null
                    },
                    label = { Text(if (pre) "Pre-app reference" else "Application reference") },
                    prefix = { Text("$kind/") },
                    placeholder = { Text("2026/01234") },
                    visualTransformation = RefDigitsTransformation,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    isError = error != null,
                    supportingText = { Text(error ?: problem ?: "✓ ${Ref.format(digits, kind)}") },
                    colors = fqFieldColors(),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                else OutlinedTextField(
                    value = freeRef,
                    onValueChange = { freeRef = it.take(40); error = null },
                    label = { Text(mode.refLabel) },
                    placeholder = { Text(mode.placeholder) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii),
                    singleLine = true,
                    isError = error != null,
                    supportingText = { Text(error ?: problem ?: "✓ ${currentRef()}") },
                    colors = fqFieldColors(),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                OutlinedTextField(
                    value = address, onValueChange = { address = it },
                    label = { Text(if (manual) "Site address" else "Site address (optional)") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    colors = fqFieldColors(), modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
                if (manual) OutlinedTextField(
                    value = description, onValueChange = { description = it },
                    label = { Text("Description of the proposal") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    minLines = 2, colors = fqFieldColors(), modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                if (manual) Text("${if (pre) "Pre-apps aren't" else "${mode.label} cases aren't"} on the planning portal, so type the address and description in. They go on the PDF front page.", style = MaterialTheme.typography.labelSmall, color = Ink.Grey, modifier = Modifier.padding(top = 6.dp))
                OutlinedTextField(
                    value = notes, onValueChange = { notes = it },
                    label = { Text("Site notes (optional, on the PDF front page)") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    minLines = 2, colors = fqFieldColors(), modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                found?.let { app ->
                    Text(
                        "${app.status.uppercase()} · ${app.proposal}", style = MaterialTheme.typography.bodySmall, color = Ink.Grey,
                        maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp),
                    )
                }
                lookupNote?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = Ink.Grey, modifier = Modifier.padding(top = 8.dp)) }
                if (added > 0) Text("Added $added. Enter the next one.", color = Ink.Accent, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = {
            Row {
                if (existing == null) TextButton(onClick = {
                    if (save()) {
                        added++
                        Toast.makeText(ctx, "Added ${currentRef()}", Toast.LENGTH_SHORT).show()
                        val y = digits.take(4); field = TextFieldValue(y, TextRange(y.length)); address = ""; notes = ""; description = ""; freeRef = ""
                    }
                }) { Text("SAVE + NEXT", color = Ink.Black, style = MaterialTheme.typography.labelLarge) }
                TextButton(onClick = { if (save()) onDismiss() }) { Text("SAVE", color = Ink.Accent, style = MaterialTheme.typography.labelLarge) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (added > 0) "DONE" else "CANCEL", color = Ink.Grey, style = MaterialTheme.typography.labelLarge) } },
    )
}

// ---------------------------------------------------------------- Site

/** Name of the app/service a saved document went to ("OneDrive" for Microsoft's provider). */
object OneDrive {
    const val PACKAGE = "com.microsoft.skydrive"
    fun installed(ctx: Context) = runCatching { ctx.packageManager.getPackageInfo(PACKAGE, 0); true }.getOrDefault(false)
}

private fun destinationName(ctx: Context, uri: Uri): String {
    val authority = uri.authority.orEmpty()
    if (authority.contains("skydrive", true) || authority.contains("onedrive", true)) return "OneDrive"
    return runCatching { ctx.packageManager.resolveContentProvider(authority, 0)?.loadLabel(ctx.packageManager)?.toString() }
        .getOrNull()?.takeIf { it.isNotBlank() } ?: "Phone"
}

@Composable
fun SiteScreen(ref: String, onBack: () -> Unit, autoCamera: Boolean = false, onAutoCameraUsed: () -> Unit = {}, openCamera: () -> Unit, openPhoto: (Int) -> Unit, openPortal: () -> Unit, onRenamed: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val sites by Repo.sites.collectAsState()
    val site = sites.firstOrNull { it.ref == ref }
    val perPage by Store.perPage.collectAsState()
    val officer by Store.officer.collectAsState()
    var editing by remember { mutableStateOf(false) }
    var editingNotes by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var pdf by remember { mutableStateOf<File?>(null) }
    var savedTo by remember { mutableStateOf<String?>(null) }
    var askUploaded by remember { mutableStateOf(false) }

    if (site == null) { LaunchedEffect(Unit) { onBack() }; return }
    val photos = site.photos.sortedBy { it.takenAt }

    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val file = pdf ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.openOutputStream(uri, "w")!!.use { out -> file.inputStream().use { it.copyTo(out) } } }
            }
            ok.onSuccess {
                val where = destinationName(ctx, uri)
                Repo.markUploaded(ref, where)
                Diag.log("UPLOAD", "$ref saved via save screen to $where (${uri.authority})")
                savedTo = where
            }.onFailure {
                Diag.error("UPLOAD", "$ref save to ${uri.authority} failed", it)
                Toast.makeText(ctx, "Couldn't save the PDF: ${it.message}", Toast.LENGTH_LONG).show()
            }
        }
    }
    // OneDrive's "Upload" screen; we can't see whether it finished, so ask when the user comes back.
    val oneDriveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { askUploaded = true }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val n = withContext(Dispatchers.IO) { importPhotos(ctx, ref, uris) }
            Diag.log("PHOTO", "$ref imported $n of ${uris.size} picked")
            Toast.makeText(ctx, "Imported $n photo${if (n == 1) "" else "s"}", Toast.LENGTH_SHORT).show()
        }
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted[android.Manifest.permission.CAMERA] == true || hasPermission(ctx, android.Manifest.permission.CAMERA)) openCamera()
        else { Diag.log("CAM", "camera permission refused"); Toast.makeText(ctx, "Site Log needs the camera to take photos.", Toast.LENGTH_LONG).show() }
    }

    fun startCamera() {
        val wanted = buildList {
            if (!hasPermission(ctx, android.Manifest.permission.CAMERA)) add(android.Manifest.permission.CAMERA)
            if (Store.location.value && !hasPermission(ctx, android.Manifest.permission.ACCESS_FINE_LOCATION)) {
                add(android.Manifest.permission.ACCESS_FINE_LOCATION); add(android.Manifest.permission.ACCESS_COARSE_LOCATION)
            }
        }
        if (wanted.isEmpty()) openCamera() else permLauncher.launch(wanted.toTypedArray())
    }

    LaunchedEffect(autoCamera) { if (autoCamera) { onAutoCameraUsed(); startCamera() } }
    // Quietly fill in the proposal (and link) from the planning portal for sites added before this existed or offline.
    LaunchedEffect(ref) { if (site.portalId == null && !site.manual) runCatching { Portal.refresh(site) } }

    fun pdfIntent(file: File): Intent {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
        return Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, "${site.ref} site visit photos").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** Hands the PDF to the OneDrive app's Upload screen; without OneDrive, falls back to Android's save screen. */
    fun sendToOneDrive(file: File) {
        if (OneDrive.installed(ctx)) {
            try {
                oneDriveLauncher.launch(pdfIntent(file).setPackage(OneDrive.PACKAGE))
                Diag.log("UPLOAD", "$ref handed to OneDrive app (${file.length() / 1024} KB)")
                return
            } catch (e: android.content.ActivityNotFoundException) {
                Diag.error("UPLOAD", "OneDrive app installed but didn't accept the PDF", e)
            }
        } else Diag.log("UPLOAD", "OneDrive app not installed, using save screen")
        Toast.makeText(ctx, "The OneDrive app isn't installed. Choose where to save the PDF.", Toast.LENGTH_LONG).show()
        saveLauncher.launch(file.name)
    }

    fun makePdf(then: (File) -> Unit) {
        if (progress != null) return
        progress = 0 to site.photos.size
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { SitePdf.build(ctx, site, perPage, officer, Store.mapPage.value) { d, t -> progress = d to t } }
            }
            progress = null
            result.onSuccess { Diag.log("PDF", "${site.ref}: ${site.photos.size} photos, $perPage per page, ${it.length() / 1024} KB"); pdf = it; then(it) }
                .onFailure {
                    Diag.error("PDF", "$ref PDF failed", it)
                    Toast.makeText(ctx, "Couldn't make the PDF: ${it.message}", Toast.LENGTH_LONG).show()
                }
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenTitle(site.ref, onBack) {
            SmallAction("Edit") { editing = true }
            SmallAction("Delete", Ink.Accent) { confirmDelete = true }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    if (site.address.isNotBlank()) Text(site.address, style = MaterialTheme.typography.bodyLarge)
                    if (site.proposal.isNotBlank()) Text(site.proposal, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp), maxLines = 4, overflow = TextOverflow.Ellipsis)
                    Text(statusLine(site), style = MaterialTheme.typography.labelSmall, color = if (site.isDone) Ink.Accent else Ink.Grey, modifier = Modifier.padding(top = 8.dp))
                    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("Take photos", ::startCamera, Modifier.weight(1f), color = Ink.Accent)
                        PillButton("Import", { importLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, filled = false)
                    }
                    if (!site.manual) PillButton("Plans & info on planning portal", openPortal, Modifier.fillMaxWidth().padding(top = 10.dp), filled = false)
                    NotesCard(site.notes) { editingNotes = true }
                    SectionHeader("Photos · ${photos.size}")
                    if (photos.isEmpty()) Text("No photos yet.", style = MaterialTheme.typography.bodyMedium, color = Ink.Grey, modifier = Modifier.padding(vertical = 8.dp))
                    Spacer(Modifier.height(6.dp))
                }
            }
            items(photos, key = { it.file }) { p ->
                Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp)).background(Ink.PaperDeep).clickable { openPhoto(photos.indexOf(p)) }) {
                    AsyncImage(model = Repo.file(ref, p), contentDescription = p.caption, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    if (p.caption.isNotBlank()) Box(Modifier.align(Alignment.BottomStart).padding(5.dp).size(8.dp).clip(RoundedCornerShape(4.dp)).background(Ink.Accent))
                }
            }
        }
        Column(Modifier.fillMaxWidth().background(Ink.Card).navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(
                    "Upload to OneDrive", { makePdf(::sendToOneDrive) }, Modifier.weight(1f),
                    enabled = photos.isNotEmpty() && progress == null,
                )
                PillButton("Share", {
                    makePdf { file -> ctx.startActivity(Intent.createChooser(pdfIntent(file), "Share ${site.ref} PDF")) }
                }, filled = false, enabled = photos.isNotEmpty() && progress == null)
            }
        }
    }

    progress?.let { (d, t) ->
        AlertDialog(
            onDismissRequest = {}, confirmButton = {}, containerColor = Ink.Paper,
            title = { Text("Making PDF", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column {
                    Text("Photo $d of $t", style = MaterialTheme.typography.labelMedium)
                    LinearProgressIndicator(progress = { if (t == 0) 0f else d / t.toFloat() }, color = Ink.Accent, trackColor = Ink.LightGrey, modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
                }
            },
        )
    }
    if (askUploaded) {
        AlertDialog(
            onDismissRequest = { askUploaded = false }, containerColor = Ink.Paper,
            title = { Text("Uploaded?", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    "Did OneDrive upload ${pdf?.name ?: "the PDF"}?\n\nIn OneDrive, pick your work account and folder, then tap Upload. " +
                        "If OneDrive said it couldn't take the file, your organisation may block it. Use Share instead.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(onClick = { askUploaded = false; Repo.markUploaded(ref, "OneDrive"); Diag.log("UPLOAD", "$ref marked uploaded to OneDrive"); savedTo = "OneDrive" }) {
                    Text("YES, UPLOADED", color = Ink.Accent, style = MaterialTheme.typography.labelLarge)
                }
            },
            dismissButton = { TextButton(onClick = { askUploaded = false; Diag.log("UPLOAD", "$ref: user said OneDrive upload didn't finish") }) { Text("NOT YET", color = Ink.Grey, style = MaterialTheme.typography.labelLarge) } },
        )
    }
    savedTo?.let { where ->
        AlertDialog(
            onDismissRequest = { savedTo = null }, containerColor = Ink.Paper,
            title = { Text("Saved", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    "${pdf?.name ?: "The PDF"} was saved to $where." +
                        (if (where == "OneDrive") " It'll appear on your work computer once OneDrive syncs." else "") +
                        "\n\nKeep ${site.ref} and its photos on this phone, or remove them now?",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = { TextButton(onClick = { savedTo = null }) { Text("KEEP", color = Ink.Accent, style = MaterialTheme.typography.labelLarge) } },
            dismissButton = { TextButton(onClick = { savedTo = null; Diag.log("SITE", "removed $ref after saving"); Repo.delete(ref); onBack() }) { Text("REMOVE FROM PHONE", color = Ink.Grey, style = MaterialTheme.typography.labelLarge) } },
        )
    }
    if (editing) SiteDialog(site, onDismiss = { editing = false }, onRenamed = onRenamed)
    if (editingNotes) NotesDialog(site.ref, site.notes) { editingNotes = false }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false }, containerColor = Ink.Paper,
            title = { Text("Delete ${site.ref}?", style = MaterialTheme.typography.titleLarge) },
            text = { Text("This removes the site and its ${photos.size} photos from this phone. PDFs already saved to OneDrive aren't affected.", style = MaterialTheme.typography.bodyMedium) },
            confirmButton = { TextButton(onClick = { confirmDelete = false; Diag.log("SITE", "deleted $ref (${photos.size} photos)"); Repo.delete(ref); onBack() }) { Text("DELETE", color = Ink.Accent, style = MaterialTheme.typography.labelLarge) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("CANCEL", color = Ink.Grey, style = MaterialTheme.typography.labelLarge) } },
        )
    }
}

// ---------------------------------------------------------------- Photo viewer

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PhotoScreen(ref: String, start: Int, onBack: () -> Unit) {
    val sites by Repo.sites.collectAsState()
    val site = sites.firstOrNull { it.ref == ref }
    val photos = site?.photos?.sortedBy { it.takenAt }.orEmpty()
    if (photos.isEmpty()) { LaunchedEffect(Unit) { onBack() }; return }
    val pager = rememberPagerState(initialPage = start.coerceIn(0, photos.lastIndex)) { photos.size }
    var confirmDelete by remember { mutableStateOf<Photo?>(null) }
    val current = photos[pager.currentPage.coerceIn(0, photos.lastIndex)]

    Column(Modifier.fillMaxSize().background(Color.Black).imePadding()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("‹", color = Color.White, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onBack).padding(horizontal = 12.dp))
            Text("${pager.currentPage + 1} / ${photos.size}", color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            SmallAction("Delete", Ink.Accent) { confirmDelete = current }
        }
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), key = { photos.getOrNull(it)?.file ?: it }) { i ->
            AsyncImage(model = Repo.file(ref, photos[i]), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
        Column(Modifier.fillMaxWidth().background(Ink.Paper).navigationBarsPadding().padding(16.dp)) {
            Text(longTime.format(Date(current.takenAt)), style = MaterialTheme.typography.labelLarge)
            Text(SitePdf.location(current) ?: "No location recorded", style = MaterialTheme.typography.labelSmall, color = Ink.Grey)
            // Keyed by file so the field resets when swiping to another photo.
            androidx.compose.runtime.key(current.file) {
                var caption by remember { mutableStateOf(current.caption) }
                OutlinedTextField(
                    value = caption,
                    onValueChange = { caption = it; Repo.setCaption(ref, current, it) },
                    label = { Text("Caption (goes on the PDF)") },
                    placeholder = { Text("e.g. View of rear boundary from north") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    maxLines = 3, colors = fqFieldColors(), modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        }
    }
    confirmDelete?.let { p ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null }, containerColor = Ink.Paper,
            title = { Text("Delete this photo?", style = MaterialTheme.typography.titleLarge) },
            text = { Text("It's removed from this phone and won't be in the PDF.", style = MaterialTheme.typography.bodyMedium) },
            confirmButton = { TextButton(onClick = { confirmDelete = null; Repo.removePhoto(ref, p) }) { Text("DELETE", color = Ink.Accent, style = MaterialTheme.typography.labelLarge) } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("CANCEL", color = Ink.Grey, style = MaterialTheme.typography.labelLarge) } },
        )
    }
}

// ---------------------------------------------------------------- Settings

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val officer by Store.officer.collectAsState()
    val perPage by Store.perPage.collectAsState()
    val location by Store.location.collectAsState()
    val dark by Store.darkMode.collectAsState()
    val up by Updater.state.collectAsState()
    var autoUpdate by remember { mutableStateOf(Store.autoUpdate(ctx)) }

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Settings", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().imePadding()) {
            SectionHeader("Mode")
            val mode by Store.mode.collectAsState()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                WorkMode.entries.forEach { m ->
                    PillButton(m.label, { if (m != mode) { Store.setMode(m); Diag.log("MODE", "switched to ${m.key}") } }, Modifier.fillMaxWidth(),
                        filled = m == mode, color = if (m == mode) Ink.Accent else Ink.Black)
                }
            }
            Text(
                "Each mode keeps its own sites and visits. Planning looks applications up on the planning portal and has the Applications tab. " +
                    "Building Control and Planning Enforcement cases are typed in by hand: reference, address and description.",
                style = MaterialTheme.typography.bodySmall, color = Ink.Grey, modifier = Modifier.padding(top = 8.dp),
            )
            SectionHeader("PDF report")
            OutlinedTextField(
                value = officer, onValueChange = Store::setOfficer, label = { Text("Officer name (on the cover page)") },
                singleLine = true, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                colors = fqFieldColors(), modifier = Modifier.fillMaxWidth(),
            )
            Text("Photos per page", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 2, 4).forEach { n ->
                    PillButton("$n", { Store.setPerPage(n) }, Modifier.weight(1f), filled = perPage == n, color = if (perPage == n) Ink.Accent else Ink.Black)
                }
            }
            val mapPage by Store.mapPage.collectAsState()
            ToggleRow("Location map page", "Last page: an OpenStreetMap map with each photo's number where it was taken (needs a connection when making the PDF).", mapPage, Store::setMapPage)
            SectionHeader("Applications tab")
            val mine by Store.myOfficer.collectAsState()
            var picking by remember { mutableStateOf(false) }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { picking = true }.padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Your name on the planning portal", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        mine ?: "Not set: the tab shows every officer's applications",
                        style = MaterialTheme.typography.bodyMedium, color = if (mine != null) Ink.Accent else Ink.Grey,
                    )
                }
                SmallAction(if (mine == null) "Choose" else "Change", Ink.Accent) { picking = true }
            }
            Text(
                "The Applications tab always opens on this officer's live cases. You can still look at anyone's from there.",
                style = MaterialTheme.typography.bodySmall, color = Ink.Grey,
            )
            if (picking) OfficerPicker(mine, onDismiss = { picking = false }) { Store.setMyOfficer(it); picking = false }
            SectionHeader("Camera")
            ToggleRow("Record location", "Tags each photo with GPS position; shown under it in the PDF.", location, Store::setLocation)
            SectionHeader("OneDrive")
            Text(
                "“Upload to OneDrive” makes the PDF and opens the OneDrive app's Upload screen. Sign in to the OneDrive app " +
                    "with your work account, pick the folder and tap Upload; it then syncs to your work computer like any other file. " +
                    "Without the OneDrive app, Android's save screen opens instead.",
                style = MaterialTheme.typography.bodyMedium, color = Ink.Grey,
            )
            SectionHeader("Appearance")
            ToggleRow("Dark mode", null, dark, Store::setDarkMode)
            SectionHeader("Updates")
            ToggleRow("Check automatically", "From GitHub, and from Open Updater over Tailscale.", autoUpdate) { autoUpdate = it; Store.setAutoUpdate(it) }
            val latest = up.latest
            Text(
                when {
                    up.checking -> "Checking…"
                    up.error != null -> up.error!!
                    up.updateAvailable && latest != null -> "Version ${latest.version} is available (${latest.source})."
                    up.lastChecked > 0 -> "Up to date."
                    else -> "Version ${BuildConfig.VERSION_NAME}"
                },
                style = MaterialTheme.typography.bodyMedium, color = if (up.updateAvailable) Ink.Accent else Ink.Grey, modifier = Modifier.padding(vertical = 8.dp),
            )
            up.progress?.let { LinearProgressIndicator(progress = { it }, color = Ink.Accent, trackColor = Ink.LightGrey, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) }
            up.installError?.let { Text(it, color = Ink.Accent, style = MaterialTheme.typography.bodySmall) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Check now", { scope.launch { Updater.check(ctx) } }, Modifier.weight(1f), filled = false, enabled = !up.checking)
                if (up.updateAvailable) PillButton("Install", {
                    if (!Updater.canInstall(ctx)) ctx.startActivity(Updater.installPermissionIntent(ctx))
                    else scope.launch { Updater.downloadAndInstall(ctx) }
                }, Modifier.weight(1f), color = Ink.Accent, enabled = up.progress == null)
            }
            SectionHeader("About")
            Text("Site Log ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
            Text(
                "Photos, notes and PDF reports for planning, building control and enforcement site visits. Planning applications and " +
                    "case officers come from West Lindsey's public planning portal. Your sites, photos and notes stay on this phone " +
                    "unless you upload or share a PDF.",
                style = MaterialTheme.typography.bodySmall, color = Ink.Grey, modifier = Modifier.padding(top = 4.dp),
            )
            Text("Map data © OpenStreetMap contributors.", style = MaterialTheme.typography.bodySmall, color = Ink.Grey, modifier = Modifier.padding(top = 6.dp))
            PillButton("Project page on GitHub", {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Updater.GITHUB_PAGE))) }
            }, Modifier.fillMaxWidth().padding(top = 10.dp), filled = false)
            Text("Developed by Josh Turner", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 14.dp))
            Text(
                "github.com/${Updater.GITHUB_USER}", style = MaterialTheme.typography.bodyMedium, color = Ink.Accent,
                modifier = Modifier.clickable { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${Updater.GITHUB_USER}"))) } }
                    .padding(vertical = 4.dp),
            )
            SectionHeader("Diagnostics")
            DiagnosticsSection()
            Text("Site Log ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelSmall, color = Ink.Grey, modifier = Modifier.padding(vertical = 24.dp))
        }
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Ink.Grey) }
        }
        Switch(checked, onChange, colors = fqSwitchColors())
    }
}

@Composable
private fun DiagnosticsSection() {
    val ctx = LocalContext.current
    val recent by Diag.recent.collectAsState()
    Text(
        "A log of what the app does and any errors or crashes is kept on this phone (about 1 MB, oldest lines dropped). " +
            "Nothing is sent anywhere unless you share it. Site addresses and GPS positions aren't logged.",
        style = MaterialTheme.typography.bodySmall, color = Ink.Grey,
    )
    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PillButton("Share log", { Diag.shareLog(ctx) }, Modifier.weight(1f), filled = false)
        PillButton("Copy", {
            val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
            cm.setPrimaryClip(android.content.ClipData.newPlainText("Site Log log", Diag.copyText()))
            Toast.makeText(ctx, "Log copied", Toast.LENGTH_SHORT).show()
        }, Modifier.weight(1f), filled = false)
        PillButton("Clear", { Diag.clear() }, Modifier.weight(1f), filled = false)
    }
    Column(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(14.dp)).background(Ink.Card).padding(12.dp)) {
        if (recent.isEmpty()) Text("Nothing yet", style = MaterialTheme.typography.bodySmall, color = Ink.Grey)
        recent.takeLast(40).asReversed().forEach { line ->
            Text(
                line.lineSequence().first(), style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if ("ERROR" in line || "CRASH" in line) Ink.Accent else Ink.Black,
                modifier = Modifier.padding(vertical = 1.dp),
            )
        }
    }
}


/** Picks the user's own name from the officers on the planning portal's live applications. */
@Composable
private fun OfficerPicker(current: String?, onDismiss: () -> Unit, onPick: (String?) -> Unit) {
    val apps by Applications.all.collectAsState()
    val officers = remember(apps) { Applications.officers(apps) }
    var q by remember { mutableStateOf("") }
    val shown = officers.filter { it.contains(q.trim(), ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.Paper,
        title = { Text("Your name on the portal") },
        text = {
            Column {
                if (officers.isEmpty()) {
                    Text("No officers loaded yet. Open the Applications tab once (it needs a connection), then come back.", color = Ink.Grey)
                } else {
                    OutlinedTextField(q, { q = it }, label = { Text("Search") }, singleLine = true, colors = fqFieldColors(), modifier = Modifier.fillMaxWidth())
                    LazyColumn(Modifier.fillMaxWidth().height(320.dp).padding(top = 8.dp)) {
                        items(shown) { name ->
                            Text(
                                name, style = MaterialTheme.typography.bodyLarge, color = if (name == current) Ink.Accent else Ink.Black,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onPick(name) }.padding(vertical = 12.dp, horizontal = 8.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Ink.Black) } },
        dismissButton = if (current != null) ({ TextButton(onClick = { onPick(null) }) { Text("Clear", color = Ink.Accent) } }) else null,
    )
}

// ---------------------------------------------------------------- Site notes

/** The site's notes, which go in a box on the PDF's front page. Tap to write or edit them. */
@Composable
private fun NotesCard(notes: String, onEdit: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(14.dp)).background(Ink.Card)
            .border(1.dp, Ink.LightGrey, RoundedCornerShape(14.dp)).clickable(onClick = onEdit).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("SITE NOTES", style = MaterialTheme.typography.labelMedium, color = Ink.Grey, modifier = Modifier.weight(1f))
            Text(if (notes.isBlank()) "ADD" else "EDIT", style = MaterialTheme.typography.labelLarge, color = Ink.Accent)
        }
        Text(
            notes.ifBlank { "Add notes from the visit. They go in a box on the front page of the PDF." },
            style = MaterialTheme.typography.bodyMedium, color = if (notes.isBlank()) Ink.Grey else Ink.Black,
            maxLines = 8, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun NotesDialog(ref: String, initial: String, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Ink.Paper,
        title = { Text("Site notes", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column {
                Text("Printed in a box on the front page of $ref's PDF.", style = MaterialTheme.typography.bodySmall, color = Ink.Grey, modifier = Modifier.padding(bottom = 8.dp))
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    placeholder = { Text("e.g. Neighbour at no. 12 raised overlooking; boundary hedge approx. 2 m.") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    minLines = 6, maxLines = 14, colors = fqFieldColors(),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val t = text.trim()
                Repo.update(ref) { it.copy(notes = t) }
                Diag.log("SITE", "$ref notes ${if (t.isEmpty()) "cleared" else "saved (${t.length} chars)"}")
                onDismiss()
            }) { Text("SAVE", color = Ink.Accent, style = MaterialTheme.typography.labelLarge) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("CANCEL", color = Ink.Grey, style = MaterialTheme.typography.labelLarge) } },
    )
}
