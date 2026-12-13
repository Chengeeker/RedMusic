@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.red.music

import android.animation.ValueAnimator
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlin.math.*
import kotlinx.coroutines.*

fun lyricIndexAt(lines: List<Lyric>, position: Long): Int {
    var low = 0
    var high = lines.size
    while (low < high) {
        val middle = (low + high) / 2
        if (lines[middle].time <= position) low = middle + 1 else high = middle
    }
    return low - 1
}

@Composable
fun motionAllowed(): Boolean {
    val context = LocalContext.current
    val state by
        androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateFlow
            .collectAsState()
    return LocalPageActive.current &&
        state.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) &&
        if (Build.VERSION.SDK_INT >= 26) ValueAnimator.areAnimatorsEnabled()
        else
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) > 0
}

@Composable
fun LyricWheel(player: PlaybackService, song: Song, single: Boolean) {
    val store = LocalMusic.current
    val context = LocalContext.current
    var retry by remember(song.id) { mutableIntStateOf(0) }
    val request = remember(song.id, retry) { store.lyrics(song, retry > 0) }
    var lines by remember(request) { mutableStateOf(store.cachedLyrics(song.id).orEmpty()) }
    var loading by remember(request) { mutableStateOf(!request.isCompleted) }
    var error by remember(request) { mutableStateOf(false) }
    LaunchedEffect(request) {
        try {
            lines = request.await()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            error = true
        } finally {
            loading = false
        }
    }
    val visible = remember(lines) { lines.filter { it.text.isNotBlank() } }
    if (player.loading || loading) {
        Text(
            if (player.loading) "正在加载歌曲…" else "正在加载歌词…",
            maxLines = 1,
            style =
                MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
        )
        return
    }
    if (error) {
        if (single)
            Text(
                "歌词暂不可用",
                style =
                    MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
            )
        else FeedbackTextButton(onClick = { retry++ }) { Text("歌词加载失败，点按重试") }
        return
    }
    if (visible.isEmpty()) {
        Text(
            "暂无同步歌词",
            maxLines = 1,
            style =
                if (single)
                    MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                else MaterialTheme.typography.bodyMedium,
        )
        return
    }
    val active = LocalPageActive.current && (!single || !LocalPlayerOpen.current)
    var position by remember(song.id) { mutableLongStateOf(player.position) }
    if (active) position = player.position
    val index = lyricIndexAt(visible, position)
    val hasTranslation = remember(visible) { visible.any { it.translation.isNotEmpty() } }
    val highContrast =
        Settings.Secure.getInt(context.contentResolver, "high_text_contrast_enabled", 0) != 0
    val motion = motionAllowed()
    val center = !single && store.lyricsSettings().center
    val current = visible.getOrNull(index)
    val colors = MaterialTheme.colorScheme
    val rowHeight =
        with(LocalDensity.current) { if (single) 12.sp.toDp() * 1.4f else 16.sp.toDp() * 2 }
    BoxWithConstraints(
        Modifier.fillMaxWidth()
            .height(rowHeight * (if (single) 1 else 3))
            .clipToBounds()
            .clearAndSetSemantics {
                contentDescription =
                    listOfNotNull(
                            current?.text ?: "前奏",
                            current?.translation?.takeIf { !single && it.isNotEmpty() },
                        )
                        .joinToString("\n")
            }
    ) {
        val viewport = maxHeight
        val height = viewport / (if (single) 1 else 3)
        val density = LocalDensity.current.density
        val focus = remember(visible, single) { Animatable((index + 1).toFloat()) }
        var previous by remember(visible, single) { mutableIntStateOf(index) }
        LaunchedEffect(index, active, motion) {
            val adjacent = abs(previous - index) == 1
            previous = index
            if (!active || !motion || !adjacent) focus.snapTo((index + 1).toFloat())
            else
                focus.animateTo(
                    (index + 1).toFloat(),
                    tween(280, easing = CubicBezierEasing(.645f, .045f, .355f, 1f)),
                )
        }
        for (i in max(-1, index - 2)..min(visible.size, index + 2)) key(i) {
            val amount by
                animateFloatAsState(
                    if (i == index) 1f else 0f,
                    tween(
                        if (motion && active) 280 else 0,
                        easing = CubicBezierEasing(.645f, .045f, .355f, 1f),
                    ),
                    label = "lyric emphasis",
                )
            val line = visible.getOrNull(i)
            val text = line?.text ?: if (i == -1 && index == -1) "前奏" else ""
            val distance = i + 1 - focus.value
            val projection =
                remember(viewport, density, distance, single) {
                    lyricWheelProjection(viewport.value * density, density, distance, single)
                }
            val blur =
                if (Build.VERSION.SDK_INT >= 31) .7f * (1 - amount) else if (i == index) 0f else .7f
            Box(
                Modifier.fillMaxWidth()
                    .height(height)
                    .drawWithContent {
                        val canvas = drawContext.canvas.nativeCanvas
                        val saved = canvas.save()
                        try {
                            canvas.translate(size.width / 2, viewport.toPx() / 2)
                            canvas.concat(projection)
                            canvas.translate(-size.width / 2, -size.height / 2)
                            drawContent()
                        } finally {
                            canvas.restoreToCount(saved)
                        }
                    }
                    .then(
                        if (!single && !highContrast && active)
                            Modifier.lyricBlur(blur.dp, text to colors)
                        else Modifier
                    ),
                contentAlignment = if (center) Alignment.Center else Alignment.CenterStart,
            ) {
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start,
                ) {
                    val fontSize = if (single) 12f else 14f + 2f * amount
                    Text(
                        text,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = if (center) androidx.compose.ui.text.style.TextAlign.Center else androidx.compose.ui.text.style.TextAlign.Start,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = fontSize.sp,
                        lineHeight =
                            (fontSize * if (single) 1.4f else if (hasTranslation) 1.2f else 1.5f)
                                .sp,
                        fontWeight =
                            if (single) MaterialTheme.typography.bodySmall.fontWeight
                            else FontWeight((400 + 200 * amount).roundToInt()),
                        color =
                            if (single) colors.onSurfaceVariant
                            else lerp(colors.onSurfaceVariant, colors.onSurface, amount),
                    )
                    if (!single && hasTranslation)
                        Text(
                            line?.translation.orEmpty(),
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = if (center) androidx.compose.ui.text.style.TextAlign.Center else androidx.compose.ui.text.style.TextAlign.Start,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 12.sp,
                            lineHeight = 12.sp,
                            color = colors.onSurfaceVariant.copy(alpha = amount),
                        )
                }
            }
        }
    }
}

