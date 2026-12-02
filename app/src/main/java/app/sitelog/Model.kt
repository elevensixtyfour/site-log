package app.sitelog

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Planning application references look like WL/2026/01234. */
/**
 * What kind of work the app is set up for (Settings). Each mode keeps its own sites and visits. Only Planning
 * uses the public planning portal; Building Control and Enforcement references are typed in freely.
 */
enum class WorkMode(val key: String, val label: String, val refLabel: String, val placeholder: String) {
    PLANNING("planning", "Planning", "Application reference", "2026/01234"),
    BUILDING_CONTROL("bc", "Building Control", "Building control reference", "e.g. FP/26/00123"),
    ENFORCEMENT("enf", "Planning Enforcement", "Enforcement reference", "e.g. ENF/26/045");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: PLANNING
    }
}

object Ref {
    /** Planning applications (on the public portal) and pre-application advice (internal only, e.g. PRE/2026/00264). */
    const val WL = "WL"
    const val PRE = "PRE"
    private val PATTERN = Regex("^(WL|PRE)/20\\d{2}/\\d{5}$")
    const val DIGITS = 9

    fun isValid(ref: String) = PATTERN.matches(ref)

    /** Pre-apps aren't on the planning portal: no lookups, no portal page; details are typed in. */
    fun isPre(ref: String) = ref.startsWith("$PRE/")

    fun prefix(ref: String) = if (isPre(ref)) PRE else WL

    /** The 9 digits of whatever was typed or pasted ("wl/2026/01234", "2026 01234", ...). */
    fun digits(input: String): String = input.filter(Char::isDigit).take(DIGITS)

    /** "202601234" -> "WL/2026/01234" (or PRE/…; partial input gives a partial reference). */
    fun format(digits: String, prefix: String = WL): String {
        val d = digits(digits)
        return if (d.length <= 4) "$prefix/$d" else "$prefix/${d.take(4)}/${d.drop(4)}"
    }

    /** Why the typed digits aren't a reference yet, or null when they are. */
    fun problem(digits: String): String? = when {
        digits.length < 4 -> "Enter the year, e.g. 2026"
        !digits.startsWith("20") -> "The year must start with 20"
        digits.length < DIGITS -> "Enter the 5-digit number (${DIGITS - digits.length} more)"
        else -> null
    }

    /** Folder/file-safe form: WL/2026/01234 -> WL-2026-01234. */
    fun safe(ref: String) = ref.replace('/', '-').replace(Regex("[^A-Za-z0-9 ._-]"), "_")

    // Free-text references (Building Control and Enforcement): letters, digits, / - . and spaces, upper case.
    private val FREE = Regex("^[A-Z0-9][A-Z0-9/ ._-]{1,39}$")

    fun tidyFree(input: String) = input.uppercase().replace(Regex("\\s+"), " ").trimStart().take(40)

    fun isValidFree(ref: String) = FREE.matches(ref.trim())

    fun problemFree(ref: String): String? = when {
        ref.isBlank() -> "Enter the reference"
        !isValidFree(ref) -> "Use letters, numbers, / and - only"
        else -> null
    }

    fun currentYearDigits(): String = Calendar.getInstance().get(Calendar.YEAR).toString()
}

data class Photo(
    val file: String,
    val takenAt: Long,
    val caption: String = "",
    val lat: Double? = null,
    val lon: Double? = null,
    val accuracy: Float? = null,
) {
    fun toJson() = JSONObject().apply {
        put("file", file); put("takenAt", takenAt); put("caption", caption)
        lat?.let { put("lat", it) }; lon?.let { put("lon", it) }; accuracy?.let { put("accuracy", it.toDouble()) }
    }

    val hasLocation get() = lat != null && lon != null

    companion object {
        fun fromJson(o: JSONObject) = Photo(
            file = o.getString("file"),
            takenAt = o.optLong("takenAt"),
            caption = o.optString("caption"),
            lat = if (o.has("lat")) o.getDouble("lat") else null,
            lon = if (o.has("lon")) o.getDouble("lon") else null,
            accuracy = if (o.has("accuracy")) o.getDouble("accuracy").toFloat() else null,
        )
    }
}

