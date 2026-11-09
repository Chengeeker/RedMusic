package com.red.music

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

@Composable
fun OriginalFloatingNavigation(selected: Int, onSelect: (Int) -> Unit) {
    if (LocalMusic.current.bool("liquidGlass")) {
        LiquidFloatingNavigation(selected, onSelect)
        return
    }
    val inset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val labelHeight = with(LocalDensity.current) { 11.5.sp.toDp() }
    BoxWithConstraints(
        Modifier.fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = if (inset > 0.dp) 6.dp else 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        val width = minOf(440.dp, maxWidth - 40.dp) * 2 / 3
        val height = maxOf(56.dp, labelHeight * 1.6f + 32.dp)
        val itemWidth = (width - 8.dp) / 3
        val offset by
            animateDpAsState(
                itemWidth * selected,
                tween(240, easing = CubicBezierEasing(.215f, .61f, .355f, 1f)),
                label = "navigation selection",
            )
        val density = LocalDensity.current
        Box(
            Modifier.width(width)
                .height(height)
                .dropShadow(
                    RoundedCornerShape(32.dp),
                    Shadow(
                        16.dp,
                        Color.Black.copy(
                            alpha =
                                if (MaterialTheme.colorScheme.surface.luminance() < .5f) .35f
                                else .12f
                        ),
                        offset = DpOffset(0.dp, 4.dp),
                    ),
                )
                .clip(RoundedCornerShape(32.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            Box(Modifier.fillMaxSize().padding(4.dp)) {
                Box(
                    Modifier.offset { IntOffset(with(density) { offset.roundToPx() }, 0) }
                        .width(itemWidth)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(28.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                )
                Row(Modifier.fillMaxSize()) {
                    listOf("发现", "搜索", "我的").forEachIndexed { index, label ->
                        val color by
                            animateColorAsState(
                                if (index == selected)
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                tween(
                                    if (motionAllowed()) 150 else 0,
                                    easing = CubicBezierEasing(0f, 0f, .58f, 1f),
                                ),
                                label = "navigation text",
                            )
                        val weightAdjustment =
                            (MaterialTheme.typography.bodyMedium.fontWeight?.weight ?: 400) - 400
                        val labelWeight by
                            animateIntAsState(
                                ((if (index == selected) 600 else 400) + weightAdjustment).coerceIn(
                                    100,
                                    900,
                                ),
                                tween(
                                    if (motionAllowed()) 150 else 0,
                                    easing = CubicBezierEasing(0f, 0f, .58f, 1f),
                                ),
                                label = "navigation label weight",
                            )
                        val icon =
                            if (index == selected)
                                listOf(
                                    Icons.Rounded.Explore,
                                    Icons.Rounded.Search,
                                    Icons.Rounded.LibraryMusic,
                                )[index]
                            else
                                listOf(
                                    Icons.Outlined.Explore,
                                    Icons.Outlined.Search,
                                    Icons.Outlined.LibraryMusic,
                                )[index]
                        Column(
                            Modifier.weight(1f)
                                .fillMaxHeight()
                                .semantics { this.selected = index == selected }
                                .musicClickable(role = Role.Tab) { onSelect(index) },
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Crossfade(
                                icon,
                                animationSpec = tween(if (motionAllowed()) 150 else 0),
                                label = "navigation icon",
                            ) {
                                Icon(it, null, Modifier.size(22.dp), tint = color)
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                label,
                                fontSize = 11.5.sp,
                                lineHeight = androidx.compose.ui.unit.TextUnit.Unspecified,
                                color = color,
                                fontWeight = FontWeight(labelWeight),
                            )
                        }
                    }
                }
            }
        }
    }
}
