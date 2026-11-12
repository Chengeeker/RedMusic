package com.red.music

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.*

internal fun blurBitmap(source: Bitmap, sigma: Float): Bitmap {
    val w = source.width
    val h = source.height
    val pixels = IntArray(w * h)
    source.getPixels(pixels, 0, w, 0, 0, w, h)
    if (sigma <= .01f) return source.copy(Bitmap.Config.ARGB_8888, false)
    for (i in pixels.indices) {
        val p = pixels[i]
        val a = p ushr 24
        pixels[i] =
            (a shl 24) or
                ((((p ushr 16) and 255) * a / 255) shl 16) or
                ((((p ushr 8) and 255) * a / 255) shl 8) or
                ((p and 255) * a / 255)
    }
    val temp = IntArray(pixels.size)
    var low = kotlin.math.sqrt(4 * sigma * sigma + 1).toInt().coerceAtLeast(1)
    if (low % 2 == 0) low--
    val countLow =
        kotlin.math
            .round((12 * sigma * sigma - 3 * low * low - 12 * low - 9) / (-4 * low - 4))
            .toInt()
            .coerceIn(0, 3)
    fun pass(input: IntArray, output: IntArray, horizontal: Boolean, radius: Int) {
        val length = if (horizontal) w else h
        val rows = if (horizontal) h else w
        val count = 2 * radius + 1
        for (row in 0 until rows) {
            var a = 0L
            var r = 0L
            var g = 0L
            var b = 0L
            fun at(i: Int): Int =
                if (horizontal) row * w + i.coerceIn(0, w - 1) else i.coerceIn(0, h - 1) * w + row
            fun add(pixel: Int, sign: Int) {
                a += (pixel ushr 24) * sign
                r += ((pixel ushr 16) and 255) * sign
                g += ((pixel ushr 8) and 255) * sign
                b += (pixel and 255) * sign
            }
            for (i in -radius..radius) add(input[at(i)], 1)
            for (i in 0 until length) {
                output[at(i)] =
                    ((a / count).toInt() shl 24) or
                        ((r / count).toInt() shl 16) or
                        ((g / count).toInt() shl 8) or
                        (b / count).toInt()
                add(input[at(i - radius)], -1)
                add(input[at(i + radius + 1)], 1)
            }
        }
    }
    repeat(3) {
        val radius = ((if (it < countLow) low else low + 2) - 1) / 2
        pass(pixels, temp, true, radius)
        pass(temp, pixels, false, radius)
    }
    for (i in pixels.indices) {
        val p = pixels[i]
        val a = p ushr 24
        if (a > 0)
            pixels[i] =
                (a shl 24) or
                    ((((p ushr 16) and 255) * 255 / a).coerceAtMost(255) shl 16) or
                    ((((p ushr 8) and 255) * 255 / a).coerceAtMost(255) shl 8) or
                    ((p and 255) * 255 / a).coerceAtMost(255)
    }
    return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
}

fun Modifier.lyricBlur(radius: androidx.compose.ui.unit.Dp, cacheKey: Any): Modifier = composed {
    if (radius.value <= .01f) return@composed this
    if (Build.VERSION.SDK_INT >= 31)
        return@composed this.then(
            Modifier.graphicsLayer {
                renderEffect = BlurEffect(radius.toPx(), radius.toPx(), TileMode.Decal)
            }
        )
    val density = LocalDensity.current
    val layer = rememberGraphicsLayer()
    var extent by remember { mutableStateOf(IntSize.Zero) }
    var raster by remember(cacheKey, radius) { mutableStateOf<ImageBitmap?>(null) }
    val recorded = remember(cacheKey, radius, extent) { CompletableDeferred<Unit>() }
    LaunchedEffect(cacheKey, radius, extent) {
        if (extent.width > 0 && extent.height > 0) {
            recorded.await()
            withFrameNanos {}
            if (layer.size.width <= 0 || layer.size.height <= 0) return@LaunchedEffect
            val source =
                layer.toImageBitmap().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
            raster =
                withContext(Dispatchers.Default) {
                        blurBitmap(source, with(density) { radius.toPx() }).also {
                            source.recycle()
                        }
                    }
                    .asImageBitmap()
        }
    }
    this.then(
        Modifier.onGloballyPositioned { extent = it.size }
            .drawWithContent {
                layer.record { this@drawWithContent.drawContent() }
                recorded.complete(Unit)
                val image = raster
                if (image == null) drawLayer(layer) else drawImage(image)
            }
    )
}
