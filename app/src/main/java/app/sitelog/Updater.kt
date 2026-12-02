package app.sitelog

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import androidx.core.content.IntentCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Checks two places for a newer Site Log release and installs it: GitHub releases (public, works anywhere)
 * and Open Updater (self-hosted, reachable only over Tailscale). Both serve GitHub's release JSON; releases
 * are tagged v<version> with a SiteLog-v<version>.apk asset. The newest version wins; if one source can't be
 * reached the other is used. Android only installs an update signed with the same key as the installed app.
 */
object Updater {
    const val GITHUB_USER = "elevensixtyfour"
    const val GITHUB_REPO = "$GITHUB_USER/site-log"
    const val GITHUB_PAGE = "https://github.com/$GITHUB_REPO"
    const val SERVER = "https://open-updater.tailca6287.ts.net"

    /** Where releases come from, in order of preference when both have the same version. */
    private val SOURCES = listOf(
        "Open Updater" to "$SERVER/gh/repos/ou/site-log/releases?per_page=30",
        // The latest published (not draft, not pre-release) release. GitHub's list endpoint can lag for days on new repos.
        "GitHub" to "https://api.github.com/repos/$GITHUB_REPO/releases/latest",
    )
    private const val AUTO_CHECK_EVERY_MS = 12 * 60 * 60 * 1000L
    private const val UA = "SiteLog-Android"

    data class Release(val version: String, val notes: String, val apkUrl: String, val apkSize: Long, val source: String = "", val sha256: String? = null)

