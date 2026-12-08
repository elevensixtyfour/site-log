package app.sitelog

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.mlkit.genai.common.DownloadCallback
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.proofreading.ProofreaderOptions
import com.google.mlkit.genai.proofreading.Proofreading
import com.google.mlkit.genai.proofreading.ProofreadingRequest
import com.google.mlkit.genai.rewriting.RewriterOptions
import com.google.mlkit.genai.rewriting.Rewriting
import com.google.mlkit.genai.rewriting.RewritingRequest
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch

/**
 * On-device help with site notes. Everything runs on the phone, so notes never leave it:
 * - Tidy: Gemini Nano through Android AICore (ML Kit GenAI Proofreading / Rewriting). Only on supported phones.
 * - Dictate: Android's on-device speech recognition (Android 12+). Never falls back to cloud recognition.
 * The diagnostics log records only that a feature ran and text lengths, never the notes themselves.
 */
object NoteAssist {
    enum class Style(val label: String) {
        PROOFREAD("Fix spelling and grammar"),
        CLEAR("Rewrite in clear, formal English"),
    }

    enum class Status(val text: String) {
        CHECKING("Checking…"),
        UNAVAILABLE("Not available on this phone."),
        DOWNLOADABLE("Available. Android needs to download it first (one time)."),
        DOWNLOADING("Downloading…"),
        AVAILABLE("Ready."),
    }

    /** The model takes under 256 tokens at a time, so long notes go through in pieces of about this many characters. */
    private const val CHUNK_CHARS = 600

    private fun proofreader(ctx: Context) = Proofreading.getClient(
        ProofreaderOptions.builder(ctx.applicationContext)
            .setInputType(ProofreaderOptions.InputType.KEYBOARD)
            .setLanguage(ProofreaderOptions.Language.ENGLISH)
            .build(),
    )

    private fun rewriter(ctx: Context) = Rewriting.getClient(
        RewriterOptions.builder(ctx.applicationContext)
            .setOutputType(RewriterOptions.OutputType.PROFESSIONAL)
            .setLanguage(RewriterOptions.Language.ENGLISH)
            .build(),
    )

    private fun statusOf(code: Int) = when (code) {
        FeatureStatus.AVAILABLE -> Status.AVAILABLE
        FeatureStatus.DOWNLOADABLE -> Status.DOWNLOADABLE
        FeatureStatus.DOWNLOADING -> Status.DOWNLOADING
        else -> Status.UNAVAILABLE
    }

    /** Whether Tidy can run here. Any failure (no AICore, unlocked bootloader, old Android) counts as unavailable. */
    suspend fun tidyStatus(ctx: Context): Status = runCatching {
        val p = proofreader(ctx)
        try { statusOf(p.checkFeatureStatus().await()) } finally { p.close() }
    }.getOrElse { Status.UNAVAILABLE }

    /** Asks Android to download the on-device models for both Tidy styles. [onProgress] gets 0..1, or null when unknown. */
    suspend fun download(ctx: Context, onProgress: (Float?) -> Unit) {
        val p = proofreader(ctx)
        val r = rewriter(ctx)
        try {
            for ((name, run) in listOf<Pair<String, (DownloadCallback) -> Any>>(
                "proofreading" to { cb -> p.downloadFeature(cb) },
                "rewriting" to { cb -> r.downloadFeature(cb) },
            )) {
                var total = 0L
                val cb = object : DownloadCallback {
                    override fun onDownloadStarted(bytesToDownload: Long) { total = bytesToDownload; onProgress(0f) }
                    override fun onDownloadProgress(totalBytesDownloaded: Long) { onProgress(if (total > 0) totalBytesDownloaded.toFloat() / total else null) }
                    override fun onDownloadCompleted() { onProgress(1f) }
                    override fun onDownloadFailed(e: GenAiException) { Diag.error("AI", "$name download failed (code ${e.errorCode})", e) }
                }
                @Suppress("UNCHECKED_CAST")
                (run(cb) as com.google.common.util.concurrent.ListenableFuture<Void>).await()
            }
        } finally {
            p.close(); r.close()
        }
    }

    /** Tidies [text] in the given style and returns the suggestion. Line breaks and blank lines are kept. */
    suspend fun tidy(ctx: Context, text: String, style: Style): String {
        val started = System.currentTimeMillis()
        val p = if (style == Style.PROOFREAD) proofreader(ctx) else null
        val r = if (style == Style.CLEAR) rewriter(ctx) else null
        try {
            val out = mapChunks(text, CHUNK_CHARS) { piece ->
                val suggestion = if (p != null) p.runInference(ProofreadingRequest.builder(piece).build()).await().results.firstOrNull()?.text
                else r!!.runInference(RewritingRequest.builder(piece).build()).await().results.firstOrNull()?.text
                suggestion?.trim()?.takeIf { it.isNotEmpty() } ?: piece
            }
            Diag.log("AI", "tidy ${style.name.lowercase()}: ${text.length} → ${out.length} chars in ${System.currentTimeMillis() - started} ms")
            return out
        } catch (e: GenAiException) {
            Diag.error("AI", "tidy failed (code ${e.errorCode})", e)
            throw IllegalStateException(friendly(e), e)
        } finally {
            p?.close(); r?.close()
        }
    }

