package com.red.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun OriginalListItem(
    headlineContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    verticalPadding: Dp = 3.dp,
    minLeadingWidth: Dp = 24.dp,
    horizontalPadding: Dp = 16.dp,
    supportingContent: (@Composable () -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    colors: ListItemColors = ListItemDefaults.colors(containerColor = Color.Transparent),
) {
    val titleStyle =
        MaterialTheme.typography.bodyLarge.copy(
            fontSize = 15.sp,
            lineHeight = 20.25.sp,
            fontWeight = MaterialTheme.typography.titleMedium.fontWeight ?: FontWeight.SemiBold,
        )
    val subtitleStyle =
        MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.5.sp)
    // Flutter ListTile keeps wrapped two-line rows centered; M3 ListItem reclassifies them as
    // three-line.
    Layout(
        content = {
            Box {
                CompositionLocalProvider(LocalContentColor provides colors.headlineColor) {
                    ProvideTextStyle(titleStyle) { headlineContent() }
                }
            }
            Box {
                CompositionLocalProvider(LocalContentColor provides colors.supportingTextColor) {
                    ProvideTextStyle(subtitleStyle) { supportingContent?.invoke() }
                }
            }
            Box(
                if (leadingContent != null) Modifier.widthIn(min = minLeadingWidth) else Modifier,
                contentAlignment = Alignment.Center,
            ) {
                CompositionLocalProvider(LocalContentColor provides colors.leadingIconColor) {
                    leadingContent?.invoke()
                }
            }
            Box {
                CompositionLocalProvider(LocalContentColor provides colors.trailingIconColor) {
                    trailingContent?.invoke()
                }
            }
        },
        modifier =
            modifier
                .semantics(mergeDescendants = true) {}
                .padding(vertical = verticalPadding)
                .clip(RoundedCornerShape(16.dp))
                .background(colors.containerColor)
                .padding(horizontal = horizontalPadding),
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val leading =
            measurables[2].measure(
                loose.copy(maxHeight = minOf(loose.maxHeight, 56.dp.roundToPx()))
            )
        val trailing =
            measurables[3].measure(
                loose.copy(maxHeight = minOf(loose.maxHeight, 56.dp.roundToPx()))
            )
        val gap = 16.dp.roundToPx()
        val start = if (leadingContent == null) 0 else leading.width + gap
        val end = if (trailingContent == null) 0 else max(trailing.width + gap, 32.dp.roundToPx())
        val textWidth =
            if (constraints.hasBoundedWidth) (constraints.maxWidth - start - end).coerceAtLeast(0)
            else Constraints.Infinity
        val textConstraints =
            loose.copy(
                minWidth = if (constraints.hasBoundedWidth) textWidth else 0,
                maxWidth = textWidth,
            )
        val title = measurables[0].measure(textConstraints)
        val subtitle = measurables[1].measure(textConstraints)
        val pad = 8.dp.toPx()
        var height: Float
        var titleY: Float
        var subtitleY = 0f
        if (supportingContent == null) {
            height = max(56.dp.toPx(), title.height + pad * 2)
            titleY = (height - title.height) / 2
        } else {
            val baseline = title[FirstBaseline].takeIf { it != Int.MIN_VALUE } ?: title.height
            val subBaseline =
                subtitle[FirstBaseline].takeIf { it != Int.MIN_VALUE } ?: subtitle.height
            titleY = 32.dp.toPx() - baseline
            subtitleY = 52.dp.toPx() - subBaseline
            val overlap = max(titleY + title.height - subtitleY, 0f) / 2
            titleY -= overlap
            subtitleY += overlap
            if (titleY < pad || subtitleY + subtitle.height + pad > 72.dp.toPx()) {
                titleY = pad
                subtitleY = pad + title.height
                height = pad * 2 + title.height + subtitle.height
            } else height = 72.dp.toPx()
        }
        val h = constraints.constrainHeight(height.roundToInt())
        val width =
            constraints.constrainWidth(
                if (constraints.hasBoundedWidth) constraints.maxWidth
                else max(title.width, subtitle.width) + start + end
            )
        layout(width, h) {
            title.placeRelative(start, titleY.roundToInt())
            subtitle.placeRelative(start, subtitleY.roundToInt())
            leading.placeRelative(0, (h - leading.height) / 2)
            trailing.placeRelative(width - trailing.width, (h - trailing.height) / 2)
        }
    }
}
