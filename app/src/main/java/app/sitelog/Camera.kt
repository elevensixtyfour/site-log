package app.sitelog

import android.widget.Toast
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExposureState
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class Flash(val mode: Int, val label: String) {
    Off(ImageCapture.FLASH_MODE_OFF, "FLASH OFF"),
    Auto(ImageCapture.FLASH_MODE_AUTO, "FLASH AUTO"),
    On(ImageCapture.FLASH_MODE_ON, "FLASH ON"),
}

/** Text drawn over the picture gets a soft shadow instead of a dark band. */
private val shadow = Shadow(Color.Black.copy(alpha = 0.8f), Offset(0f, 1f), 6f)

@Composable
private fun overlayStyle(base: TextStyle) = base.copy(shadow = shadow)

/**
 * Full-screen camera for one site: every shot is saved straight into that site's photos.
 * Controls sit in the black margins beside the 4:3 picture (left and right in landscape, above and below in
 * portrait) so nothing covers it. The shutter is always on the right. Tap to focus, pinch to zoom,
 * lens buttons, exposure compensation, grid.
 */
@Composable
fun CameraScreen(ref: String, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val sites by Repo.sites.collectAsState()
    val site = sites.firstOrNull { it.ref == ref }
    val useLocation by Store.location.collectAsState()
    val grid by Store.grid.collectAsState()
    val hasLocationPermission = remember { hasPermission(ctx, android.Manifest.permission.ACCESS_FINE_LOCATION) || hasPermission(ctx, android.Manifest.permission.ACCESS_COARSE_LOCATION) }
    var flash by remember { mutableStateOf(Flash.Off) }
    var busy by remember { mutableIntStateOf(0) }
    val blink = remember { Animatable(0f) }

    var lenses by remember { mutableStateOf<List<LensOption>>(emptyList()) }
    var cameraId by remember { mutableStateOf<String?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var exposure by remember { mutableStateOf<ExposureState?>(null) }
    var evIndex by remember { mutableIntStateOf(0) }
    var focusAt by remember { mutableStateOf<Offset?>(null) }
    var lastTap by remember { mutableStateOf<Offset?>(null) }
    var focusState by remember { mutableIntStateOf(CameraController.TAP_TO_FOCUS_NOT_STARTED) }

    val controller = remember {
        LifecycleCameraController(ctx).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            imageCaptureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
            imageCaptureFlashMode = ImageCapture.FLASH_MODE_OFF
        }
    }
    DisposableEffect(owner) {
        controller.bindToLifecycle(owner)
        controller.zoomState.observe(owner) { zoom = it.zoomRatio }
        controller.tapToFocusState.observe(owner) { s ->
            focusState = s
            if (s == CameraController.TAP_TO_FOCUS_STARTED) focusAt = lastTap
        }
        // Once CameraX is up: find the lenses and the exposure range.
        controller.initializationFuture.addListener({
            runCatching {
                val provider = ProcessCameraProvider.getInstance(ctx).get()
                val backs = provider.availableCameraInfos.filter { it.lensFacing == CameraSelector.LENS_FACING_BACK }
                val main = CameraSelector.DEFAULT_BACK_CAMERA.filter(backs).firstOrNull()
                if (main != null) {
                    cameraId = Lenses.id(main)
                    lenses = Lenses.discover(ctx, backs, main)
                }
                exposure = controller.cameraInfo?.exposureState
                Diag.log("CAM", "opened for $ref · back cameras ${backs.map { Lenses.id(it) }} main=$cameraId · " +
                    "zoom ${main?.zoomState?.value?.minZoomRatio}–${main?.zoomState?.value?.maxZoomRatio} · " +
                    "lenses ${lenses.joinToString { "${it.label}=cam${it.cameraId}@${it.zoom}" }} · " +
                    "EV ${exposure?.exposureCompensationRange} step ${exposure?.exposureCompensationStep}")
                Diag.log("CAM", Lenses.describe(ctx, backs))
            }.onFailure { Diag.error("CAM", "camera setup failed", it) }
        }, ContextCompat.getMainExecutor(ctx))
        onDispose { controller.unbind() }
    }
    // The focus ring fades after a moment.
    LaunchedEffect(focusAt, focusState) {
        if (focusAt != null && focusState != CameraController.TAP_TO_FOCUS_STARTED) { delay(900); focusAt = null }
    }
    val tracker = remember { LocationTracker(ctx) }
    DisposableEffect(useLocation, hasLocationPermission) {
        if (useLocation && hasLocationPermission) tracker.start()
        onDispose { tracker.stop() }
    }

    fun selectLens(lens: LensOption) {
        Diag.log("CAM", "lens ${lens.label} (camera ${lens.cameraId}, zoom ${lens.zoom})")
        if (lens.cameraId != cameraId) {
            controller.cameraSelector = Lenses.selector(lens.cameraId)
            cameraId = lens.cameraId
            evIndex = 0
            exposure = controller.cameraInfo?.exposureState
        }
        controller.setZoomRatio(lens.zoom)
    }

    fun setEv(index: Int) {
        val range = exposure?.exposureCompensationRange ?: return
        evIndex = index.coerceIn(range.lower, range.upper)
        controller.cameraControl?.setExposureCompensationIndex(evIndex)
    }

    fun shoot() {
        // A tap before the camera has finished starting makes CameraX throw "Camera not initialized".
        if (!controller.isImageCaptureEnabled || controller.cameraInfo == null) {
            Toast.makeText(ctx, "The camera is still starting. Try again in a moment.", Toast.LENGTH_SHORT).show()
            return
        }
        val file = Repo.newPhotoFile(ref)
        val loc = if (useLocation) tracker.current() else null
        val meta = ImageCapture.Metadata().apply { location = loc }
        val options = ImageCapture.OutputFileOptions.Builder(file).setMetadata(meta).build()
        busy++
        scope.launch { blink.snapTo(0.8f); blink.animateTo(0f, tween(250)) }
        try { controller.takePicture(options, ContextCompat.getMainExecutor(ctx), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                busy--
                Diag.log("PHOTO", "$ref saved ${file.name} (${file.length() / 1024} KB, zoom ${"%.2f".format(zoom)}, EV index $evIndex, ${if (loc != null) "location ±${loc.accuracy.toInt()} m" else "no location"})")
                Repo.addPhoto(ref, Photo(file.name, System.currentTimeMillis(), lat = loc?.latitude, lon = loc?.longitude, accuracy = loc?.takeIf { it.hasAccuracy() }?.accuracy))
            }
            override fun onError(e: ImageCaptureException) {
                busy--
                Diag.error("PHOTO", "$ref capture failed (code ${e.imageCaptureError})", e)
                file.delete()
                Toast.makeText(ctx, "Couldn't take the photo: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }) } catch (e: IllegalStateException) {
            busy--
            file.delete()
            Diag.error("PHOTO", "$ref camera not ready", e)
            Toast.makeText(ctx, "The camera is still starting. Try again in a moment.", Toast.LENGTH_SHORT).show()
        }
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color.Black)
            // Watch taps (without taking them from the preview) so the focus ring can be drawn where you tapped.
            .pointerInput(Unit) {
                awaitEachGesture {
                    lastTap = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position
                }
            },
    ) {
        val landscape = maxWidth > maxHeight
        // Where the 4:3 picture sits (FIT_CENTER), so controls can go in the margins and the grid on the picture.
        val picW: Dp
        val picH: Dp
        if (landscape) { picH = maxHeight; picW = min(maxWidth.value, maxHeight.value * 4f / 3f).dp }
        else { picW = maxWidth; picH = min(maxHeight.value, maxWidth.value * 4f / 3f).dp }
        val picX = (maxWidth - picW) / 2
        val picY = (maxHeight - picH) / 2

        AndroidView(
            factory = { c ->
                PreviewView(c).apply {
                    scaleType = PreviewView.ScaleType.FIT_CENTER
                    this.controller = controller
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (grid) {
            Canvas(Modifier.offset(picX, picY).size(picW, picH)) {
                val c = Color.White.copy(alpha = 0.45f)
                for (i in 1..2) {
                    drawLine(c, Offset(size.width * i / 3, 0f), Offset(size.width * i / 3, size.height), 1.5f)
                    drawLine(c, Offset(0f, size.height * i / 3), Offset(size.width, size.height * i / 3), 1.5f)
                }
            }
        }
        focusAt?.let { p ->
            val ringColor = when (focusState) {
                CameraController.TAP_TO_FOCUS_FOCUSED -> Ink.Accent
                CameraController.TAP_TO_FOCUS_NOT_FOCUSED, CameraController.TAP_TO_FOCUS_FAILED -> Color.White.copy(alpha = 0.5f)
                else -> Color.White
            }
            Canvas(Modifier.fillMaxSize()) { drawCircle(ringColor, 36.dp.toPx(), p, style = Stroke(2.dp.toPx())) }
        }
        Box(Modifier.fillMaxSize().alpha(blink.value).background(Color.Black))

        val info: @Composable () -> Unit = { SiteInfo(ref, site?.address, useLocation, hasLocationPermission, tracker, compact = landscape) }
        val settings: @Composable (vertical: Boolean) -> Unit = { vertical ->
            CameraSettings(
                vertical, flash.label,
                onFlash = { flash = Flash.entries[(flash.ordinal + 1) % Flash.entries.size]; controller.imageCaptureFlashMode = flash.mode },
                exposure = exposure, evIndex = evIndex, onEv = ::setEv,
                grid = grid, onGrid = { Store.setGrid(!grid) },
            )
        }
        val lensRow: @Composable () -> Unit = { LensButtons(lenses, cameraId, zoom, ::selectLens) }
        val rail: @Composable (Modifier) -> Unit = { m ->
            ShutterRail(m, site?.photos?.lastOrNull()?.let { File(Repo.dir(ref), it.file) }, site?.photos?.size ?: 0, busy > 0, ::shoot, onDone)
        }

        if (landscape) {
            val side = max(picX.value, 0f).dp
            // The camera cutout can sit in the left margin: keep at least 136dp clear of it (overlapping the picture
            // a little on very narrow screens rather than clipping the controls).
            val density = LocalDensity.current
            val leftInset = with(density) { WindowInsets.safeDrawing.getLeft(this, LayoutDirection.Ltr).toDp() }
            Column(
                Modifier.align(Alignment.TopStart).fillMaxHeight().width(max(side.value, leftInset.value + 136f).dp)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))
                    .padding(start = leftInset + 10.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            ) {
                info()
                Spacer(Modifier.weight(1f))
                settings(true)
            }
            // Right margin: shutter.
            Box(
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().widthIn(min = 112.dp).width(side)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End + WindowInsetsSides.Vertical)),
                contentAlignment = Alignment.Center,
            ) { rail(Modifier) }
            // Lens buttons along the bottom edge of the picture.
            Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 10.dp)) { lensRow() }
        } else {
            // Top margin: which site, location, settings.
            Column(Modifier.align(Alignment.TopStart).fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                info()
                Spacer(Modifier.height(10.dp))
                settings(false)
            }
            // Shutter on the right, a little below the middle (right thumb).
            rail(Modifier.align(Alignment.CenterEnd).offset(y = 48.dp).padding(end = 12.dp))
            // Bottom margin: lens buttons.
            Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = max(8f, (picY.value - 56f) / 2f).dp)) { lensRow() }
        }
    }
}

