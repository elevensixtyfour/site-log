package app.sitelog

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * One live application from the planning portal. Only these fields are kept: the portal's details also hold
 * applicant and agent names and contact details, which are never stored or logged.
 * Dates are "yyyy-MM-dd" (or "" when the portal has none).
 */
data class PortalApp(
    val id: String,
    val ref: String,
    val address: String,
    val proposal: String,
    val status: String,
    val decision: String,
    val received: String,
    val valid: String = "",
    val target: String = "",
    val comments: String = "",
    val decided: String = "",
    val type: String = "",
    val officer: String = "",
    val ward: String = "",
    val parish: String = "",
    /** False when only the search record could be read (details failed to load). */
    val detailed: Boolean = false,
) {
    val oneLineAddress get() = Portal.App(id, ref, address, proposal, status, decision).oneLineAddress

    fun toJson() = JSONObject().apply {
        put("id", id); put("ref", ref); put("address", address); put("proposal", proposal); put("status", status)
        put("decision", decision); put("received", received); put("valid", valid); put("target", target)
        put("comments", comments); put("decided", decided); put("type", type); put("officer", officer)
        put("ward", ward); put("parish", parish); put("detailed", detailed)
    }

    companion object {
        fun fromJson(o: JSONObject) = PortalApp(
            o.optString("id"), o.optString("ref"), o.optString("address"), o.optString("proposal"), o.optString("status"),
            o.optString("decision"), o.optString("received"), o.optString("valid"), o.optString("target"),
            o.optString("comments"), o.optString("decided"), o.optString("type"), o.optString("officer"),
            o.optString("ward"), o.optString("parish"), o.optBoolean("detailed"),
        )
    }
}

/** Fields the Applications list can show or hide. */
enum class AppField(val label: String) {
    Address("Address"), Proposal("Proposal"), Officer("Officer"), Type("Type"), Received("Received"), Valid("Valid"),
    Target("Decision due"), Comments("Comments by"), Status("Status"), Decision("Decision"), Ward("Ward"), Parish("Parish");

    companion object {
        val DEFAULT = setOf(Address, Officer, Type, Received, Target)
    }
}

enum class AppSort(val label: String) {
    Received("Newest"), Target("Decision due"), Ref("Reference"), Parish("Parish"), Officer("Officer")
}

/**
 * The live applications list, from the portal's public API: one search for every live application, then each
 * one's details (case officer, type, dates), six at a time. The portal's search can't filter by officer, so
 * the whole live list (a few hundred) is fetched and filtered here. Kept on the phone between refreshes.
 */
object Applications {
    private const val BASE = "https://${Portal.HOST}/horizoNext/api/publicportal/planningApplications"
    const val STALE_MS = 12L * 60 * 60 * 1000
    private lateinit var file: File

    private val _all = MutableStateFlow<List<PortalApp>>(emptyList())
    val all: StateFlow<List<PortalApp>> = _all
    private val _syncedAt = MutableStateFlow(0L)
    val syncedAt: StateFlow<Long> = _syncedAt

    fun init(ctx: Context) {
        file = File(ctx.filesDir, "applications.json")
        runCatching {
            if (file.exists()) {
                val o = JSONObject(file.readText())
                _syncedAt.value = o.optLong("syncedAt")
                val a = o.getJSONArray("apps")
                _all.value = (0 until a.length()).map { PortalApp.fromJson(a.getJSONObject(it)) }
            }
        }.onFailure { Diag.error("APPS", "couldn't read the saved list", it) }
    }

    /** The portal's spelling of [typed] (the cover-page name), if it's one of [officers]. */
    fun matchOfficer(officers: List<String>, typed: String): String? {
        val t = typed.trim().replace(Regex("\\s+"), " ")
        return if (t.isEmpty()) null else officers.firstOrNull { it.equals(t, ignoreCase = true) }
    }

    /** References visited with their PDF uploaded (to OneDrive or shared): ticked off the Applications list. */
    fun visitedRefs(sites: List<Site>) = sites.filter { it.uploadedAt != null && it.photos.isNotEmpty() }.map { it.ref }.toSet()

    fun officers(apps: List<PortalApp>) = apps.map { it.officer }.filter { it.isNotBlank() }.distinct().sorted()

    /** [officer] exact (null = everyone); [query] matches officer, reference, address, proposal, parish or type. */
    fun filter(apps: List<PortalApp>, officer: String?, query: String): List<PortalApp> {
        val q = query.trim()
        return apps.filter { a ->
            (officer == null || a.officer.equals(officer, ignoreCase = true)) &&
                (q.isEmpty() || listOf(a.officer, a.ref, a.address, a.proposal, a.parish, a.type).any { it.contains(q, ignoreCase = true) })
        }
    }

    fun sort(apps: List<PortalApp>, by: AppSort): List<PortalApp> = when (by) {
        AppSort.Received -> apps.sortedWith(compareByDescending<PortalApp> { it.received }.thenByDescending { it.ref })
        // Soonest first; those without a date last.
        AppSort.Target -> apps.sortedWith(compareBy<PortalApp> { it.target.ifEmpty { "9999" } }.thenBy { it.ref })
        AppSort.Ref -> apps.sortedBy { it.ref }
        AppSort.Parish -> apps.sortedWith(compareBy<PortalApp> { it.parish.ifEmpty { "~" }.lowercase() }.thenBy { it.ref })
        AppSort.Officer -> apps.sortedWith(compareBy<PortalApp> { it.officer.ifEmpty { "~" }.lowercase() }.thenBy { it.ref })
    }

