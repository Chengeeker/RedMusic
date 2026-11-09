package com.red.music

import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlin.math.*
import kotlinx.coroutines.*

@Composable
internal fun RetainedPlayerPanes(
    value: Pair<Long, Boolean>,
    neighbor: (Int) -> Boolean,
    change: (Int) -> Unit,
    modifier: Modifier = Modifier,
    retainedPane: Int,
    content: @Composable (Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val reduced = (!motionAllowed())
    val progress = remember { Animatable(0f) }
    var distance by remember { mutableFloatStateOf(0f) }
    var gesture by remember { mutableStateOf(false) }
    var epoch by remember { mutableIntStateOf(0) }
    var settle by remember { mutableStateOf<Job?>(null) }
    val tracker = remember { VelocityTracker() }
    val neighborNow by rememberUpdatedState(neighbor)
    val changeNow by rememberUpdatedState(change)
    var previousValue by remember { mutableStateOf(value) }
    var committed by remember { mutableStateOf(false) }
    var measuredWidth by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(value) {
        epoch++
        settle?.cancel()
        distance = 0f
        gesture = false
        val direction =
            if (previousValue.first == value.first && previousValue.second != value.second) {
                if (value.second) 1 else -1
            } else 0
        if (!committed && !reduced && direction != 0) {
            progress.snapTo(direction * measuredWidth + progress.value)
            previousValue = value
            progress.animateTo(0f, tween(320, easing = CubicBezierEasing(.645f, .045f, .355f, 1f)))
        } else {
            progress.snapTo(0f)
            previousValue = value
        }
        committed = false
    }
    BoxWithConstraints(modifier.clipToBounds()) {
        val width = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        SideEffect { measuredWidth = width }
        fun finish(commit: Boolean) {
            gesture = false
            val own = ++epoch
            val step = if (distance < 0) 1 else -1
            settle =
                scope.launch {
                    gesture = false
                    progress.snapTo(distance)
                    progress.animateTo(
                        if (commit) -step * width else 0f,
                        tween(
                            if (reduced) 0
                            else
                                (180 *
                                        (if (commit) 1 - abs(distance) / width
                                        else abs(distance) / width))
                                    .roundToInt()
                                    .coerceAtLeast(1),
                            easing = CubicBezierEasing(.215f, .61f, .355f, 1f),
                        ),
                    )
                    if (own == epoch) {
                        if (commit) {
                            committed = true
                            changeNow(step)
                        } else {
                            distance = 0f
                            progress.snapTo(0f)
                        }
                    }
                }
        }
        val pendingPane = previousValue != value
        val offset =
            when {
                pendingPane ->
                    if (committed || reduced || previousValue.first != value.first) 0f
                    else progress.value + if (retainedPane == 1) width else -width
                gesture -> distance
                else -> progress.value
            }
        Box(
            Modifier.fillMaxSize().pointerInput(value, width, reduced) {
                awaitEachGesture {
                    val down =
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    var horizontal = false
                    var vertical = false
                    var moved = 0f
                    var last = down.position
                    tracker.resetTracking()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    try {
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            last = change.position
                            val delta = last - down.position
                            moved = max(moved, delta.getDistance())
                            tracker.addPosition(change.uptimeMillis, last)
                            if (!horizontal && !vertical && moved > 18.dp.toPx()) {
                                horizontal = abs(delta.x) > abs(delta.y)
                                vertical = !horizontal
                                if (horizontal) {
                                    settle?.cancel()
                                    epoch++
                                    gesture = true
                                }
                            }
                            if (horizontal) {
                                change.consume()
                                distance =
                                    if (neighborNow(if (delta.x < 0) 1 else -1))
                                        delta.x.coerceIn(-width, width)
                                    else 0f
                            }
                            if (!change.pressed) {
                                if (moved > 6.dp.toPx()) change.consume()
                                if (horizontal) {
                                    val velocity = tracker.calculateVelocity().x
                                    finish(
                                        abs(distance) >= 48.dp.toPx() &&
                                            (velocity == 0f || sign(velocity) == sign(distance)) &&
                                            neighborNow(if (distance < 0) 1 else -1)
                                    )
                                }
                                break
                            }
                            if (vertical) break
                        } while (true)
                    } finally {
                        if (gesture) finish(false)
                    }
                }
            }
        ) {
            // A pane keeps its composition as it moves between the resting and preview
            // positions.
            for (pane in 0..1) key(pane) {
                val paneStep = pane - retainedPane
                Box(
                    Modifier.fillMaxSize()
                        .graphicsLayer {
                            translationX = (if (reduced) 0f else offset) + paneStep * width
                        }
                        .then(if (paneStep != 0) Modifier.clearAndSetSemantics {} else Modifier)
                ) {
                    content(paneStep)
                }
            }
        }
    }
}
