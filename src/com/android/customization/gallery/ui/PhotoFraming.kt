/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.customization.gallery.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.android.customization.gallery.GalleryRenderer
import com.android.customization.gallery.GalleryWallpaper
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where a photo sits while it is being placed, before it is saved to the wallpaper. */
internal class PhotoFrame(wallpaper: GalleryWallpaper) {
    var zoom by mutableFloatStateOf(wallpaper.zoom)
    var panX by mutableFloatStateOf(wallpaper.panX)
    var panY by mutableFloatStateOf(wallpaper.panY)
    /** Fingers are on the photo, moving it. */
    var moving by mutableStateOf(false)
    var imageWidth by mutableIntStateOf(0)
    var imageHeight by mutableIntStateOf(0)

    fun applyTo(wallpaper: GalleryWallpaper) =
        wallpaper.copy(zoom = if (zoom < 1.01f) 1f else zoom, panX = panX, panY = panY)
}

@Composable
internal fun rememberPhotoFrame(wallpaper: GalleryWallpaper): PhotoFrame =
    remember(wallpaper) { PhotoFrame(wallpaper) }

/** The photo of [wallpaper] as [frame] places it, redrawn at once as it moves. */
@Composable
internal fun FramedPhoto(wallpaper: GalleryWallpaper, frame: PhotoFrame, modifier: Modifier) {
    val context = LocalContext.current
    val path = wallpaper.photos.firstOrNull() ?: return
    val image by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) {
            val display = context.resources.displayMetrics
            // Big enough to stay sharp when zoomed in.
            val side = (max(display.widthPixels, display.heightPixels) * 2).coerceAtMost(4096)
            GalleryRenderer.loadPhoto(context, path, side)?.asImageBitmap()
        }
    }
    val shown = image ?: return
    frame.imageWidth = shown.width
    frame.imageHeight = shown.height
    val filter = remember(wallpaper.variant) {
        GalleryRenderer.filter(wallpaper.variant)?.asComposeColorFilter()
    }
    Canvas(modifier) {
        val source = GalleryRenderer.framedSource(shown.width, shown.height, size.width,
            size.height, frame.zoom, frame.panX, frame.panY)
        drawImage(
            shown,
            srcOffset = IntOffset(source.left.roundToInt(), source.top.roundToInt()),
            srcSize = IntSize(source.width().roundToInt().coerceAtLeast(1),
                source.height().roundToInt().coerceAtLeast(1)),
            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
            colorFilter = filter,
        )
    }
}

/**
 * Pinch to zoom and drag to move the photo, as iOS places a lock screen photo; a double tap puts
 * it back to filling the screen. [onFramed] gets the wallpaper once the fingers lift.
 */
internal fun Modifier.photoFraming(
    wallpaper: GalleryWallpaper,
    frame: PhotoFrame,
    onFramed: (GalleryWallpaper) -> Unit,
): Modifier = composed {
    pointerInput(wallpaper, frame) {
        detectTapGestures(onDoubleTap = {
            frame.zoom = 1f
            frame.panX = 0f
            frame.panY = 0f
            onFramed(frame.applyTo(wallpaper))
        })
    }.pointerInput(wallpaper, frame) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var travel = Offset.Zero
            var pinch = 1f
            do {
                val event = awaitPointerEvent()
                val zoomChange = event.calculateZoom()
                val pan = event.calculatePan()
                if (!frame.moving) {
                    travel += pan
                    pinch *= zoomChange
                    if (travel.getDistance() > viewConfiguration.touchSlop ||
                            abs(1f - pinch) > 0.03f) {
                        frame.moving = true
                    }
                }
                if (frame.moving && frame.imageWidth > 0) {
                    frame.zoom = (frame.zoom * zoomChange)
                        .coerceIn(1f, GalleryWallpaper.MAX_ZOOM)
                    val w = size.width.toFloat()
                    val h = size.height.toFloat()
                    val scale = max(w / frame.imageWidth, h / frame.imageHeight) * frame.zoom
                    val spareX = frame.imageWidth * scale - w
                    val spareY = frame.imageHeight * scale - h
                    frame.panX = if (spareX > 1f) (frame.panX - 2 * pan.x / spareX).coerceIn(-1f, 1f) else 0f
                    frame.panY = if (spareY > 1f) (frame.panY - 2 * pan.y / spareY).coerceIn(-1f, 1f) else 0f
                    event.changes.forEach { it.consume() }
                }
            } while (event.changes.any { it.pressed })
            if (frame.moving) {
                frame.moving = false
                onFramed(frame.applyTo(wallpaper))
            }
        }
    }
}
