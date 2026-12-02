package app.sitelog

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebChromeClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * West Lindsey's public planning portal (Statmap HorizoNext). Its pages link to applications by an internal
 * number, so a reference is first looked up through the portal's own public search (the same request its
 * website makes; only the reference is sent). The lookup also gives the address and proposal.
 */
object Portal {
    const val HOST = "westlindsey-publicportal.statmap.co.uk"
    private const val BASE = "https://$HOST/horizoNext"
    const val SEARCH_URL = "$BASE/publicportal/planningapplications/"
    private const val API = "$BASE/api/publicportal/planningApplications/pageRequest"

    fun pageUrl(id: String) = "$BASE/publicportal/planningapplications/$id"

    data class App(val id: String, val ref: String, val address: String, val proposal: String, val status: String, val decision: String) {
        /** The portal's address is several lines in capitals; one line, as it would be typed. */
        val oneLineAddress get() = address.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ") { titleCase(it) }
    }

    private fun titleCase(s: String) = if (s.any { it.isLowerCase() }) s else s.lowercase().split(' ').joinToString(" ") { w ->
        // Postcodes stay in capitals.
        if (w.any(Char::isDigit) && w.length <= 4) w.uppercase() else w.replaceFirstChar { it.titlecase() }
    }

    fun parse(json: String): List<App> {
        val arr = JSONObject(json).optJSONArray("records") ?: JSONArray()
        return (0 until arr.length()).map { arr.getJSONObject(it) }.map {
            App(it.optString("id"), it.optString("name"), it.optString("address"), it.optString("proposal"), it.optString("status"), it.optString("decision"))
        }
    }

    /** Finds an application by reference; null if the portal doesn't have it. Throws on network trouble. */
    suspend fun lookup(ref: String): App? = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("select", JSONObject().apply { listOf("name", "id", "address", "proposal", "status", "decision").forEach { put(it, true) } })
            put("pageSize", 5); put("offset", 0)
            put("filter", JSONObject().put("parts", JSONArray().put(JSONObject().put("filterItems", JSONArray().put(
                JSONObject().put("columnName", "appRef").put("operator", "=").put("value", ref),
            )))))
            put("order", JSONObject())
            put("advancedFilter", JSONObject().put("parts", JSONArray()))
        }.toString()
        val conn = URL(API).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            conn.outputStream.use { it.write(body.toByteArray()) }
            if (conn.responseCode != 200) error("The planning portal replied with error ${conn.responseCode}")
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            parse(text).firstOrNull { it.ref.equals(ref, ignoreCase = true) }
        } finally {
            conn.disconnect()
        }
    }

    /** Looks up a site and keeps the portal id, proposal (and address, if none was typed). Returns the app or null. */
    suspend fun refresh(site: Site): App? {
        val app = runCatching { lookup(site.ref) }
            .onFailure { Diag.error("PORTAL", "lookup ${site.ref} failed", it) }
            .getOrThrow()
        Diag.log("PORTAL", if (app == null) "${site.ref} not found" else "${site.ref} → id ${app.id} (${app.status})")
        if (app != null) Repo.update(site.ref) {
            it.copy(portalId = app.id, proposal = app.proposal, address = it.address.ifBlank { app.oneLineAddress })
        }
        return app
    }
}

/** The application's page on the planning portal, inside the app. Links off the portal open in the browser. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PortalScreen(ref: String, id: String? = null, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val site = Repo.site(ref)
    var url by remember { mutableStateOf((id ?: site?.portalId)?.let { Portal.pageUrl(it) }) }
    var problem by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var web by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }

    LaunchedEffect(ref) {
        if (url != null) return@LaunchedEffect
        try {
            val app = if (site != null) Portal.refresh(site) else Portal.lookup(ref)
            if (app != null) url = Portal.pageUrl(app.id)
            else { problem = "$ref isn't on the planning portal (yet). Showing the portal's search instead."; url = Portal.SEARCH_URL }
        } catch (e: Exception) {
            problem = "Couldn't reach the planning portal. Check your connection."
            url = Portal.SEARCH_URL
        }
    }
    BackHandler { if (canGoBack) web?.goBack() else onBack() }

    Column(Modifier.fillMaxSize()) {
        ScreenTitle(ref, onBack) {
            SmallAction("Reload") { web?.reload() }
            SmallAction("Browser") { (web?.url ?: url)?.let { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) } }
        }
        if (progress in 0.01f..0.99f) LinearProgressIndicator(progress = { progress }, color = Ink.Accent, trackColor = Ink.LightGrey, modifier = Modifier.fillMaxWidth().height(2.dp))
        else Box(Modifier.height(2.dp))
        problem?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = Ink.Accent, modifier = Modifier.fillMaxWidth().background(Ink.AccentSoft).padding(horizontal = 20.dp, vertical = 8.dp))
        }
        val target = url
        if (target == null) {
            Text("Looking up $ref on the planning portal…", style = MaterialTheme.typography.bodyMedium, color = Ink.Grey, modifier = Modifier.padding(20.dp))
        } else {
            AndroidView(
                modifier = Modifier.fillMaxWidth().weight(1f).navigationBarsPadding(),
                factory = { c ->
                    WebView(c).apply {
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val u = request.url
                                if (u.host == Portal.HOST) return false
                                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, u)) }
                                return true
                            }
                            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) { canGoBack = view.canGoBack() }
                            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) { canGoBack = view.canGoBack() }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView, newProgress: Int) { progress = newProgress / 100f }
                        }
                        // Plans and documents that download (PDFs) open in the phone's viewer.
                        setDownloadListener { dl, _, _, mime, _ ->
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(dl), mime)) }
                                .onFailure { Toast.makeText(ctx, "No app here can open that file.", Toast.LENGTH_LONG).show() }
                        }
                        loadUrl(target)
                        web = this
                    }
                },
            )
        }
    }
}