    private fun friendly(e: GenAiException) = when (e.errorCode) {
        GenAiException.ErrorCode.NOT_ENOUGH_DISK_SPACE -> "Not enough storage for the on-device AI model."
        GenAiException.ErrorCode.NEEDS_SYSTEM_UPDATE -> "Update Android System Intelligence / AICore, then try again."
        else -> "The on-device AI isn't ready yet. Try again in a few minutes."
    }

    /**
     * Runs [transform] over [text] piece by piece: each line on its own (blank lines kept), and a line longer than
     * [max] characters split at sentence ends. Pieces of one long line are joined back with a space.
     */
    internal suspend fun mapChunks(text: String, max: Int, transform: suspend (String) -> String): String =
        text.lines().map { line ->
            if (line.isBlank()) line
            else splitLong(line.trim(), max).map { transform(it) }.joinToString(" ")
        }.joinToString("\n")

    internal fun splitLong(line: String, max: Int): List<String> {
        if (line.length <= max) return listOf(line)
        val sentences = Regex("(?<=[.!?])\\s+").split(line)
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        for (s in sentences) {
            if (cur.isNotEmpty() && cur.length + 1 + s.length > max) { out += cur.toString(); cur.clear() }
            if (s.length > max) {
                // One very long "sentence": cut at word boundaries.
                for (w in s.split(" ")) {
                    if (cur.isNotEmpty() && cur.length + 1 + w.length > max) { out += cur.toString(); cur.clear() }
                    if (cur.isNotEmpty()) cur.append(' ')
                    cur.append(w)
                }
            } else {
                if (cur.isNotEmpty()) cur.append(' ')
                cur.append(s)
            }
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return out
    }

    /** Adds a dictated phrase to the end of the notes, as a new sentence. */
    internal fun appendDictated(existing: String, phrase: String): String {
        val p = phrase.trim().replaceFirstChar { it.uppercase() }
        if (p.isEmpty()) return existing
        val base = existing.trimEnd()
        return when {
            base.isEmpty() -> p
            existing.endsWith("\n") -> existing + p
            base.last() in ".!?:;" -> "$base $p"
            else -> "$base. $p"
        }
    }

    // ------------------------------------------------------------ dictation

    /** True when this phone can recognise speech without sending audio anywhere. */
    fun canDictate(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)

    /** Wraps Android's on-device recognizer. Listens phrase after phrase until [stop] is called. */
    class Dictation(
        private val ctx: Context,
        private val onPartial: (String) -> Unit,
        private val onPhrase: (String) -> Unit,
        private val onStopped: (message: String?) -> Unit,
    ) {
        private var recognizer: SpeechRecognizer? = null
        private var active = false
        private var silentRestarts = 0

        private val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-GB")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }

        fun start() {
            if (Build.VERSION.SDK_INT < 31) { onStopped("Dictation needs Android 12 or later."); return }
            active = true
            silentRestarts = 0
            val r = recognizer ?: SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx).also { recognizer = it }
            r.setRecognitionListener(listener)
            r.startListening(intent)
            Diag.log("AI", "dictation started")
        }

        fun stop(message: String? = null) {
            if (!active && recognizer == null) return
            active = false
            recognizer?.run { stopListening(); cancel(); destroy() }
            recognizer = null
            Diag.log("AI", "dictation stopped${message?.let { ": $it" } ?: ""}")
            onStopped(message)
        }

        private val listener = object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() { silentRestarts = 0 }
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let(onPartial)
            }
            override fun onResults(results: Bundle?) {
                results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let(onPhrase)
                onPartial("")
                if (active) recognizer?.startListening(intent)   // keep going until the user taps Stop
            }
            override fun onError(error: Int) {
                when (error) {
                    // A pause with nothing said: listen again, but give up after a few silent rounds.
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                        if (active && ++silentRestarts < 4) recognizer?.startListening(intent) else stop()
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> stop("Site Log needs the microphone permission to dictate.")
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> {
                        if (Build.VERSION.SDK_INT >= 33) runCatching { recognizer?.triggerModelDownload(intent) }
                        stop("UK English speech isn't on this phone yet. Android is downloading it; try again shortly.")
                    }
                    else -> stop("Dictation stopped (error $error).")
                }
            }
        }
    }
}

// ---------------------------------------------------------------- UI

/** A small outlined pill for the notes tools row. */
@Composable
private fun ToolPill(text: String, onClick: () -> Unit, enabled: Boolean = true, highlight: Boolean = false) {
    val c = if (!enabled) Ink.LightGrey else if (highlight) Ink.Accent else Ink.Black
    Box(
        Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).border(1.5.dp, c, RoundedCornerShape(18.dp))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text.uppercase(), color = c, style = MaterialTheme.typography.labelMedium) }
}

/**
 * Dictate and Tidy under a notes field. Each button only appears on phones that can do it on-device,
 * so on other phones the notes box looks as it always did.
 */