data class Site(
    val ref: String,
    val address: String = "",
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val photos: List<Photo> = emptyList(),
    /** When the PDF was last saved/shared, and where to. */
    val uploadedAt: Long? = null,
    val uploadedTo: String? = null,
    /** Photo count at the last upload, to spot photos added since. */
    val uploadedPhotos: Int = 0,
    /** From the council's planning portal: the application's internal id (for links) and its proposal. */
    val portalId: String? = null,
    val proposal: String = "",
    val mode: WorkMode = WorkMode.PLANNING,
) {
    val isDone get() = uploadedAt != null && uploadedPhotos == photos.size && photos.isNotEmpty()

    /** Not on the planning portal (pre-apps, Building Control, Enforcement): details are typed in, no lookups. */
    val manual get() = mode != WorkMode.PLANNING || Ref.isPre(ref)

    fun toJson() = JSONObject().apply {
        put("ref", ref); put("address", address); put("notes", notes); put("createdAt", createdAt)
        put("photos", JSONArray().apply { photos.forEach { put(it.toJson()) } })
        uploadedAt?.let { put("uploadedAt", it) }
        uploadedTo?.let { put("uploadedTo", it) }
        put("uploadedPhotos", uploadedPhotos)
        portalId?.let { put("portalId", it) }
        put("proposal", proposal)
        put("mode", mode.key)
    }

    companion object {
        fun fromJson(o: JSONObject): Site {
            val arr = o.optJSONArray("photos") ?: JSONArray()
            return Site(
                ref = o.getString("ref"),
                address = o.optString("address"),
                notes = o.optString("notes"),
                createdAt = o.optLong("createdAt"),
                photos = (0 until arr.length()).map { Photo.fromJson(arr.getJSONObject(it)) },
                uploadedAt = if (o.has("uploadedAt")) o.getLong("uploadedAt") else null,
                uploadedTo = if (o.has("uploadedTo")) o.getString("uploadedTo") else null,
                uploadedPhotos = o.optInt("uploadedPhotos"),
                portalId = if (o.has("portalId")) o.getString("portalId") else null,
                proposal = o.optString("proposal"),
                mode = WorkMode.of(o.optString("mode", null)),
            )
        }

        fun listToJson(sites: List<Site>) = JSONArray().apply { sites.forEach { put(it.toJson()) } }.toString(1)

        fun listFromJson(text: String): List<Site> {
            val arr = JSONArray(text)
            return (0 until arr.length()).map { fromJson(arr.getJSONObject(it)) }
        }
    }
}

/**
 * All sites and their photos. Photos live in files/sites/WL-2026-01234/, the index in files/sites.json
 * (written atomically). Everything stays private to the app until a PDF is saved or shared.
 */
object Repo {
    private lateinit var root: File
    private lateinit var index: File
    private val _sites = MutableStateFlow<List<Site>>(emptyList())
    val sites: StateFlow<List<Site>> = _sites

    fun init(ctx: Context) {
        if (::root.isInitialized) return
        root = File(ctx.filesDir, "sites").apply { mkdirs() }
        index = File(ctx.filesDir, "sites.json")
        _sites.value = runCatching { Site.listFromJson(index.readText()) }.getOrDefault(emptyList())
        Visits.init(ctx, _sites.value)
    }

    fun site(ref: String) = _sites.value.firstOrNull { it.ref == ref }

    fun dir(ref: String) = File(root, Ref.safe(ref)).apply { mkdirs() }

    fun file(ref: String, photo: Photo) = File(dir(ref), photo.file)

    fun newPhotoFile(ref: String): File {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.UK).format(Date())
        var f = File(dir(ref), "${Ref.safe(ref)}_$stamp.jpg")
        var n = 2
        while (f.exists()) f = File(dir(ref), "${Ref.safe(ref)}_${stamp}_${n++}.jpg")
        return f
    }

    @Synchronized
    private fun commit(sites: List<Site>) {
        _sites.value = sites
        val tmp = File(index.path + ".tmp")
        tmp.writeText(Site.listToJson(sites))
        if (!tmp.renameTo(index)) { index.delete(); tmp.renameTo(index) }
    }

    @Synchronized
    fun add(site: Site): Boolean {
        if (site(site.ref) != null) return false
        commit(_sites.value + site)
        return true
    }

    @Synchronized
    fun update(ref: String, change: (Site) -> Site) {
        commit(_sites.value.map { if (it.ref == ref) change(it) else it })
    }

    /** Changes a site's details; a new reference moves its photo folder too. False if the new ref is taken. */
    @Synchronized
    fun edit(oldRef: String, newRef: String, address: String, notes: String, proposal: String? = null): Boolean {
        if (newRef != oldRef) {
            if (site(newRef) != null) return false
            val from = File(root, Ref.safe(oldRef))
            val to = File(root, Ref.safe(newRef))
            if (from.exists()) from.renameTo(to)
        }
        update(oldRef) {
            it.copy(ref = newRef, address = address, notes = notes, proposal = proposal ?: it.proposal,
                portalId = if (newRef != oldRef || Ref.isPre(newRef)) null else it.portalId)
        }
        if (newRef != oldRef) Visits.rename(oldRef, newRef)
        Visits.updateAddress(newRef, address)
        return true
    }

    @Synchronized
    fun delete(ref: String) {
        File(root, Ref.safe(ref)).deleteRecursively()
        commit(_sites.value.filterNot { it.ref == ref })
    }

    fun addPhoto(ref: String, photo: Photo) {
        update(ref) { it.copy(photos = it.photos + photo) }
        Visits.photoTaken(ref, site(ref)?.address.orEmpty(), photo.takenAt, +1)
    }

    fun removePhoto(ref: String, photo: Photo) {
        Visits.photoTaken(ref, site(ref)?.address.orEmpty(), photo.takenAt, -1)
        file(ref, photo).delete()
        update(ref) { s -> s.copy(photos = s.photos.filterNot { it.file == photo.file }) }
    }

    fun setCaption(ref: String, photo: Photo, caption: String) =
        update(ref) { s -> s.copy(photos = s.photos.map { if (it.file == photo.file) it.copy(caption = caption) else it }) }

    fun markUploaded(ref: String, where: String) = update(ref) {
        it.copy(uploadedAt = System.currentTimeMillis(), uploadedTo = where, uploadedPhotos = it.photos.size)
    }
}