@Composable
fun PlaybackProgress(player: PlaybackService) {
    var dragging by remember { mutableStateOf(false) }
    var pending by remember { mutableFloatStateOf(0f) }
    val maximum = player.duration.coerceAtLeast(1).toFloat()
    val phase = remember { mutableFloatStateOf(0f) }
    val animate = motionAllowed() && player.playing && !player.loading && !dragging
    LaunchedEffect(animate) {
        if (animate) {
            var last = 0L
            while (isActive) {
                withFrameNanos { now ->
                    if (last != 0L)
                        phase.floatValue = (phase.floatValue + (now - last) / 1800000000f) % 1f
                    last = now
                }
            }
        }
    }
    val seekEnabled = player.engine.mediaItemCount > 0
    val value =
        if (!seekEnabled) 0f
        else if (dragging) pending.coerceIn(0f, maximum)
        else player.position.toFloat().coerceIn(0f, maximum)
    val colors = MaterialTheme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Slider(
        value = value,
        onValueChange = {
            dragging = true
            pending = it
        },
        onValueChangeFinished = {
            player.seek(pending.toLong())
            dragging = false
        },
        valueRange = 0f..maximum,
        enabled = seekEnabled,
        modifier =
            Modifier.fillMaxWidth()
                .height(12.dp)
                .layout { measurable, constraints ->
                    val inset = 6.dp.roundToPx()
                    val child =
                        measurable.measure(
                            constraints.copy(
                                minWidth = constraints.minWidth + inset * 2,
                                maxWidth = constraints.maxWidth + inset * 2,
                            )
                        )
                    layout(constraints.maxWidth, child.height) { child.placeRelative(-inset, 0) }
                }
                .semantics {
                    stateDescription =
                        "${timeLabel(value.toLong())} / ${timeLabel(player.duration)}"
                },
        thumb = {
            Canvas(Modifier.size(12.dp)) {
                drawCircle(if (seekEnabled) colors.primary else colors.onSurface.copy(alpha = .38f))
            }
        },
        track = { state ->
            Canvas(Modifier.fillMaxWidth().height(8.dp)) {
                val fraction =
                    ((state.value - state.valueRange.start) /
                            (state.valueRange.endInclusive - state.valueRange.start))
                        .coerceIn(0f, 1f)
                val thumb = size.width * fraction
                val center = size.height / 2
                val gap = 7.dp.toPx()
                val width = 3.dp.toPx()
                fun x(value: Float) = if (rtl) size.width - value else value
                val inactive = (thumb + gap).coerceAtMost(size.width)
                if (inactive < size.width)
                    drawLine(
                        if (seekEnabled) colors.surfaceContainerHighest
                        else colors.onSurface.copy(alpha = .12f),
                        Offset(x(inactive), center),
                        Offset(x(size.width), center),
                        width,
                        StrokeCap.Round,
                    )
                val end = (thumb - gap).coerceAtLeast(0f)
                if (end > 0f) {
                    val path = Path().apply { moveTo(x(0f), center) }
                    var d = 2.dp.toPx()
                    val step = d
                    while (d < end + step) {
                        val distance = min(d, end)
                        val taper =
                            min(1f, min(distance / 8.dp.toPx(), (end - distance) / 8.dp.toPx()))
                        val y =
                            center +
                                sin((distance / 24.dp.toPx() - phase.floatValue) * PI * 2)
                                    .toFloat() * 2.5.dp.toPx() * taper
                        path.lineTo(x(distance), y)
                        d += step
                    }
                    drawPath(path, colors.primary, style = Stroke(width, cap = StrokeCap.Round))
                }
            }
        },
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            timeLabel(value.toLong()),
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
        )
        Text(
            timeLabel(player.duration),
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
fun DownloadButton(player: PlaybackService, onChoose: () -> Unit) {
    val store = LocalMusic.current
    val song = player.current
    val task = song?.let { store.downloads.task(it.id) }
    val active = task != null && task.result == null
    val label = if (active) "取消下载" else if (player.localPlayback) "已下载到本机" else "下载歌曲"
    IconButton(
        enabled = song != null && (active || !player.localPlayback),
        onClick =
            musicClick {
                if (active && song != null) store.downloads.cancel(song.id) else onChoose()
            },
    ) {
        if (active)
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                val fraction = task?.fraction
                if (fraction == null)
                    CircularProgressIndicator(Modifier.fillMaxSize(), strokeWidth = 2.dp)
                else
                    CircularProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxSize(),
                        strokeWidth = 2.dp,
                    )
                Icon(Icons.Rounded.Close, label, Modifier.size(14.dp))
            }
        else
            Icon(
                if (player.localPlayback) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                label,
            )
    }
}
