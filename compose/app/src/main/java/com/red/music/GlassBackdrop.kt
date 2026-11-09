package com.red.music

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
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
    Canvas(modifier.onGloballyPositioned { origin = it.positionInRoot() }) {
        if (effect != null) {
            // Let the kernel sample below the header before clipping its final output.
            val pad = ceil(blur * 3).toInt()
            val extent = IntSize(size.width.roundToInt(), size.height.roundToInt() + 2 * pad)
            sample.renderEffect = effect
            sample.record(this, layoutDirection, extent) {
                translate(backdrop.origin.x - origin.x, backdrop.origin.y - origin.y + pad) {
                    drawLayer(backdrop.layer)
                }
            }
            clipRect { translate(0f, -pad.toFloat()) { drawLayer(sample) } }
        } else {
            clipRect {
                translate(backdrop.origin.x - origin.x, backdrop.origin.y - origin.y) {
                    drawLayer(backdrop.layer)
                }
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