@Composable
fun NoteTools(text: String, onText: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val canDictate = remember { NoteAssist.canDictate(ctx) }
    var tidyStatus by remember { mutableStateOf(NoteAssist.Status.CHECKING) }
    LaunchedEffect(Unit) { tidyStatus = NoteAssist.tidyStatus(ctx) }
    val showTidy = tidyStatus != NoteAssist.Status.UNAVAILABLE && tidyStatus != NoteAssist.Status.CHECKING

    var listening by remember { mutableStateOf(false) }
    var partial by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var latest by remember { mutableStateOf(text) }
    latest = text
    val dictation = remember {
        NoteAssist.Dictation(
            ctx,
            onPartial = { partial = it },
            onPhrase = { onText(NoteAssist.appendDictated(latest, it)) },
            onStopped = { listening = false; partial = ""; message = it },
        )
    }
    DisposableEffect(Unit) { onDispose { dictation.stop() } }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) { message = null; listening = true; dictation.start() }
        else message = "Site Log needs the microphone permission to dictate."
    }

    var menu by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var suggestion by remember { mutableStateOf<String?>(null) }

    if (!canDictate && !showTidy) return
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (canDictate) ToolPill(if (listening) "Stop" else "Dictate", {
                when {
                    listening -> dictation.stop()
                    ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> {
                        message = null; listening = true; dictation.start()
                    }
                    else -> micPermission.launch(Manifest.permission.RECORD_AUDIO)
                }
            }, highlight = listening)
            if (showTidy) Box {
                ToolPill(if (working) "Tidying…" else "Tidy", { menu = true }, enabled = text.isNotBlank() && !working && !listening)
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    NoteAssist.Style.entries.forEach { style ->
                        DropdownMenuItem(text = { Text(style.label) }, onClick = {
                            menu = false
                            working = true
                            message = if (tidyStatus != NoteAssist.Status.AVAILABLE) "Downloading the on-device model first, this can take a few minutes…" else null
                            scope.launch {
                                runCatching {
                                    // Gemini Nano needs its one-time download before the first run.
                                    if (tidyStatus != NoteAssist.Status.AVAILABLE) NoteAssist.download(ctx) {}
                                    NoteAssist.tidy(ctx, text, style)
                                }
                                    .onSuccess { out ->
                                        tidyStatus = NoteAssist.Status.AVAILABLE
                                        message = null
                                        if (out.trim() == text.trim()) message = "Nothing to change." else suggestion = out
                                    }
                                    .onFailure { message = it.message ?: "Couldn't tidy the notes." }
                                working = false
                            }
                        })
                    }
                }
            }
        }
        val status = when {
            listening -> if (partial.isBlank()) "Listening… speak your notes, then tap Stop." else "“$partial”"
            else -> message
        }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (listening) Ink.Accent else Ink.Grey, modifier = Modifier.padding(top = 6.dp)) }
    }

    suggestion?.let { s ->
        AlertDialog(
            onDismissRequest = { suggestion = null }, containerColor = Ink.Paper,
            title = { Text("Tidied notes", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column {
                    Text("Check it before using it: the wording may have changed.", style = MaterialTheme.typography.bodySmall, color = Ink.Grey, modifier = Modifier.padding(bottom = 8.dp))
                    Text(s, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()))
                }
            },
            confirmButton = { TextButton(onClick = { onText(s); suggestion = null; Diag.log("AI", "tidy suggestion used") }) { Text("USE THIS", color = Ink.Accent, style = MaterialTheme.typography.labelLarge) } },
            dismissButton = { TextButton(onClick = { suggestion = null }) { Text("KEEP MINE", color = Ink.Grey, style = MaterialTheme.typography.labelLarge) } },
        )
    }
}

/** Settings → On-device AI: what this phone supports, and the one-time model download. */
@Composable
fun AiSettings() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf(NoteAssist.Status.CHECKING) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var downloading by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { status = NoteAssist.tidyStatus(ctx) }
    SectionHeader("On-device AI")
    Text(
        "Helps with site notes using AI that runs on the phone itself, so notes never leave it. " +
            "Dictate and Tidy appear in the Site notes box on phones that support them.",
        style = MaterialTheme.typography.bodyMedium, color = Ink.Grey,
    )
    Text("Tidy notes", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 12.dp))
    Text(
        if (downloading) progress?.let { "Downloading… ${(it * 100).toInt()}%" } ?: "Downloading…" else status.text,
        style = MaterialTheme.typography.bodySmall, color = Ink.Grey,
    )
    if (status == NoteAssist.Status.DOWNLOADABLE && !downloading) {
        PillButton("Download", {
            downloading = true
            scope.launch {
                runCatching { NoteAssist.download(ctx) { progress = it } }
                    .onFailure { Diag.error("AI", "model download failed", it) }
                downloading = false
                status = NoteAssist.tidyStatus(ctx)
            }
        }, Modifier.fillMaxWidth().padding(top = 8.dp), filled = false)
    }
    Text("Dictate notes", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 12.dp))
    Text(
        if (NoteAssist.canDictate(ctx)) "Ready. Speech is recognised on the phone (UK English)." else "Not available on this phone.",
        style = MaterialTheme.typography.bodySmall, color = Ink.Grey,
    )
}
