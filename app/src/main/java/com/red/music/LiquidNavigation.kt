package com.red.music

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import kotlin.math.abs

internal fun glassReleaseTarget(
    start: Int,
    target: Int,
    velocity: Float,
    cancelled: Boolean,
): Int? =
    if (cancelled) null
    else
        (if (abs(velocity) >= 1000f) target.coerceIn(start - 1, start + 1) else target).coerceIn(
            0,
            2,
        )

@Composable
internal fun LiquidFloatingNavigation(selected: Int, onSelect: (Int) -> Unit) {
    val height = maxOf(56.dp, with(LocalDensity.current) { 11.5.sp.toDp() * 1.6f + 32.dp })
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        GlassNavigation(
            selected,
            onSelect,
            (minOf(440.dp, maxWidth - 40.dp) * 2 / 3).coerceAtLeast(1.dp),
            height,
            listOf("发现", "搜索", "我的"),
            listOf(Icons.Rounded.Explore, Icons.Rounded.Search, Icons.Rounded.LibraryMusic),
            listOf(Icons.Outlined.Explore, Icons.Outlined.Search, Icons.Outlined.LibraryMusic),
        )
    }
}
