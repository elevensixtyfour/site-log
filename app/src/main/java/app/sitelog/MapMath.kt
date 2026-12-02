package app.sitelog

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.tan

/** Web Mercator maths for the photo location map (OpenStreetMap's 256 px tiles). Plain code, unit-tested. */
object MapMath {
    const val TILE = 256
    const val MAX_ZOOM = 18
    const val MIN_ZOOM = 3

    fun worldX(lon: Double, z: Int) = (lon + 180.0) / 360.0 * TILE * 2.0.pow(z)

    fun worldY(lat: Double, z: Int): Double {
        val r = Math.toRadians(lat.coerceIn(-85.05, 85.05))
        return (1.0 - ln(tan(r) + 1.0 / cos(r)) / PI) / 2.0 * TILE * 2.0.pow(z)
    }

    fun metresPerPixel(lat: Double, z: Int) = 156543.03392 * cos(Math.toRadians(lat)) / 2.0.pow(z)

    /** The closest zoom (≤ 18) at which all points fit in a [w]×[h] image with [pad] px clear at the edges. */
    fun pickZoom(points: List<Pair<Double, Double>>, w: Int, h: Int, pad: Int): Int {
        for (z in MAX_ZOOM downTo MIN_ZOOM) {
            val xs = points.map { worldX(it.second, z) }
            val ys = points.map { worldY(it.first, z) }
            if (xs.max() - xs.min() <= w - 2 * pad && ys.max() - ys.min() <= h - 2 * pad) return z
        }
        return MIN_ZOOM
    }

    /** Tiles (x, y) needed to cover an image whose top-left corner is at world pixel ([left], [top]). */
    fun tiles(left: Double, top: Double, w: Int, h: Int, z: Int): List<Pair<Int, Int>> {
        val n = 1 shl z
        val x0 = floor(left / TILE).toInt()
        val x1 = floor((left + w - 1) / TILE).toInt()
        val y0 = floor(top / TILE).toInt().coerceAtLeast(0)
        val y1 = floor((top + h - 1) / TILE).toInt().coerceAtMost(n - 1)
        return (y0..y1).flatMap { y -> (x0..x1).map { x -> x to y } }
    }

    data class Pin(val numbers: List<Int>, val x: Double, val y: Double)

    /** Photos taken from (nearly) the same spot share one marker so the numbers stay readable. */
    fun group(points: List<Triple<Int, Double, Double>>, minDist: Double): List<Pin> {
        val pins = mutableListOf<Pin>()
        for ((n, x, y) in points) {
            val i = pins.indexOfFirst { hypot(it.x - x, it.y - y) < minDist }
            if (i >= 0) pins[i] = pins[i].copy(numbers = pins[i].numbers + n) else pins += Pin(listOf(n), x, y)
        }
        return pins
    }

    /** [1,2,3,6,8,9] -> "1–3, 6, 8, 9": runs of three or more are shortened. */
    fun label(numbers: List<Int>): String {
        val sorted = numbers.distinct().sorted()
        val parts = mutableListOf<String>()
        var i = 0
        while (i < sorted.size) {
            var j = i
            while (j + 1 < sorted.size && sorted[j + 1] == sorted[j] + 1) j++
            parts += if (j - i >= 2) "${sorted[i]}–${sorted[j]}" else (i..j).joinToString(", ") { sorted[it].toString() }
            i = j + 1
        }
        return parts.joinToString(", ")
    }

    /** A round scale bar length (1, 2 or 5 × 10ⁿ metres) no longer than [maxPx]; returns metres and its pixel length. */
    fun scaleBar(metresPerPx: Double, maxPx: Int): Pair<Int, Double> {
        val maxM = metresPerPx * maxPx
        val base = 10.0.pow(floor(log10(maxM)))
        val m = listOf(5.0, 2.0, 1.0).map { it * base }.first { it <= maxM }
        return m.toInt().coerceAtLeast(1) to m / metresPerPx
    }

    fun scaleLabel(m: Int) = if (m >= 1000) "${m / 1000} km" else "$m m"
}