@Composable
private fun SiteInfo(ref: String, address: String?, useLocation: Boolean, hasPermission: Boolean, tracker: LocationTracker, compact: Boolean) {
    Column {
        // In landscape the margin is narrow: the reference goes in the smaller mono face on one line.
        Text(
            ref, color = Color.White, maxLines = 1, softWrap = false,
            style = overlayStyle(if (compact) MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp, letterSpacing = 0.sp) else MaterialTheme.typography.titleLarge),
        )
        if (!address.isNullOrBlank()) {
            Text(address, color = Color.White.copy(alpha = 0.8f), style = overlayStyle(MaterialTheme.typography.bodySmall), maxLines = 2)
        }
        val fix = tracker.best
        val gps = when {
            !useLocation -> "LOCATION OFF"
            !hasPermission -> "NO LOCATION PERMISSION"
            fix == null -> "FINDING LOCATION…"
            else -> "LOCATION ±${fix.accuracy.toInt()} M"
        }
        Text(
            gps, color = if (fix != null || !useLocation) Color.White.copy(alpha = 0.7f) else Color(0xFFFFC94D),
            style = overlayStyle(MaterialTheme.typography.labelSmall), modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** Flash, exposure (−/+ in third-stops, tap the value to reset) and grid. Stacked in landscape, one row in portrait. */
@Composable
private fun CameraSettings(
    vertical: Boolean,
    flashLabel: String,
    onFlash: () -> Unit,
    exposure: ExposureState?,
    evIndex: Int,
    onEv: (Int) -> Unit,
    grid: Boolean,
    onGrid: () -> Unit,
) {
    val ev: @Composable () -> Unit = {
        if (exposure != null && exposure.isExposureCompensationSupported) {
            val step = exposure.exposureCompensationStep.toFloat()
            val perThird = max(1, ((1f / 3f) / step).roundToInt())
            val value = evIndex * step
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundChip("−") { onEv(evIndex - perThird) }
                Text(
                    if (abs(value) < 0.05f) "EV 0" else String.format(Locale.UK, "%+.1f", value),
                    color = if (evIndex == 0) Color.White else Ink.Accent,
                    style = overlayStyle(MaterialTheme.typography.labelMedium),
                    modifier = Modifier.widthIn(min = 46.dp).clip(RoundedCornerShape(12.dp)).clickable { onEv(0) }.padding(horizontal = 4.dp, vertical = 6.dp),
                    textAlign = TextAlign.Center,
                )
                RoundChip("+") { onEv(evIndex + perThird) }
            }
        }
    }
    if (vertical) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Chip(flashLabel, onClick = onFlash)
            ev()
            Chip(if (grid) "GRID ON" else "GRID OFF", active = grid, onClick = onGrid)
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Chip(flashLabel, onClick = onFlash)
            ev()
            Chip("GRID", active = grid, onClick = onGrid)
        }
    }
}

