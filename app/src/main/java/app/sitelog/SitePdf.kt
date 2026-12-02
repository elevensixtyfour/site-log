package app.sitelog

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Builds the site visit report: a cover page, then the photos (1, 2 or 4 a page) with time, place and caption. */
object SitePdf {
    private const val M = 40f            // page margin
    private const val TOP = 74f           // content top on photo pages
    private const val BOTTOM = 800f       // content bottom
    private const val GAP = 16f
    private const val CAPTION_H = 56f
    // Site notes box
    private const val NOTE_SIZE = 10.5f
    private const val NOTE_LH = NOTE_SIZE * 1.35f
    private const val NOTE_PAD = 12f
    private const val NOTE_HEAD = 20f     // "SITE NOTES" label inside the box
    private val NOTE_W = PdfWriter.A4_W - 2 * M - 2 * NOTE_PAD

    private val day = SimpleDateFormat("d MMM yyyy", Locale.UK)
    private val dayTime = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.UK)
    private val time = SimpleDateFormat("d MMM HH:mm", Locale.UK)
    private val fileDay = SimpleDateFormat("yyyy-MM-dd", Locale.UK)

    fun fileName(site: Site) = "${Ref.safe(site.ref)} Site Visit Photos ${fileDay.format(Date())}.pdf"

    fun location(p: Photo): String? {
        if (!p.hasLocation) return null
        val acc = p.accuracy?.let { " (±${it.toInt()} m)" } ?: ""
        return String.format(Locale.UK, "%.5f, %.5f", p.lat, p.lon) + acc
    }

    fun visitDates(site: Site): String {
        val days = site.photos.map { day.format(Date(it.takenAt)) }.distinct()
        return when {
            days.isEmpty() -> "—"
            days.size <= 3 -> days.joinToString(", ")
            else -> "${days.first()} – ${days.last()}"
        }
    }

    /** Writes the report to the app's cache and returns it. [progress] gets photos done / total. */
    fun build(ctx: Context, site: Site, perPage: Int, officer: String, mapPage: Boolean = true, progress: (Int, Int) -> Unit = { _, _ -> }): File {
        require(site.photos.isNotEmpty()) { "Take some photos first." }
        val dir = File(ctx.cacheDir, "pdf").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val file = File(dir, fileName(site))
        val photos = site.photos.sortedBy { it.takenAt }
        val per = perPage.coerceIn(1, 4).let { if (it == 3) 2 else it }
        val photoPages = ceil(photos.size / per.toDouble()).toInt()
        // The location map goes on the last page when any photo has a position.
        val withMap = mapPage && photos.any { it.hasLocation }
        val noteLines = if (site.notes.isNotBlank()) PdfWriter.wrap(site.notes.trim(), NOTE_SIZE, NOTE_W) else emptyList()
        var notePages = emptyList<List<String>>()
        var totalPages = 1 + photoPages + if (withMap) 1 else 0
        val created = dayTime.format(Date())
        val maxEdge = when (per) { 1 -> 2200; 2 -> 1800; else -> 1300 }

        file.outputStream().buffered().use { os ->
            val pdf = PdfWriter(os, "${site.ref} site visit photographs")
            pdf.page {
                // Notes that don't fit in the cover's box carry on over extra pages before the photos.
                val rest = cover(site, officer, created, photos.size, noteLines)
                notePages = rest.chunked(notesPerPage(TOP + 24f))
                totalPages += notePages.size
                footer(site, 1, totalPages, created)
            }
            notePages.forEachIndexed { i, lines ->
                pdf.page {
                    header(site)
                    text(M, TOP, "Site notes (continued)", 15f, bold = true)
                    notesBox(TOP + 24f, lines, more = i < notePages.size - 1)
                    footer(site, 2 + i, totalPages, created)
                }
            }
            val cols = if (per == 4) 2 else 1
            val rows = if (per == 1) 1 else 2
            val cellW = (PdfWriter.A4_W - 2 * M - (cols - 1) * GAP) / cols
            val cellH = (BOTTOM - TOP - (rows - 1) * GAP) / rows
            var done = 0
            photos.chunked(per).forEachIndexed { pageIndex, chunk ->
                val jpegs = chunk.map { prepare(Repo.file(site.ref, it), maxEdge) }
                pdf.page {
                    header(site)
                    chunk.forEachIndexed { i, photo ->
                        val x = M + (i % cols) * (cellW + GAP)
                        val y = TOP + (i / cols) * (cellH + GAP)
                        cell(photo, jpegs[i], pageIndex * per + i + 1, photos.size, x, y, cellW, cellH)
                    }
                    footer(site, pageIndex + 2 + notePages.size, totalPages, created)
                }
                done += chunk.size
                progress(done, photos.size)
            }
            if (withMap) {
                val numbered = photos.mapIndexed { i, p -> (i + 1) to p }
                val map = runCatching { SiteMap.render(ctx, numbered) }.onFailure { Diag.error("PDF", "map failed", it) }.getOrNull()
                pdf.page {
                    header(site)
                    mapPage(numbered, map)
                    footer(site, totalPages, totalPages, created)
                }
            }
            pdf.finish()
        }
        return file
    }

    /** Draws the cover; returns the note lines that didn't fit on it. */
    private fun PdfWriter.Page.cover(site: Site, officer: String, created: String, count: Int, noteLines: List<String>): List<String> {
        val w = PdfWriter.A4_W - 2 * M
        rect(0f, 0f, PdfWriter.A4_W, 8f, 0.18f)
        text(M, 64f, (if (site.mode != WorkMode.PLANNING) "${site.mode.label.uppercase()} · " else "") + "SITE VISIT PHOTOGRAPHS", 11f, bold = true, grey = 0.45f)
        text(M, 84f, site.ref, 34f, bold = true)
        var y = 132f
        if (site.address.isNotBlank()) y = paragraph(M, y, w, site.address, 15f) + 6f
        line(M, y + 8f, M + w, y + 8f)
        y += 28f
        val rows = listOfNotNull(
            (if (Ref.isPre(site.ref)) "Pre-application reference" else site.mode.refLabel) to site.ref,
            if (site.address.isNotBlank()) "Site address" to site.address else null,
            if (site.proposal.isNotBlank()) (if (site.manual) "Description" else "Proposal") to site.proposal else null,
            "Date of visit" to visitDates(site),
            if (officer.isNotBlank()) "Officer" to officer else null,
            "Photographs" to count.toString(),
            "Report created" to created,
        )
        val labelW = 150f
        for ((label, value) in rows) {
            text(M, y, label, 10.5f, grey = 0.45f)
            y = max(y + 16f, paragraph(M + labelW, y, w - labelW, value, 10.5f, bold = true)) + 4f
        }
        if (noteLines.isEmpty()) return emptyList()
        y += 14f
        val fit = notesPerPage(y)
        // Too little room for a useful box (a very long proposal): put all the notes on the next page.
        if (fit < 3) {
            text(M, y, "Site notes are on the next page.", 10.5f, bold = true)
            return noteLines
        }
        val shown = if (noteLines.size <= fit + 1) noteLines else noteLines.take(fit)
        notesBox(y, shown, more = shown.size < noteLines.size)
        return noteLines.drop(shown.size)
    }

    /** How many note lines fit in a box starting at [top], above the footer (one line kept for "continued"). */
    fun notesPerPage(top: Float): Int = ((BOTTOM - top - NOTE_PAD - NOTE_HEAD - NOTE_PAD) / NOTE_LH).toInt().minus(1).coerceAtLeast(0)

    /** The boxed "SITE NOTES" panel; [more] adds a "continued" line at the bottom. */
    private fun PdfWriter.Page.notesBox(top: Float, lines: List<String>, more: Boolean) {
        val w = PdfWriter.A4_W - 2 * M
        val h = NOTE_PAD + NOTE_HEAD + (lines.size + if (more) 1 else 0) * NOTE_LH + NOTE_PAD - (NOTE_LH - NOTE_SIZE)
        rect(M, top, w, h, 0.965f)
        rect(M, top, 4f, h, 0.18f)
        strokeRect(M, top, w, h)
        text(M + NOTE_PAD, top + NOTE_PAD, "SITE NOTES", 10f, bold = true, grey = 0.35f)
        var y = top + NOTE_PAD + NOTE_HEAD
        for (l in lines) { text(M + NOTE_PAD, y, l, NOTE_SIZE); y += NOTE_LH }
        if (more) text(M + NOTE_PAD, y, "Continued on the next page…", 9f, grey = 0.45f)
    }

    /** Last page: the map, then a key of every photo's time and position. */
    private fun PdfWriter.Page.mapPage(numbered: List<Pair<Int, Photo>>, map: SiteMap.Result?) {
        val w = PdfWriter.A4_W - 2 * M
        text(M, TOP, "Photo locations", 15f, bold = true)
        var y = TOP + 24f
        if (map != null) {
            val h = w * map.jpeg.height / map.jpeg.width
            image(map.jpeg, M, y, w, h)
            y += h + 6f
            text(M, y, "Numbers match the photos in this report, joined in the order taken. Positions are from the phone's GPS (± accuracy). " +
                (if (!map.tilesOk) "Some map tiles couldn't be loaded. " else "") + "Map © OpenStreetMap contributors.", 7.5f, grey = 0.45f)
            y += 18f
        } else {
            text(M, y, "The map couldn't be drawn.", 10f, grey = 0.45f)
            y += 20f
        }
        // Key in two columns.
        val located = numbered.filter { it.second.hasLocation }
        val colW = (w - GAP) / 2
        val rowH = 11.5f
        val perCol = ((BOTTOM - y) / rowH).toInt().coerceAtLeast(1)
        val shown = located.take(perCol * 2)
        shown.forEachIndexed { i, (n, p) ->
            val x = M + (i / perCol) * (colW + GAP)
            val ry = y + (i % perCol) * rowH
            text(x, ry, "$n", 8.5f, bold = true)
            text(x + 22f, ry, "${time.format(Date(p.takenAt))}   ${location(p)}", 8.5f)
        }
        val notes = mutableListOf<String>()
        if (located.size > shown.size) notes += "Photos ${located.drop(shown.size).joinToString(", ") { it.first.toString() }} are on the map but not listed here."
        val missing = numbered.filterNot { it.second.hasLocation }.map { it.first }
        if (missing.isNotEmpty()) notes += "No location recorded for photo${if (missing.size == 1) "" else "s"} ${MapMath.label(missing)}."
        if (notes.isNotEmpty()) paragraph(M, minOf(BOTTOM - 8f, y + minOf(shown.size, perCol) * rowH + 6f), w, notes.joinToString(" "), 8.5f, grey = 0.45f, maxLines = 2)
    }

    private fun PdfWriter.Page.header(site: Site) {
        text(M, 34f, site.ref, 12f, bold = true)
        if (site.address.isNotBlank()) {
            val room = PdfWriter.A4_W - 2 * M - PdfWriter.textWidth(site.ref, 12f, true) - 24f
            val addr = PdfWriter.wrap(site.address.replace('\n', ' '), 10f, room).firstOrNull().orEmpty()
            textRight(PdfWriter.A4_W - M, 36f, addr, 10f, grey = 0.4f)
        }
        line(M, 56f, PdfWriter.A4_W - M, 56f)
    }

    private fun PdfWriter.Page.footer(site: Site, page: Int, total: Int, created: String) {
        line(M, 812f, PdfWriter.A4_W - M, 812f)
        text(M, 820f, "${site.ref} · Site visit photographs · $created", 8f, grey = 0.45f)
        textRight(PdfWriter.A4_W - M, 820f, "Page $page of $total", 8f, grey = 0.45f)
    }

    private fun PdfWriter.Page.cell(photo: Photo, jpeg: PdfWriter.Jpeg, n: Int, total: Int, x: Float, y: Float, w: Float, h: Float) {
        val boxH = h - CAPTION_H
        val scale = min(w / jpeg.width, boxH / jpeg.height)
        val iw = jpeg.width * scale
        val ih = jpeg.height * scale
        rect(x, y, w, boxH, 0.95f)
        image(jpeg, x + (w - iw) / 2, y + (boxH - ih) / 2, iw, ih)
        var ty = y + boxH + 7f
        text(x, ty, "Photo $n of $total · ${dayTime.format(Date(photo.takenAt))}", 9.5f, bold = true)
        ty += 13f
        location(photo)?.let { text(x, ty, it, 8.5f, grey = 0.45f); ty += 12f }
        if (photo.caption.isNotBlank()) paragraph(x, ty, w, photo.caption, 9.5f, maxLines = if (photo.hasLocation) 2 else 3)
    }

    /** Decodes a photo upright (EXIF orientation applied), scaled to [maxEdge], as JPEG. */
    fun prepare(file: File, maxEdge: Int): PdfWriter.Jpeg {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdge) sample *= 2
        val src = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: error("Couldn't read ${file.name}")
        val m = Matrix()
        val s = min(1f, maxEdge.toFloat() / max(src.width, src.height))
        m.postScale(s, s)
        when (ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
        }
        val bmp = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        val bytes = ByteArrayOutputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it); it.toByteArray() }
        val out = PdfWriter.Jpeg(bytes, bmp.width, bmp.height)
        if (bmp !== src) bmp.recycle()
        src.recycle()
        return out
    }
}
