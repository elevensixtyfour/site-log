package app.sitelog

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import java.text.SimpleDateFormat
import java.util.Locale

/** Follows GPS + network location while the camera is open, so each photo can be tagged with where it was taken. */
class LocationTracker(ctx: Context) : LocationListener {
    private val lm = ctx.getSystemService(LocationManager::class.java)
    var best by mutableStateOf<Location?>(null)
        private set

    @SuppressLint("MissingPermission")
    fun start() {
        runCatching {
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).forEach { p ->
                if (!lm.isProviderEnabled(p)) return@forEach
                lm.getLastKnownLocation(p)?.let(::onLocationChanged)
                lm.requestLocationUpdates(p, 2000L, 0f, this, Looper.getMainLooper())
            }
        }
    }

    fun stop() = runCatching { lm.removeUpdates(this) }

    /** The best fix from the last two minutes, if any. */
    fun current(): Location? = best?.takeIf { System.currentTimeMillis() - it.time < 120_000 }

    override fun onLocationChanged(l: Location) {
        val b = best
        if (b == null || l.accuracy <= b.accuracy || l.time - b.time > 15_000) best = l
    }

    // Old Android versions declare these without default bodies.
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}
    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
}

/** Copies photos picked from the gallery into the site, keeping their EXIF time and place where present. */
fun importPhotos(ctx: Context, ref: String, uris: List<Uri>): Int {
    var n = 0
    val exifDate = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.UK)
    for (uri in uris) {
        val file = Repo.newPhotoFile(ref)
        val ok = runCatching {
            ctx.contentResolver.openInputStream(uri)!!.use { input -> file.outputStream().use { input.copyTo(it) } }
        }.isSuccess
        if (!ok) { file.delete(); continue }
        val exif = runCatching { ExifInterface(file) }.getOrNull()
        val taken = exif?.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
            ?.let { runCatching { exifDate.parse(it)?.time }.getOrNull() }
            ?: System.currentTimeMillis()
        val ll = exif?.latLong
        Repo.addPhoto(ref, Photo(file.name, taken, lat = ll?.get(0), lon = ll?.get(1)))
        n++
    }
    return n
}

fun hasPermission(ctx: Context, p: String) =
    ContextCompat.checkSelfPermission(ctx, p) == android.content.pm.PackageManager.PERMISSION_GRANTED
