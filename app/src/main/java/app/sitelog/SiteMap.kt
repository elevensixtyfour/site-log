package app.sitelog

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Draws the photo location map for the PDF: OpenStreetMap tiles with a numbered marker per photo (same numbers
 * as the PDF), joined in the order taken. Tiles are cached for a week. Without a connection the markers are
 * still drawn, on a blank background with a scale bar, so the page is never lost.
 * OSM's tile policy: identify the app, cache, keep usage light, show "© OpenStreetMap contributors".
 */
object SiteMap {
    const val W = 1200
    const val H = 900
    private const val PAD = 80
    private const val CACHE_MS = 7L * 24 * 60 * 60 * 1000
    private val UA = "SiteLog/${BuildConfig.VERSION_NAME} (Android; planning site visit photos)"
    private const val ACCENT = 0xFF2E6BE6.toInt()

    class Result(val jpeg: PdfWriter.Jpeg, val tilesOk: Boolean, val zoom: Int)

    /** [numbered]: photo number to photo, only those with a location. Null if there are none. */
    fun render(ctx: Context, numbered: List<Pair<Int, Photo>>): Result? {
        val located = numbered.filter { it.second.hasLocation }
        if (located.isEmpty()) return null
        val z = MapMath.pickZoom(located.map { it.second.lat!! to it.second.lon!! }, W, H, PAD)
        val xs = located.map { MapMath.worldX(it.second.lon!!, z) }
        val ys = located.map { MapMath.worldY(it.second.lat!!, z) }
        val left = (xs.min() + xs.max()) / 2 - W / 2.0
        val top = (ys.min() + ys.max()) / 2 - H / 2.0
        val midLat = located.map { it.second.lat!! }.average()

        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFFEDEDED.toInt())

        // Tiles.
        val tiles = MapMath.tiles(left, top, W, H, z)
        var ok = 0
        val n = 1 shl z
        for ((tx, ty) in tiles) {
            val tile = tile(ctx, z, ((tx % n) + n) % n, ty) ?: continue
            c.drawBitmap(tile, (tx * MapMath.TILE - left).toFloat(), (ty * MapMath.TILE - top).toFloat(), null)
            tile.recycle()
            ok++
        }
        val tilesOk = ok == tiles.size
        if (ok < tiles.size) Diag.log("PDF", "map: ${tiles.size - ok} of ${tiles.size} tiles unavailable (offline?)")
        if (ok == 0) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF888888.toInt(); textSize = 26f; textAlign = Paint.Align.CENTER }
            c.drawText("Map background unavailable (no connection when the PDF was made)", W / 2f, 44f, p)
        }

        val pts = located.map { (num, p) -> Triple(num, MapMath.worldX(p.lon!!, z) - left, MapMath.worldY(p.lat!!, z) - top) }
        val mpp = MapMath.metresPerPixel(midLat, z)

        // GPS accuracy, where it's bigger than a marker.
        val acc = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ACCENT; alpha = 34 }
        located.zip(pts).forEach { (lp, pt) ->
            val r = (lp.second.accuracy ?: 0f) / mpp
            if (r > 22) c.drawCircle(pt.second.toFloat(), pt.third.toFloat(), r.toFloat().coerceAtMost(W.toFloat()), acc)
        }

        // Route in the order taken.
        if (pts.size > 1) {
            val path = Path().apply {
                moveTo(pts[0].second.toFloat(), pts[0].third.toFloat())
                pts.drop(1).forEach { lineTo(it.second.toFloat(), it.third.toFloat()) }
            }
            c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 4f; color = ACCENT; alpha = 170
                pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f)
            })
        }

        // Numbered markers.
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 26f; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ACCENT }
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 4f }
        val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55000000 }
        for (pin in MapMath.group(pts, 40.0)) {
            val label = MapMath.label(pin.numbers)
            val w = maxOf(44f, text.measureText(label) + 26f)
            val r = RectF(pin.x.toFloat() - w / 2, pin.y.toFloat() - 22f, pin.x.toFloat() + w / 2, pin.y.toFloat() + 22f)
            c.drawRoundRect(RectF(r.left + 2, r.top + 3, r.right + 2, r.bottom + 3), 22f, 22f, shade)
            c.drawRoundRect(r, 22f, 22f, fill)
            c.drawRoundRect(r, 22f, 22f, ring)
            c.drawText(label, r.centerX(), r.centerY() + 9f, text)
        }

        // Scale bar (bottom left) and attribution (bottom right, required by OSM).
        val (metres, px) = MapMath.scaleBar(mpp, 240)
        val back = Paint().apply { color = 0xD9FFFFFF.toInt() }
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF222222.toInt(); textSize = 22f; strokeWidth = 4f }
        c.drawRect(12f, H - 58f, 28f + px.toFloat() + 16f, H - 12f, back)
        c.drawLine(28f, H - 24f, 28f + px.toFloat(), H - 24f, ink)
        c.drawLine(28f, H - 34f, 28f, H - 18f, ink)
        c.drawLine(28f + px.toFloat(), H - 34f, 28f + px.toFloat(), H - 18f, ink)
        c.drawText(MapMath.scaleLabel(metres), 28f, H - 36f, ink)
        val attrib = "© OpenStreetMap contributors"
        val aw = ink.measureText(attrib)
        c.drawRect(W - aw - 24f, H - 40f, W.toFloat(), H.toFloat(), back)
        c.drawText(attrib, W - aw - 12f, H - 13f, ink)
        // North is always up on these maps.
        c.drawRect(W - 58f, 12f, W - 12f, 70f, back)
        ink.textAlign = Paint.Align.CENTER; ink.typeface = Typeface.DEFAULT_BOLD
        c.drawText("N", W - 35f, 40f, ink)
        c.drawText("↑", W - 35f, 64f, ink)

        val bytes = ByteArrayOutputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it); it.toByteArray() }
        bmp.recycle()
        Diag.log("PDF", "map: ${located.size} located photos, zoom $z, ${tiles.size} tiles ($ok loaded)")
        return Result(PdfWriter.Jpeg(bytes, W, H), tilesOk, z)
    }

    private fun tile(ctx: Context, z: Int, x: Int, y: Int): Bitmap? {
        val f = File(ctx.cacheDir, "tiles/$z/$x/$y.png")
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < CACHE_MS) {
            BitmapFactory.decodeFile(f.path)?.let { return it }
        }
        val fresh = runCatching {
            val conn = URL("https://tile.openstreetmap.org/$z/$x/$y.png").openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 8_000
                conn.readTimeout = 10_000
                conn.setRequestProperty("User-Agent", UA)
                if (conn.responseCode != 200) error("tile HTTP ${conn.responseCode}")
                val data = conn.inputStream.use { it.readBytes() }
                f.parentFile?.mkdirs()
                f.writeBytes(data)
                BitmapFactory.decodeByteArray(data, 0, data.size)
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
        // Offline: an old cached tile is better than none.
        return fresh ?: if (f.exists()) BitmapFactory.decodeFile(f.path) else null
    }
}