/** One day's visit to one site. Kept after the site itself is removed, so the history stays complete. */
data class Visit(val day: String, val ref: String, val address: String = "", val photos: Int = 0, val manual: Boolean = false, val mode: WorkMode = WorkMode.PLANNING) {
    fun toJson() = JSONObject().apply { put("day", day); put("ref", ref); put("address", address); put("photos", photos); put("manual", manual); put("mode", mode.key) }

    companion object {
        fun fromJson(o: JSONObject) = Visit(o.getString("day"), o.getString("ref"), o.optString("address"), o.optInt("photos"), o.optBoolean("manual"), WorkMode.of(o.optString("mode", null)))
        fun listToJson(v: List<Visit>) = JSONArray().apply { v.forEach { put(it.toJson()) } }.toString(1)
        fun listFromJson(text: String): List<Visit> { val a = JSONArray(text); return (0 until a.length()).map { fromJson(a.getJSONObject(it)) } }
    }
}

/**
 * Site visit history (files/visits.json): a visit is logged automatically for each day photos are taken for
 * a site, and can be added by hand for visits without photos. Days are "yyyy-MM-dd" in local time.
 */
object Visits {
    private lateinit var file: File
    private val _all = MutableStateFlow<List<Visit>>(emptyList())
    val all: StateFlow<List<Visit>> = _all
    private val dayFmt get() = SimpleDateFormat("yyyy-MM-dd", Locale.UK)

    fun day(time: Long): String = dayFmt.format(Date(time))

    fun init(ctx: Context, sites: List<Site>) {
        file = File(ctx.filesDir, "visits.json")
        _all.value = if (file.exists()) runCatching { Visit.listFromJson(file.readText()) }.getOrDefault(emptyList())
        else fromPhotos(sites).also { if (it.isNotEmpty()) save(it) }
    }

    /** Rebuilds visits from photo dates (first run, for sites that already have photos). */
    fun fromPhotos(sites: List<Site>): List<Visit> = sites.flatMap { s ->
        s.photos.groupBy { day(it.takenAt) }.map { (d, ps) -> Visit(d, s.ref, s.address, ps.size, mode = s.mode) }
    }

    @Synchronized
    private fun save(v: List<Visit>) {
        _all.value = v.sortedWith(compareBy<Visit> { it.day }.thenBy { it.ref })
        if (!::file.isInitialized) return
        val tmp = File(file.path + ".tmp")
        tmp.writeText(Visit.listToJson(_all.value))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    @Synchronized
    fun photoTaken(ref: String, address: String, time: Long, delta: Int) {
        val d = day(time)
        val list = _all.value.toMutableList()
        val i = list.indexOfFirst { it.day == d && it.ref == ref }
        if (i < 0) { if (delta > 0) list += Visit(d, ref, address, delta, mode = Repo.site(ref)?.mode ?: Store.mode.value) }
        else {
            val v = list[i].copy(photos = maxOf(0, list[i].photos + delta), address = address.ifBlank { list[i].address })
            if (v.photos == 0 && !v.manual) list.removeAt(i) else list[i] = v
        }
        save(list)
    }

    @Synchronized
    fun addManual(day: String, ref: String, address: String) {
        val list = _all.value.toMutableList()
        val i = list.indexOfFirst { it.day == day && it.ref == ref }
        if (i >= 0) list[i] = list[i].copy(manual = true) else list += Visit(day, ref, address, 0, manual = true, mode = Repo.site(ref)?.mode ?: Store.mode.value)
        save(list)
    }

    @Synchronized
    fun remove(v: Visit) = save(_all.value.filterNot { it.day == v.day && it.ref == v.ref })

    @Synchronized
    fun rename(old: String, new: String) = save(_all.value.map { if (it.ref == old) it.copy(ref = new) else it })

    @Synchronized
    fun updateAddress(ref: String, address: String) {
        if (address.isBlank()) return
        save(_all.value.map { if (it.ref == ref) it.copy(address = address) else it })
    }

    fun onDay(day: String) = _all.value.filter { it.day == day }
}