    private fun date(v: Any?): String = (v as? String)?.take(10)?.takeIf { it.length == 10 } ?: ""

    /** The search page's records (id, reference, address…). */
    fun parseList(json: String): Pair<Int, List<PortalApp>> {
        val o = JSONObject(json)
        val arr = o.optJSONArray("records") ?: JSONArray()
        val apps = (0 until arr.length()).map { arr.getJSONObject(it) }.map {
            PortalApp(
                it.optString("id"), it.optString("name"), it.optString("address"), it.optString("proposal"),
                it.optString("status"), it.optString("decision"), date(it.opt("receivedDate")),
            )
        }
        return o.optInt("total", apps.size) to apps
    }

    /** Adds the fields this list uses from an application's details; everything else in them is ignored. */
    fun withDetail(app: PortalApp, json: String): PortalApp {
        val d = JSONObject(json)
        fun str(k: String) = d.opt(k).let { if (it is String) it.trim() else "" }
        fun name(k: String) = (d.opt(k) as? JSONObject)?.opt("name").let { if (it is String) it.trim() else "" }
        return app.copy(
            valid = date(d.opt("validDate")),
            target = date(d.opt("decisionTargetDate")),
            comments = date(d.opt("publicResponseDeadline")),
            decided = date(d.opt("decisionDate")),
            type = name("applicationType"),
            officer = name("caseOfficer"),
            ward = titleCase(str("ward")),
            parish = str("parish"),
            received = app.received.ifEmpty { date(d.opt("receivedDate")) },
            detailed = true,
        )
    }

    private fun titleCase(s: String) = if (s.any { it.isLowerCase() }) s
    else s.lowercase().split(' ').joinToString(" ") { w -> if (w in setOf("and", "of", "the", "with")) w else w.replaceFirstChar { it.titlecase() } }

    private fun http(url: String, body: String? = null): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("Accept", "application/json")
            if (body != null) {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toByteArray()) }
            }
            if (conn.responseCode != 200) error("The planning portal replied with error ${conn.responseCode}")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun liveRequest(offset: Int, size: Int) = JSONObject().apply {
        put("filter", JSONObject().put("parts", JSONArray().put(JSONObject().put("filterItems", JSONArray().put(
            JSONObject().put("columnName", "status").put("operator", "=").put("value", "Live"),
        )))))
        put("advancedFilter", JSONObject().put("parts", JSONArray()))
        put("order", JSONObject())
        put("pageSize", size); put("offset", offset)
    }.toString()

    /** Fetches every live application and its details. [progress] gets (done, total). Throws if the list can't load. */
    suspend fun sync(progress: (Int, Int) -> Unit): Int = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val list = mutableListOf<PortalApp>()
        var total: Int
        do {
            val (t, page) = parseList(http("$BASE/pageRequest", liveRequest(list.size, 500)))
            total = t
            list += page
        } while (page.isNotEmpty() && list.size < total && list.size < 3000)
        progress(0, list.size)

        // Details six at a time. A failed one keeps what was known before, so one hiccup doesn't lose an officer.
        val previous = _all.value.associateBy { it.id }
        val done = AtomicInteger()
        val failed = AtomicInteger()
        val gate = Semaphore(6)
        val apps = coroutineScope {
            list.map { app ->
                async {
                    gate.withPermit {
                        val full = runCatching { withDetail(app, http("$BASE/${app.id}")) }.getOrElse {
                            failed.incrementAndGet()
                            previous[app.id]?.takeIf { it.detailed }?.let { old ->
                                old.copy(address = app.address, proposal = app.proposal, status = app.status, decision = app.decision)
                            } ?: app
                        }
                        progress(done.incrementAndGet(), list.size)
                        full
                    }
                }
            }.awaitAll()
        }
        _all.value = apps
        _syncedAt.value = System.currentTimeMillis()
        save()
        Diag.log("APPS", "synced ${apps.size} live applications (${failed.get()} details failed) in ${(System.currentTimeMillis() - started) / 1000}s")
        apps.size
    }

    private fun save() = runCatching {
        val o = JSONObject().put("syncedAt", _syncedAt.value).put("apps", JSONArray().apply { _all.value.forEach { put(it.toJson()) } })
        val tmp = File(file.path + ".tmp")
        tmp.writeText(o.toString())
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }.onFailure { Diag.error("APPS", "couldn't save the list", it) }

    /**
     * Puts applications on the visit list for [day]: each becomes a site (if it isn't one already) with the
     * portal's address, proposal and link, and a planned visit in the calendar. Returns how many sites were new.
     */
    fun addToVisits(apps: List<PortalApp>, day: String): Int {
        var created = 0
        for (a in apps) {
            val existing = Repo.site(a.ref)
            if (existing == null) {
                if (Repo.add(Site(a.ref, a.oneLineAddress, portalId = a.id, proposal = a.proposal))) created++
            } else {
                Repo.update(a.ref) { it.copy(portalId = a.id, proposal = a.proposal, address = it.address.ifBlank { a.oneLineAddress }) }
            }
            Visits.addManual(day, a.ref, Repo.site(a.ref)?.address ?: a.oneLineAddress)
        }
        Diag.log("APPS", "added ${apps.size} to visits on $day ($created new sites)")
        return created
    }

    private val inFmt = SimpleDateFormat("yyyy-MM-dd", Locale.UK)
    private val outFmt = SimpleDateFormat("d MMM yyyy", Locale.UK)
    fun pretty(day: String): String = if (day.isEmpty()) "–" else runCatching { outFmt.format(inFmt.parse(day)!!) }.getOrDefault(day)
}