    data class State(
        val checking: Boolean = false,
        val latest: Release? = null,
        val lastChecked: Long = 0L,
        val error: String? = null,
        val progress: Float? = null,
        val installError: String? = null,
    ) {
        val updateAvailable get() = latest != null && compareVersions(latest.version, BuildConfig.VERSION_NAME) > 0
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    private val lock = Mutex()

    suspend fun check(ctx: Context) = withContext(Dispatchers.IO) {
        if (lock.isLocked) return@withContext
        lock.withLock {
            _state.update { it.copy(checking = true, error = null) }
            val result = runCatching { fetchLatest() }
            result.exceptionOrNull()?.let { Diag.log("UPDATE", "check failed: ${it.message}") }
                ?: result.getOrNull()?.let { Diag.log("UPDATE", "latest: ${it.version} (${it.source})") }
            val now = System.currentTimeMillis()
            Store.setLastUpdateCheck(ctx, now)
            _state.update {
                it.copy(
                    checking = false,
                    latest = result.getOrNull() ?: it.latest,
                    lastChecked = now,
                    error = result.exceptionOrNull()?.let { e -> e.message ?: "Couldn't check for updates" },
                )
            }
        }
    }

    /** On app start, at most every 12 hours. Errors stay quiet (e.g. Tailscale off). */
    suspend fun autoCheck(ctx: Context) {
        if (!Store.autoUpdate(ctx)) return
        if (System.currentTimeMillis() - Store.lastUpdateCheck(ctx) < AUTO_CHECK_EVERY_MS) return
        check(ctx)
        _state.update { it.copy(error = null) }
    }

    /** The newest release across all sources; fails only if every source fails. */
    private suspend fun fetchLatest(): Release = coroutineScope {
        val results = SOURCES.map { (name, url) -> async { name to runCatching { fetchFrom(name, url) } } }.awaitAll()
        results.forEach { (name, r) -> r.exceptionOrNull()?.let { Diag.log("UPDATE", "$name: ${it.message}") } }
        val found = results.mapNotNull { (_, r) -> r.getOrNull() }
        // Highest version; on a tie the earlier (preferred) source, as maxWith keeps the first maximum.
        found.maxWithOrNull { a, b -> compareVersions(a.version, b.version) }
            ?: error(results.firstNotNullOfOrNull { it.second.exceptionOrNull()?.message } ?: "Couldn't check for updates.")
    }

    private fun fetchFrom(name: String, url: String): Release {
        val conn = URL(url).openConnection() as HttpURLConnection
        val body = try {
            conn.connectTimeout = 12_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", UA)
            when (val code = conn.responseCode) {
                200 -> conn.inputStream.bufferedReader().use { it.readText() }
                404 -> error("Site Log isn't on $name yet.")
                401, 403 -> error("$name refused the check (error $code).")
                429 -> error("Too many checks right now. Try again in a minute.")
                else -> error("$name replied with error $code.")
            }
        } catch (e: java.io.IOException) {
            error("Couldn't reach GitHub or Open Updater. Check your connection.")
        } finally {
            conn.disconnect()
        }
        return parseReleases(name, body)
    }

    /** The newest usable release in a source's JSON: a list of releases (Open Updater) or one (GitHub's /releases/latest). */
    internal fun parseReleases(name: String, body: String): Release {
        val arr = body.trim().let { if (it.startsWith("{")) JSONArray().put(JSONObject(it)) else JSONArray(it) }
        val releases = (0 until arr.length()).map { arr.getJSONObject(it) }
            .filter { !it.optBoolean("draft") && !it.optBoolean("prerelease") }
            .mapNotNull { r -> apkAsset(r)?.let { a -> r to a } }
        if (releases.isEmpty()) error("No Site Log release has been published yet.")
        val (r, a) = releases.maxWith { x, y -> compareVersions(versionOf(x.first), versionOf(y.first)) }
        return Release(
            version = versionOf(r),
            notes = r.optString("body").trim(),
            apkUrl = a.getString("browser_download_url"),
            apkSize = a.optLong("size"),
            source = name,
            // GitHub lists each asset's SHA-256 as "sha256:<hex>"; checked after download when present.
            sha256 = a.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase(),
        )
    }

    private fun apkAsset(release: JSONObject): JSONObject? {
        val assets = release.optJSONArray("assets") ?: return null
        return (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull {
            val n = it.optString("name").lowercase()
            n.endsWith(".apk") && (n.contains("sitelog") || n.contains("site-log"))
        }
    }

    private fun versionOf(release: JSONObject): String {
        val tag = release.optString("tag_name")
        return Regex("\\d+(\\.\\d+)+").find(tag)?.value ?: tag.removePrefix("v")
    }

    fun compareVersions(a: String, b: String): Int {
        val x = Regex("\\d+").findAll(a).map { it.value.toInt() }.toList()
        val y = Regex("\\d+").findAll(b).map { it.value.toInt() }.toList()
        for (i in 0 until maxOf(x.size, y.size)) {
            val c = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return 0
    }

    fun canInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    fun installPermissionIntent(ctx: Context) =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))

    suspend fun downloadAndInstall(ctx: Context) = withContext(Dispatchers.IO) {
        val release = _state.value.latest ?: return@withContext
        if (_state.value.progress != null) return@withContext
        _state.update { it.copy(progress = 0f, installError = null) }
        try {
            val file = download(ctx, release)
            _state.update { it.copy(progress = 1f) }
            install(ctx, file)
        } catch (e: Exception) {
            Diag.error("UPDATE", "download/install failed", e)
            _state.update { it.copy(installError = e.message ?: "The download failed. Try again.") }
        } finally {
            _state.update { it.copy(progress = null) }
        }
    }

    private fun download(ctx: Context, release: Release): File {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "SiteLog-v${release.version}.apk")
        val conn = URL(release.apkUrl).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 20_000
            conn.readTimeout = 30_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", UA)
            if (conn.responseCode != 200) error("The download failed (error ${conn.responseCode}).")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: release.apkSize
            var received = 0L
            var shown = 0f
            conn.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        received += n
                        if (total > 0) {
                            val p = received.toFloat() / total
                            if (p - shown >= 0.01f) {
                                shown = p
                                _state.update { it.copy(progress = p.coerceAtMost(0.99f)) }
                            }
                        }
                    }
                }
            }
            if (total > 0 && received != total) error("The download was incomplete. Try again.")
        } finally {
            conn.disconnect()
        }
        release.sha256?.let { want ->
            val got = java.security.MessageDigest.getInstance("SHA-256").let { md ->
                file.inputStream().use { input -> val b = ByteArray(64 * 1024); while (true) { val n = input.read(b); if (n < 0) break; md.update(b, 0, n) } }
                md.digest().joinToString("") { "%02x".format(it) }
            }
            if (got != want) { file.delete(); error("The download didn't match the release (checksum). Try again.") }
        }
        return file
    }

    private fun install(ctx: Context, apk: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("sitelog.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val callback = PendingIntent.getBroadcast(
                ctx, id,
                Intent(ctx, InstallReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(callback.intentSender)
        }
    }

    internal fun reportInstallError(message: String) = _state.update { it.copy(installError = message) }
}

/** Gets the installer's result; if Android needs the user to confirm, shows its prompt. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)?.let {
                    context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> Unit
            else -> Updater.reportInstallError(
                intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)?.let { "Install failed: $it" }
                    ?: "Android couldn't install the update.",
            )
        }
    }
}
