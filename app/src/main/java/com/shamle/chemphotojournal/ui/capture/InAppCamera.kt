package com.shamle.chemphotojournal.ui.capture

import android.annotation.SuppressLint
import android.content.ContentValues
import android.net.Uri
import android.view.MotionEvent
import androidx.activity.compose.BackHandler
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.TorchState
import androidx.camera.core.ZoomState
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Exposure
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.shamle.chemphotojournal.core.camera.ZoomSteps
import com.shamle.chemphotojournal.ui.components.PhotoThumb
import com.shamle.chemphotojournal.ui.theme.CodeTextStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class FlashSetting(val mode: Int, val label: String) {
    OFF(ImageCapture.FLASH_MODE_OFF, "Flash off"),
    AUTO(ImageCapture.FLASH_MODE_AUTO, "Flash auto"),
    ON(ImageCapture.FLASH_MODE_ON, "Flash on");

    fun next(): FlashSetting = entries[(ordinal + 1) % entries.size]
}

/**
 * In-app CameraX capture (optional mode). Full-resolution JPEGs (CAPTURE_MODE_MAXIMIZE_QUALITY) are
 * written straight into the album through MediaStore; the caller then records them with the
 * session snapshot exactly like the system-camera path. Only standard CameraX controls are shown —
 * no imitation of the phone maker's own camera features.
 */
