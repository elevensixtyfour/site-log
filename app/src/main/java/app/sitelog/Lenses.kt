package app.sitelog

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** One lens button: which camera to open and what zoom to set on it. [ratio] is relative to the main 1× lens. */
data class LensOption(val label: String, val cameraId: String, val zoom: Float, val ratio: Float)

object Lenses {
    fun label(r: Float): String = when {
        r < 0.995f -> String.format(Locale.UK, "%.1f×", r)
        abs(r - r.roundToInt()) < 0.05f -> "${r.roundToInt()}×"
        else -> String.format(Locale.UK, "%.1f×", r)
    }

    /**
     * Works out the lens buttons. Phones offer extra lenses in two ways, and both are covered:
     *  - one "logical" main camera that switches lens by zoom (ultra-wide below 1×, telephoto at its ratio):
     *    [mainMinZoom] below 1 and [physicalRatios] (the lenses inside it);
     *  - extra back cameras opened on their own: [separate] (camera id to ratio).
     */
    fun options(
        mainId: String,
        mainMinZoom: Float,
        mainMaxZoom: Float,
        physicalRatios: List<Float>,
        separate: List<Pair<String, Float>>,
    ): List<LensOption> {
        val out = mutableListOf<LensOption>()
        fun covered(r: Float) = out.any { abs(it.ratio - r) / r < 0.15f }

        if (mainMinZoom < 0.95f) out += LensOption(label(mainMinZoom), mainId, mainMinZoom, mainMinZoom)
        out += LensOption("1×", mainId, 1f, 1f)
        for (r in physicalRatios.filter { it > 1.2f && it <= mainMaxZoom * 1.01f }.sorted()) {
            if (!covered(r)) out += LensOption(label(r), mainId, r, r)
        }
        for ((id, r) in separate.sortedBy { it.second }) {
            if (id != mainId && !covered(r)) out += LensOption(label(r), id, 1f, r)
        }
        if (out.none { it.ratio > 1.2f } && mainMaxZoom >= 2f) out += LensOption("2×", mainId, 2f, 2f)
        return out.sortedBy { it.ratio }
    }

    /** Focal length over sensor diagonal: comparing two of these gives their zoom ratio. */
    private fun eqFocal(ch: CameraCharacteristics): Float? {
        val f = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: return null
        val s = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE) ?: return null
        val d = hypot(s.width, s.height)
        return if (f > 0 && d > 0) f / d else null
    }

    @OptIn(ExperimentalCamera2Interop::class)
    fun id(info: CameraInfo): String = Camera2CameraInfo.from(info).cameraId

    @OptIn(ExperimentalCamera2Interop::class)
    fun selector(cameraId: String): CameraSelector =
        CameraSelector.Builder().addCameraFilter { infos -> infos.filter { id(it) == cameraId } }.build()

    /** Every back camera and the lenses inside it, for the log (to sort out lens problems on a given phone). */
    fun describe(ctx: Context, backCameras: List<CameraInfo>): String = runCatching {
        val cm = ctx.getSystemService(CameraManager::class.java)
        backCameras.joinToString("; ", prefix = "camera details: ") { info ->
            val cid = id(info)
            val ch = cm.getCameraCharacteristics(cid)
            fun desc(c: CameraCharacteristics) = "f=${c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.joinToString("/")}mm " +
                "sensor=${c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)}"
            val phys = if (Build.VERSION.SDK_INT >= 28) ch.physicalCameraIds.joinToString(", ") { p ->
                "$p ${runCatching { desc(cm.getCameraCharacteristics(p)) }.getOrDefault("?")}"
            } else ""
            "cam$cid ${desc(ch)}" + if (phys.isNotEmpty()) " physical[$phys]" else ""
        }
    }.getOrElse { "camera details unavailable: ${it.message}" }

    /** Lens buttons for this phone, from the cameras CameraX can open. Falls back to just 1× on any trouble. */
    fun discover(ctx: Context, backCameras: List<CameraInfo>, main: CameraInfo): List<LensOption> {
        val mainId = id(main)
        return runCatching {
            val cm = ctx.getSystemService(CameraManager::class.java)
            val mainCh = cm.getCameraCharacteristics(mainId)
            val mainEq = eqFocal(mainCh) ?: return@runCatching listOf(LensOption("1×", mainId, 1f, 1f))
            val physical = if (Build.VERSION.SDK_INT >= 28) {
                mainCh.physicalCameraIds.mapNotNull { pid -> runCatching { eqFocal(cm.getCameraCharacteristics(pid)) }.getOrNull()?.div(mainEq) }
            } else emptyList()
            val separate = backCameras.filter { id(it) != mainId }.mapNotNull { info ->
                val eq = runCatching { eqFocal(cm.getCameraCharacteristics(id(info))) }.getOrNull() ?: return@mapNotNull null
                id(info) to eq / mainEq
            }
            val zoom = main.zoomState.value
            options(mainId, zoom?.minZoomRatio ?: 1f, zoom?.maxZoomRatio ?: 1f, physical, separate)
        }.getOrElse { listOf(LensOption("1×", mainId, 1f, 1f)) }
    }
}
