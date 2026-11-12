package com.red.music

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

fun shouldCommitSwipe(distance: Float, velocity: Float, threshold: Float, hasNeighbor: Boolean) =
    hasNeighbor &&
        abs(distance) >= threshold &&
        (velocity == 0f || sign(velocity) == sign(distance))

@Composable
fun SwipePanels(
    key: Any,
    neighbor: (Int) -> Boolean,
    onCommit: (Int) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (Int) -> Unit,
) {
    key(key) {
        val scope = rememberCoroutineScope()
        var drag by remember { mutableFloatStateOf(0f) }
        var step by remember { mutableIntStateOf(0) }
        val settle = remember { Animatable(0f) }
        var settling by remember { mutableStateOf(false) }
        var job by remember { mutableStateOf<Job?>(null) }
        val motion = motionAllowed()
        val threshold = with(LocalDensity.current) { 48.dp.toPx() }
        val tracker = remember { VelocityTracker() }
        BoxWithConstraints(modifier.clipToBounds()) {
            val width = with(LocalDensity.current) { maxWidth.toPx() }
            val translation = if (settling) settle.value else drag
            fun finish(commit: Boolean) {
                val from = drag
                val direction = step
                job =
                    scope.launch {
                        settle.snapTo(from)
                        settling = true
                        val to = if (commit) if (direction == 1) -width else width else 0f
                        settle.animateTo(
                            to,
                            tween(
                                if (motion)
                                    (180 * abs(to - from) / width.coerceAtLeast(1f))
                                        .toInt()
                                        .coerceAtLeast(1)
                                else 0,
                                easing = CubicBezierEasing(.215f, .61f, .355f, 1f),
                            ),
                        )
                        if (commit) onCommit(direction)
                        drag = 0f
                        step = 0
                        settling = false
                    }
            }
            Box(
                Modifier.fillMaxSize().pointerInput(key, width) {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            job?.cancel()
                            drag = if (settling) settle.value else drag
                            settling = false
                            tracker.resetTracking()
                        },
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            val proposed = drag + amount
                            val direction = if (proposed < 0) 1 else -1
                            if (neighbor(direction)) {
                                step = direction
                                drag = proposed.coerceIn(-width, width)
                            } else {
                                drag = 0f
                                step = 0
                            }
                        },
                        onDragCancel = { finish(false) },
                        onDragEnd = {
                            finish(
                                shouldCommitSwipe(
                                    drag,
                                    tracker.calculateVelocity().x,
                                    threshold,
                                    step != 0,
                                )
                            )
                        },
                    )
                }
            ) {
                Box(Modifier.fillMaxSize().offset { IntOffset(translation.roundToInt(), 0) }) {
                    content(0)
                }
                if (step != 0)
                    Box(
                        Modifier.fillMaxSize().offset {
                            IntOffset(
                                (translation + if (step == 1) width else -width).roundToInt(),
                                0,
                            )
                        }
                    ) {
                        content(step)
                    }
            }
        }
    }
}
