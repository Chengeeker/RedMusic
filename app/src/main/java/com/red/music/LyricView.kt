@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.red.music

import android.os.SystemClock
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlin.math.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged

internal fun lyricWheelProjection(
    height: Float,
    density: Float,
    distance: Float,
    single: Boolean,
): android.graphics.Matrix {
    val angle = -distance / (if (single) 1 else 3) * 2 * asin(1f / 2.6f)
    val radius = height * 2.6f / 2
    val perspective = .0015f / density
    return android.graphics.Matrix().apply {
        setValues(
            floatArrayOf(
                1f,
                0f,
                0f,
                0f,
                cos(angle),
                -radius * sin(angle),
                0f,
                -perspective * sin(angle),
                1 + perspective * radius * (1 - cos(angle)),
            )
        )
    }
}

@Composable
internal fun LyricRows(
    p: PlaybackService,
    lines: List<Lyric>,
    settings: LyricsSettings,
    preview: Boolean,
) {
    val reduced = !motionAllowed()
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val context = LocalContext.current
    val highContrast =
        android.provider.Settings.Secure.getInt(
            context.contentResolver,
            "high_text_contrast_enabled",
            0,
        ) == 1
    val bold = (MaterialTheme.typography.bodyMedium.fontWeight?.weight ?: 400) >= 700
    val c = MaterialTheme.colorScheme
    val align = if (settings.center) TextAlign.Center else TextAlign.Start
    val style =
        TextStyle(
            fontSize = settings.fontSize.sp,
            lineHeight = (settings.fontSize * 1.35f).sp,
            fontWeight = FontWeight(if (bold) 700 else settings.weight),
            textAlign = align,
            letterSpacing = 0.sp,
        )
    val translated =
        TextStyle(
            fontSize = (settings.fontSize * .65f).sp,
            lineHeight = (settings.fontSize * .65f * 1.35f).sp,
            textAlign = align,
            fontWeight = if (bold) FontWeight.Bold else null,
        )
    val position = remember(lines) { mutableLongStateOf(p.position) }
    val active by remember(lines) { derivedStateOf { lyricIndexAt(lines, position.longValue) } }
    var manual by remember { mutableLongStateOf(0) }
    val visible = LocalPageActive.current
    LaunchedEffect(p, lines, visible, preview, reduced, settings.karaoke) {
        snapshotFlow { p.position }.collect { position.longValue = it }
    }
    LaunchedEffect(p, lines, visible, preview, p.playing, reduced, settings.karaoke) {
        if (visible && !preview && !reduced && p.playing && settings.karaoke != KaraokeMode.Off) {
            while (isActive) withFrameNanos {
                position.longValue =
                    if (p.engine.mediaItemCount > 0) p.engine.currentPosition.coerceAtLeast(0)
                    else p.position
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = with(density) { (maxWidth - 32.dp).toPx().toInt().coerceAtLeast(1) }
        val height = with(density) { maxHeight.toPx() }
        val pad = with(density) { 24.dp.toPx() }
        val layouts =
            remember(lines, style, translated, width, density) {
                lines.map { line ->
                    val main =
                        measurer.measure(
                            AnnotatedString(line.text.ifEmpty { " " }),
                            style,
                            constraints = Constraints(minWidth = width, maxWidth = width),
                        )
                    val trans =
                        line.translation.takeIf(String::isNotEmpty)?.let {
                            measurer.measure(
                                AnnotatedString(it),
                                translated,
                                constraints = Constraints(minWidth = width, maxWidth = width),
                            )
                        }
                    main to trans
                }
            }
        val heights =
            remember(layouts) {
                layouts.map { (main, trans) ->
                    max(
                        with(density) { 48.dp.toPx() },
                        main.size.height +
                            pad +
                            (trans?.size?.height?.plus(with(density) { 4.dp.toPx() }) ?: 0f),
                    )
                }
            }
        val offsets = remember(heights) { heights.runningFold(0f) { a, b -> a + b } }
        val anchor = (height * .47f).coerceIn(min(pad, height / 2), max(height - pad, height / 2))
        val topPad = max(pad, anchor - heights.first() / 2)
        val bottomPad = max(pad, height - anchor - heights.last() / 2)
        fun target(index: Int): Float =
            if (index < 0) 0f
            else
                (topPad +
                        offsets[index] +
                        min(heights[index] / 2, max(0f, anchor - with(density) { 12.dp.toPx() })) -
                        anchor)
                    .coerceIn(0f, max(0f, offsets.last() + topPad + bottomPad - height))
        fun itemAt(y: Float): Int = (offsets.indexOfLast { it <= y }).coerceIn(0, lines.lastIndex)
        val initial = remember(layouts, height, anchor) { target(active) }
        val start = itemAt(initial)
        val list = rememberLazyListState(start, (initial - offsets[start]).roundToInt())
        val dragged by list.interactionSource.collectIsDraggedAsState()
        LaunchedEffect(dragged) { if (dragged) manual = SystemClock.uptimeMillis() }
        LaunchedEffect(list) {
            snapshotFlow { list.isScrollInProgress }
                .distinctUntilChanged()
                .collect { if (!it && manual > 0) manual = SystemClock.uptimeMillis() }
        }
        val motion = remember { Animatable(1f) }
        var scrollStart by remember { mutableFloatStateOf(0f) }
        var scrollDelta by remember { mutableFloatStateOf(0f) }
        var previous by remember { mutableIntStateOf(active) }
        LaunchedEffect(active, layouts, height, anchor) {
            val adjacent = active == previous + 1
            previous = active
            if (
                active >= 0 &&
                    (manual == 0L || SystemClock.uptimeMillis() - manual >= 4000) &&
                    !dragged
            ) {
                manual = 0
                val to = target(active)
                val from = offsets[list.firstVisibleItemIndex] + list.firstVisibleItemScrollOffset
                scrollStart = from
                scrollDelta = to - from
                if (reduced || preview || !adjacent) {
                    val index = itemAt(to)
                    list.scrollToItem(index, (to - offsets[index]).roundToInt())
                    motion.snapTo(1f)
                } else
                    coroutineScope {
                        if (settings.stagger)
                            launch {
                                motion.snapTo(0f)
                                motion.animateTo(1f, tween(420, easing = LinearEasing))
                            }
                        list.animateScrollBy(
                            to - from,
                            tween(260, easing = CubicBezierEasing(.215f, .61f, .355f, 1f)),
                        )
                    }
            }
        }
        val duration = p.duration
        LazyColumn(
            Modifier.fillMaxSize(),
            state = list,
            contentPadding =
                with(density) { PaddingValues(top = topPad.toDp(), bottom = bottomPad.toDp()) },
        ) {
            itemsIndexed(lines, key = { i, _ -> i }) { i, line ->
                val selected = i == active
                val pair = layouts[i]
                val words =
                    remember(lines, i, selected, duration, settings.karaoke, reduced) {
                        if (selected && !reduced)
                            karaokeWords(lines, i, duration, settings.karaoke).mapIndexed { j, w ->
                                w.copy(
                                    endMs =
                                        w.endMs
                                            ?: lines[i].words.getOrNull(j + 1)?.timeMs
                                            ?: lines.getOrNull(i + 1)?.time
                                            ?: min(
                                                duration.takeIf { it > 0 } ?: Long.MAX_VALUE,
                                                w.timeMs + 8000,
                                            )
                                )
                            }
                        else emptyList()
                    }
                Column(
                    Modifier.fillMaxWidth()
                        .height(with(density) { heights[i].toDp() })
                        .graphicsLayer {
                            if (settings.stagger && !reduced && motion.value < 1f) {
                                val delayed =
                                    ((motion.value * 420 - (i - active + 2).coerceIn(0, 6) * 18) /
                                            300)
                                        .coerceIn(0f, 1f)
                                translationY =
                                    offsets[list.firstVisibleItemIndex] +
                                        list.firstVisibleItemScrollOffset -
                                        scrollStart -
                                        scrollDelta *
                                            CubicBezierEasing(.215f, .61f, .355f, 1f)
                                                .transform(delayed)
                            }
                        }
                        .then(
                            if (settings.blur && !selected && !highContrast)
                                Modifier.lyricBlur(
                                    (.6f + abs(i - active).coerceAtMost(4) * .25f).dp,
                                    Triple(pair, c, selected),
                                )
                            else Modifier
                        )
                        .musicClickable(enabled = !preview) {
                            manual = 0
                            p.seek(line.time)
                        }
                        .semantics {
                            this.selected = selected
                            text = AnnotatedString(line.text)
                            contentDescription =
                                listOf(line.text, line.translation)
                                    .filter(String::isNotEmpty)
                                    .joinToString("\n")
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    KaraokeLine(
                        pair.first,
                        words,
                        position,
                        if (words.isNotEmpty()) c.primary
                        else if (selected) c.onSurface else c.onSurfaceVariant,
                        if (highContrast) c.onSurfaceVariant
                        else c.onSurfaceVariant.copy(alpha = .55f),
                    )
                    pair.second?.let { layout ->
                        Spacer(Modifier.height(4.dp))
                        Canvas(
                            Modifier.fillMaxWidth()
                                .height(with(density) { layout.size.height.toDp() })
                        ) {
                            drawText(layout, color = c.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KaraokeLine(
    layout: TextLayoutResult,
    words: List<LyricWord>,
    position: LongState,
    color: Color,
    dim: Color,
) {
    val density = LocalDensity.current
    val ranges =
        remember(layout, words) {
            var start = 0
            words.map { w ->
                val begin = start
                start += w.text.length
                begin until min(start, layout.layoutInput.text.length)
            }
        }
    Canvas(Modifier.fillMaxWidth().height(with(density) { layout.size.height.toDp() })) {
        drawText(layout, color = if (words.isEmpty()) color else dim)
        if (words.isNotEmpty()) {
            val now = position.longValue
            val path = Path()
            words.forEachIndexed { i, w ->
                val end = w.endMs ?: w.timeMs
                val progress =
                    if (now <= w.timeMs) 0f
                    else if (end <= w.timeMs) 1f
                    else ((now - w.timeMs).toFloat() / (end - w.timeMs)).coerceIn(0f, 1f)
                if (progress > 0f) {
                    val range = ranges[i]
                    if (progress == 1f && !range.isEmpty())
                        path.addPath(layout.getPathForRange(range.first, range.last + 1))
                    else {
                        val boxes = range.map { layout.getBoundingBox(it) }.distinct()
                        var remaining = boxes.sumOf { it.width.toDouble() }.toFloat() * progress
                        boxes.forEachIndexed { j, b ->
                            val fill = min(remaining, b.width).coerceAtLeast(0f)
                            if (fill > 0) {
                                val rtl =
                                    layout.getBidiRunDirection(
                                        (range.first + j).coerceAtMost(
                                            layout.layoutInput.text.lastIndex
                                        )
                                    ) == ResolvedTextDirection.Rtl
                                path.addRect(
                                    Rect(
                                        if (rtl) b.right - fill else b.left,
                                        b.top,
                                        if (rtl) b.right else b.left + fill,
                                        b.bottom,
                                    )
                                )
                            }
                            remaining -= fill
                        }
                    }
                }
            }
            clipPath(path) { drawText(layout, color = color) }
        }
    }
}