/** 0.6× / 1× / 3× … The selected one shows the actual zoom while pinching. */
@Composable
private fun LensButtons(lenses: List<LensOption>, cameraId: String?, zoom: Float, onSelect: (LensOption) -> Unit) {
    if (lenses.size < 2) return
    val onCamera = lenses.filter { it.cameraId == cameraId }
    val selected = onCamera.lastOrNull { zoom >= it.zoom * 0.97f } ?: onCamera.firstOrNull()
    Row(
        Modifier.clip(RoundedCornerShape(24.dp)).background(Color.Black.copy(alpha = 0.45f)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (lens in lenses) {
            val isSel = lens == selected
            val text = if (isSel && lens.cameraId == cameraId && abs(zoom - lens.zoom) > 0.05f) Lenses.label(zoom * lens.ratio / lens.zoom) else lens.label
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(if (isSel) Color.White.copy(alpha = 0.92f) else Color.Transparent)
                    .clickable { onSelect(lens) },
                contentAlignment = Alignment.Center,
            ) {
                Text(text, color = if (isSel) Color.Black else Color.White, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun ShutterRail(modifier: Modifier, last: File?, count: Int, saving: Boolean, onShoot: () -> Unit, onDone: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(48.dp)).background(Color.Black.copy(alpha = 0.35f)).padding(horizontal = 10.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
            if (last != null) {
                AsyncImage(
                    model = last, contentDescription = "Last photo", contentScale = ContentScale.Crop,
                    modifier = Modifier.size(50.dp).clip(RoundedCornerShape(10.dp)).border(1.5.dp, Color.White, RoundedCornerShape(10.dp)).clickable(onClick = onDone),
                )
                Text(
                    "$count", color = Color.White, style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.align(Alignment.TopEnd).clip(CircleShape).background(Ink.Accent).padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
        }
        Box(
            Modifier.size(76.dp).clip(CircleShape).border(4.dp, Color.White, CircleShape).padding(7.dp)
                .clip(CircleShape).background(Color.White).clickable(onClick = onShoot),
        )
        Chip(if (saving) "SAVING" else "DONE", onClick = { if (!saving) onDone() })
    }
}

@Composable
private fun Chip(text: String, active: Boolean = false, onClick: () -> Unit) {
    Text(
        text, color = if (active) Color.Black else Color.White, style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.clip(RoundedCornerShape(16.dp))
            .background(if (active) Color.White else Color.Black.copy(alpha = 0.3f))
            .border(1.dp, Color.White, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

@Composable
private fun RoundChip(text: String, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.3f)).border(1.dp, Color.White, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Color.White, style = MaterialTheme.typography.labelLarge) }
}
