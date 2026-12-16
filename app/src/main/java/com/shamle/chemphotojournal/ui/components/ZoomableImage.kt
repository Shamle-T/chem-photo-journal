package com.shamle.chemphotojournal.ui.components

import android.net.Uri
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import coil3.compose.AsyncImage
import coil3.request.ImageRequest

/**
 * Pinch/pan/double-tap state for one [ZoomableImage]. Hoisted so several panes can share one
 * instance ("sync zoom"). The offset is a translation in pixels applied after scaling about the
 * view centre, always clamped so the image can never be dragged off-screen.
 */
@Stable
class ZoomState(private val minScale: Float = 1f, private val maxScale: Float = 8f) {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set

    val isZoomed: Boolean get() = scale > minScale + 0.01f

    fun reset() {
        scale = minScale
        offset = Offset.Zero
    }

    /** Applies one gesture step: zoom by [zoom] about [centroid] (view coordinates), then pan by [pan]. */
    fun transform(centroid: Offset, pan: Offset, zoom: Float, size: IntSize) {
        if (size.width == 0 || size.height == 0) return
        val newScale = (scale * zoom).coerceIn(minScale, maxScale)
        val applied = newScale / scale
        val center = Offset(size.width / 2f, size.height / 2f)
        val focus = centroid - center
        val raw = focus + pan - (focus - offset) * applied
        scale = newScale
        offset = clamp(raw, newScale, size)
    }

    /** Double tap: zoom in about the tap point, or back out when already zoomed. */
    fun toggle(at: Offset, size: IntSize, zoomedScale: Float = 2.5f) {
        if (isZoomed) reset() else transform(at, Offset.Zero, zoomedScale / scale, size)
    }

    private fun clamp(o: Offset, s: Float, size: IntSize): Offset {
        val maxX = size.width * (s - 1f) / 2f
        val maxY = size.height * (s - 1f) / 2f
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }
}

@Composable
fun rememberZoomState(): ZoomState = remember { ZoomState() }

/**
 * An image with pinch zoom, pan (only while zoomed, so a parent pager can still swipe at 1x) and
 * double-tap zoom. Loads at up to 2560 px so zooming stays sharp without decoding huge originals.
 */
@Composable
fun ZoomableImage(
    uri: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    state: ZoomState = rememberZoomState(),
    onTap: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val request = remember(uri) { ImageRequest.Builder(context).data(Uri.parse(uri)).size(2560, 2560).build() }
    Box(
        modifier
            .clipToBounds()
            .pointerInput(state) {
                detectTapGestures(
                    onDoubleTap = { state.toggle(it, size) },
                    onTap = { onTap?.invoke() },
                )
            }
            .pointerInput(state) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val handled = event.changes.any { it.isConsumed }
                        if (!handled && (event.changes.size > 1 || state.isZoomed)) {
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = false)
                            if (centroid.isSpecified && (zoom != 1f || pan != Offset.Zero)) {
                                state.transform(centroid, pan, zoom, size)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
    ) {
        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = state.scale
                scaleY = state.scale
                translationX = state.offset.x
                translationY = state.offset.y
            },
        )
    }
}
