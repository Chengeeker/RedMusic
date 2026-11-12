package com.red.music

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.roundToInt

class GlassBackdrop(val layer: GraphicsLayer) {
    var origin by mutableStateOf(Offset.Zero)
    val updates =
        kotlinx.coroutines.flow.MutableSharedFlow<Unit>(
            extraBufferCapacity = 1,
            onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST,
        )
    var revision = 0L
        private set

    fun recorded() {
        revision++
        updates.tryEmit(Unit)
    }
}

val LocalGlassBackdrop = staticCompositionLocalOf<GlassBackdrop?> { null }

@Composable
fun BackdropGlass(modifier: Modifier, tint: Color, blur: Float = 2f) {
    val backdrop = LocalGlassBackdrop.current ?: return
    var origin by remember { mutableStateOf(Offset.Zero) }
    val sample = rememberGraphicsLayer()
    val effect =
        remember(blur) {
            if (Build.VERSION.SDK_INT >= 31) BlurEffect(blur, blur, TileMode.Clamp) else null
        }
    val pad = ceil(blur * 3).toInt()
    val background = MaterialTheme.colorScheme.background
    var extent by remember { mutableStateOf(IntSize.Zero) }
    var raster by remember(backdrop, origin, extent, blur, background) { mutableStateOf<ImageBitmap?>(null) }
    val active = LocalPageActive.current
    var refresh by remember(backdrop) { mutableIntStateOf(0) }
    if (effect == null) {
        val density = LocalDensity.current
        val direction = LocalLayoutDirection.current
        LaunchedEffect(backdrop, active, origin, extent, blur, background, density, direction) {
            if (!active || extent.width <= 0 || extent.height <= 0) return@LaunchedEffect
            val paddedHeight = extent.height + 2 * pad
            val ratio = minOf(.25f, 384f / extent.width, 160f / paddedHeight)
            val crop = IntSize(ceil(extent.width * ratio).toInt(), ceil(paddedHeight * ratio).toInt())
            backdrop.updates.onStart { emit(Unit) }.conflate().collect {
                withFrameNanos {}
                if (backdrop.layer.size != IntSize.Zero) {
                    try {
                        sample.record(density, direction, crop) {
                            drawRect(background)
                            scale(ratio, ratio, pivot = Offset.Zero) {
                                translate(backdrop.origin.x - origin.x, backdrop.origin.y - origin.y + pad) {
                                    drawLayer(backdrop.layer)
                                }
                            }
                        }
                        val source = sample.readGlassBitmap()
                        raster = try {
                            withContext(Dispatchers.Default) { blurBitmap(source, blur * ratio).asImageBitmap() }
                        } finally {
                            source.recycle()
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        raster = null
                    }
                }
                delay(32)
            }
        }
    } else if (active) {
        LaunchedEffect(backdrop) { backdrop.updates.collect { refresh++ } }
    }
    // Refreshing the header must not also invalidate its content source.
    Canvas(modifier.graphicsLayer().onGloballyPositioned {
        origin = it.positionInRoot()
        if (effect == null) extent = it.size
    }) {
        if (effect != null) {
            refresh
            // Let the kernel sample below the header before clipping its final output.
            val crop = IntSize(size.width.roundToInt(), size.height.roundToInt() + 2 * pad)
            sample.renderEffect = effect
            sample.record(this, layoutDirection, crop) {
                translate(backdrop.origin.x - origin.x, backdrop.origin.y - origin.y + pad) {
                    drawLayer(backdrop.layer)
                }
            }
            clipRect { translate(0f, -pad.toFloat()) { drawLayer(sample) } }
        } else {
            val image = raster
            if (image == null) drawRect(background)
            else clipRect {
                drawImage(
                    image,
                    dstOffset = IntOffset(0, -pad),
                    dstSize = IntSize(extent.width, extent.height + 2 * pad),
                    filterQuality = FilterQuality.Medium,
                )
            }
        }
        drawRect(tint)
    }
}

@Composable
fun FrostedHeader() {
    val colors = androidx.compose.material3.MaterialTheme.colorScheme
    val height =
        androidx.compose.foundation.layout.WindowInsets.statusBars
            .asPaddingValues()
            .calculateTopPadding() + 56.dp
    val blur = with(androidx.compose.ui.platform.LocalDensity.current) { 20.dp.toPx() }
    androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(height).clipToBounds()) {
        BackdropGlass(Modifier.matchParentSize(), colors.background.copy(alpha = .45f), blur = blur)
        Canvas(Modifier.matchParentSize()) {
            drawRect(
                Brush.verticalGradient(
                    listOf(colors.background.copy(alpha = .95f), Color.Transparent)
                )
            )
            drawLine(
                colors.outlineVariant.copy(alpha = .24f),
                Offset(0f, size.height),
                Offset(size.width, size.height),
                .5.dp.toPx(),
            )
        }
    }
}