@SuppressLint("ClickableViewAccessibility")
@Composable
fun InAppCamera(
    code: String,
    count: Int,
    lastUri: String?,
    collection: Uri,
    nextFileName: suspend () -> String,
    imageValues: (String) -> ContentValues,
    onSaved: (uri: Uri, displayName: String) -> Unit,
    onFailed: (String) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val controller = remember {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            imageCaptureMode = ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
            isPinchToZoomEnabled = true
            isTapToFocusEnabled = true
        }
    }

    var zoom by remember { mutableStateOf<ZoomState?>(null) }
    var torchOn by remember { mutableStateOf(false) }
    var focusState by remember { mutableIntStateOf(CameraController.TAP_TO_FOCUS_NOT_STARTED) }
    var lastTouch by remember { mutableStateOf(Offset.Zero) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var flash by remember { mutableStateOf(FlashSetting.OFF) }
    var useFront by remember { mutableStateOf(false) }
    var canFlip by remember { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(false) }
    var evSupported by remember { mutableStateOf(false) }
    var evRange by remember { mutableStateOf(0..0) }
    var evIndex by remember { mutableIntStateOf(0) }
    var evStep by remember { mutableFloatStateOf(0f) }
    var showExposure by remember { mutableStateOf(false) }
    var inFlight by remember { mutableIntStateOf(0) }
    val shutterFlash = remember { Animatable(0f) }

    DisposableEffect(lifecycleOwner) {
        controller.bindToLifecycle(lifecycleOwner)
        val zoomObserver = Observer<ZoomState> { zoom = it }
        val torchObserver = Observer<Int> { torchOn = it == TorchState.ON }
        val focusObserver = Observer<Int> { state ->
            focusState = state
            if (state == CameraController.TAP_TO_FOCUS_STARTED) focusPoint = lastTouch
        }
        controller.zoomState.observe(lifecycleOwner, zoomObserver)
        controller.torchState.observe(lifecycleOwner, torchObserver)
        controller.tapToFocusState.observe(lifecycleOwner, focusObserver)
        onDispose {
            controller.zoomState.removeObserver(zoomObserver)
            controller.torchState.removeObserver(torchObserver)
            controller.tapToFocusState.removeObserver(focusObserver)
            controller.unbind()
        }
    }

    // Keep the screen awake while the viewfinder is open (hands are often busy in the lab).
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    // Camera capabilities are known once the camera reports its first zoom state.
    LaunchedEffect(zoom != null, useFront) {
        if (zoom == null) return@LaunchedEffect
        val info = controller.cameraInfo ?: return@LaunchedEffect
        hasFlash = info.hasFlashUnit()
        canFlip = runCatching {
            controller.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) && controller.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
        }.getOrDefault(false)
        val exposure = info.exposureState
        evSupported = exposure.isExposureCompensationSupported
        evRange = exposure.exposureCompensationRange.lower..exposure.exposureCompensationRange.upper
        evIndex = exposure.exposureCompensationIndex
        evStep = exposure.exposureCompensationStep.toFloat()
    }

    LaunchedEffect(focusState) {
        if (focusState == CameraController.TAP_TO_FOCUS_FOCUSED || focusState == CameraController.TAP_TO_FOCUS_NOT_FOCUSED ||
            focusState == CameraController.TAP_TO_FOCUS_FAILED
        ) {
            delay(900)
            focusPoint = null
        }
    }

    BackHandler(onBack = onClose)

    val takePhoto: () -> Unit = {
        scope.launch {
            val name = nextFileName()
            val options = ImageCapture.OutputFileOptions.Builder(context.contentResolver, collection, imageValues(name)).build()
            inFlight++
            launch {
                shutterFlash.snapTo(0.85f)
                shutterFlash.animateTo(0f, tween(220))
            }
            controller.takePicture(
                options, ContextCompat.getMainExecutor(context),
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        inFlight--
                        val uri = outputFileResults.savedUri
                        if (uri != null) onSaved(uri, name) else onFailed("The camera saved no image")
                    }

                    override fun onError(exception: ImageCaptureException) {
                        inFlight--
                        onFailed("Capture failed: ${exception.message ?: "camera error"}")
                    }
                },
            )
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FIT_CENTER
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    this.controller = controller
                    setOnTouchListener { _, event ->
                        if (event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_UP) {
                            lastTouch = Offset(event.x, event.y)
                        }
                        false
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Tap-to-focus indicator.
        focusPoint?.let { p ->
            val ringPx = with(density) { 72.dp.toPx() }
            val color = when (focusState) {
                CameraController.TAP_TO_FOCUS_FOCUSED -> MaterialTheme.colorScheme.tertiary
                CameraController.TAP_TO_FOCUS_NOT_FOCUSED, CameraController.TAP_TO_FOCUS_FAILED -> Color.White.copy(alpha = 0.5f)
                else -> Color.White
            }
            Box(
                Modifier.offset { IntOffset((p.x - ringPx / 2).roundToInt(), (p.y - ringPx / 2).roundToInt()) }
                    .size(72.dp).border(2.dp, color, CircleShape),
            )
        }

        // Shutter feedback.
        Box(Modifier.fillMaxSize().alpha(shutterFlash.value).background(Color.White))

        // Top controls.
        Row(
            Modifier.fillMaxWidth().systemBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassIconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Back to session", tint = Color.White) }
            Spacer(Modifier.width(8.dp))
            Surface(shape = RoundedCornerShape(10.dp), color = Color.Black.copy(alpha = 0.45f), contentColor = Color.White) {
                Text(
                    code.ifBlank { "No code" }, style = CodeTextStyle.copy(fontSize = MaterialTheme.typography.labelLarge.fontSize),
                    maxLines = 1, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            if (hasFlash) {
                GlassIconButton(onClick = {
                    flash = flash.next()
                    controller.imageCaptureFlashMode = flash.mode
                }) {
                    Icon(
                        when (flash) { FlashSetting.OFF -> Icons.Filled.FlashOff; FlashSetting.AUTO -> Icons.Filled.FlashAuto; FlashSetting.ON -> Icons.Filled.FlashOn },
                        flash.label, tint = if (flash == FlashSetting.OFF) Color.White else MaterialTheme.colorScheme.tertiary,
                    )
                }
                GlassIconButton(onClick = { controller.enableTorch(!torchOn) }) {
                    Icon(
                        if (torchOn) Icons.Filled.FlashlightOn else Icons.Filled.FlashlightOff,
                        if (torchOn) "Torch on" else "Torch off",
                        tint = if (torchOn) MaterialTheme.colorScheme.tertiary else Color.White,
                    )
                }
            }
            if (evSupported) {
                GlassIconButton(onClick = { showExposure = !showExposure }) {
                    Icon(Icons.Filled.Exposure, "Exposure", tint = if (showExposure || evIndex != 0) MaterialTheme.colorScheme.tertiary else Color.White)
                }
            }
        }

        // Bottom controls.
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.35f))
                .systemBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AnimatedVisibility(visible = showExposure && evSupported, enter = fadeIn(), exit = fadeOut()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("EV", color = Color.White, style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = evIndex.toFloat(),
                        onValueChange = { v ->
                            val i = v.roundToInt().coerceIn(evRange)
                            if (i != evIndex) {
                                evIndex = i
                                controller.cameraControl?.setExposureCompensationIndex(i)
                            }
                        },
                        valueRange = evRange.first.toFloat()..evRange.last.toFloat(),
                        modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                        colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.tertiary, activeTrackColor = MaterialTheme.colorScheme.tertiary),
                    )
                    Text(
                        String.format(java.util.Locale.US, "%+.1f", evIndex * evStep),
                        color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(44.dp),
                    )
                }
            }

            zoom?.let { z ->
                val steps = ZoomSteps.forRange(z.minZoomRatio, z.maxZoomRatio)
                if (steps.size > 1) {
                    val current = ZoomSteps.selected(steps, z.zoomRatio)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        for (s in steps) {
                            val selected = s == current
                            Box(
                                Modifier.size(if (selected) 46.dp else 40.dp).clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.55f))
                                    .clickable { controller.setZoomRatio(s) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    ZoomSteps.label(s),
                                    color = if (selected) MaterialTheme.colorScheme.tertiary else Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                )
                            }
                        }
                        if (current == null) {
                            Text(ZoomSteps.label(z.zoomRatio), color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                if (z.maxZoomRatio > z.minZoomRatio) {
                    Slider(
                        value = z.linearZoom, onValueChange = { controller.setLinearZoom(it) },
                        modifier = Modifier.fillMaxWidth(0.8f),
                        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.3f)),
                    )
                }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                // Last photo + running count.
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    Box(Modifier.size(60.dp)) {
                        Box(Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).border(2.dp, Color.White.copy(alpha = 0.8f), RoundedCornerShape(14.dp))) {
                            if (lastUri != null) PhotoThumb(lastUri, Modifier.fillMaxSize())
                            else Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.12f)))
                        }
                        if (count > 0) Surface(
                            Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp), shape = CircleShape,
                            color = MaterialTheme.colorScheme.tertiary, contentColor = MaterialTheme.colorScheme.onTertiary,
                        ) {
                            Text("$count", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp))
                        }
                    }
                }
                // Shutter.
                Box(
                    Modifier.size(84.dp).clip(CircleShape).border(4.dp, Color.White, CircleShape).padding(7.dp)
                        .clip(CircleShape).background(MaterialTheme.colorScheme.tertiary)
                        .clickable(enabled = zoom != null, onClick = takePhoto),
                    contentAlignment = Alignment.Center,
                ) {
                    if (inFlight > 0) CircularProgressIndicator(color = MaterialTheme.colorScheme.onTertiary, strokeWidth = 3.dp, modifier = Modifier.size(30.dp))
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    if (canFlip) GlassIconButton(onClick = {
                        useFront = !useFront
                        controller.cameraSelector = if (useFront) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                    }, size = 56) { Icon(Icons.Filled.Cameraswitch, "Switch camera", tint = Color.White) }
                }
            }
            Text(
                "Pinch to zoom · tap to focus · full resolution",
                color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun GlassIconButton(onClick: () -> Unit, size: Int = 48, content: @Composable () -> Unit) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}
