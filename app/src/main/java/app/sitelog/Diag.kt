package app.sitelog

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Diagnostics, like Stardust's and Open Sentry's: a small on-device log (two rotating files, ~1 MB in all)
 * with errors and crashes, shared by hand from Settings → Diagnostics. Nothing is ever sent anywhere
 * automatically. Site addresses and GPS positions are never written, only references and counts.
 */
object Diag {
    private const val TAG = "SiteLog"
    private const val MAX_BYTES = 512 * 1024L
    private const val RECENT = 200

    private var dir: File? = null
    private val io = Executors.newSingleThreadExecutor { Thread(it, "diag-log").apply { isDaemon = true } }
    private val stamp = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    private val _recent = MutableStateFlow<List<String>>(emptyList())
    /** The latest lines, for the on-screen log in Settings. */
    val recent: StateFlow<List<String>> = _recent

    private val current get() = dir?.let { File(it, "sitelog.log") }
    private val previous get() = dir?.let { File(it, "sitelog.1.log") }

    fun init(ctx: Context) {
        if (dir != null) return
        dir = File(ctx.applicationContext.filesDir, "logs").apply { mkdirs() }
        io.execute { runCatching { _recent.value = current!!.readLines().takeLast(RECENT) } }
        // A crash is written straight to the file (the app is about to die), then Android handles it as usual.
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { current?.appendText(line("CRASH", "on ${t.name}: ${trace(e)}") + "\n") }
            previousHandler?.uncaughtException(t, e)
        }
    }

    private fun line(area: String, msg: String) = "${stamp.format(Date())} ${area.padEnd(6)} $msg"

    fun trace(e: Throwable): String = StringWriter().also { e.printStackTrace(PrintWriter(it)) }.toString().trim()

    /** One line in the log. [area]: APP, SITE, CAM, PHOTO, PDF, UPLOAD, UPDATE. */
    fun log(area: String, msg: String) {
        val l = line(area, msg)
        Log.i(TAG, l)
        _recent.value = (_recent.value + l).takeLast(RECENT)
        val f = current ?: return
        io.execute {
            runCatching {
                if (f.length() > MAX_BYTES) {
                    previous?.delete()
                    f.renameTo(previous!!)
                }
                f.appendText(l + "\n")
            }
        }
    }

    /** An error, with its stack trace in the file (first line only on screen). */
    fun error(area: String, msg: String, e: Throwable? = null) =
        log(area, "ERROR $msg" + (e?.let { ": " + trace(it) } ?: ""))

    fun clear() {
        io.execute { runCatching { current?.delete(); previous?.delete() } }
        _recent.value = emptyList()
        log("APP", "log cleared")
    }

    private fun header(): String = buildString {
        appendLine("Site Log ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("Created: ${Date()}")
        val sites = Repo.sites.value
        appendLine("Sites: ${sites.size} · photos: ${sites.sumOf { it.photos.size }} · saved: ${sites.count { it.isDone }}")
        appendLine("Settings: perPage=${Store.perPage.value} location=${Store.location.value} grid=${Store.grid.value} dark=${Store.darkMode.value}")
        appendLine()
    }

    /** Everything for the clipboard: header + the newest part of the log. */
    fun copyText(): String {
        val lines = listOfNotNull(previous, current).filter { it.exists() }.flatMap { runCatching { it.readLines() }.getOrDefault(emptyList()) }
        var size = 0
        val tail = lines.asReversed().takeWhile { size += it.length + 1; size < 200_000 }.asReversed()
        return header() + "=== LOG (last ${tail.size} lines) ===\n" + tail.joinToString("\n")
    }

    /** Shares the log (older file first) through the Android share sheet. */
    fun shareLog(ctx: Context) {
        io.execute {
            val text = header() + "=== LOG ===\n" +
                listOfNotNull(previous, current).filter { it.exists() }.joinToString("") { it.readText() }.ifBlank { "(empty)\n" }
            val out = File(ctx.cacheDir, "share").apply { mkdirs() }
            out.listFiles()?.forEach { it.delete() }
            val f = File(out, "sitelog-log-${SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())}.txt")
            f.writeText(text)
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_SUBJECT, "Site Log diagnostics").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ctx.startActivity(Intent.createChooser(send, "Share Site Log log").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
