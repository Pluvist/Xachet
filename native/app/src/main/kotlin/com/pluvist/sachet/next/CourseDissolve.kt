package com.pluvist.sachet.next

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.roundToInt
import kotlin.random.Random

internal class CourseBarOrigin(val bounds: Rect, val color: Color, val cornerPx: Float)

@Stable
internal class CourseDissolveState {
    val bursts = mutableStateListOf<CourseBarOrigin>()

    fun emit(origin: CourseBarOrigin) {
        if (bursts.size >= 3) bursts.removeAt(0)
        bursts.add(origin)
    }
}

private class Fragment(
    val center: Offset,
    val drift: Offset,
    val delay: Float,
)

/** Sample a rounded bar once. Each cell starts filled and contracts as it lifts off. */
private class CourseFragments(origin: CourseBarOrigin) {
    private val rect = origin.bounds
    private val columns = 6
    private val rows = (columns * rect.height / rect.width).roundToInt().coerceIn(4, 16)
    val width = rect.width / columns
    val height = rect.height / rows
    private val radius = origin.cornerPx.coerceIn(0f, minOf(rect.width, rect.height) / 2f)
    private val travel = rect.height.coerceIn(rect.width * 0.8f, rect.width * 2.5f)

    val cells = buildList {
        for (row in 0 until rows) {
            for (column in 0 until columns) {
                val x = rect.left + (column + 0.5f) * width
                val y = rect.top + (row + 0.5f) * height
                val dx = (kotlin.math.abs(x - rect.center.x) - (rect.width / 2f - radius)).coerceAtLeast(0f)
                val dy = (kotlin.math.abs(y - rect.center.y) - (rect.height / 2f - radius)).coerceAtLeast(0f)
                if (dx * dx + dy * dy > radius * radius) continue
                val drift = Offset(
                    (x - rect.center.x) * 0.5f + (Random.nextFloat() - 0.5f) * travel * 0.56f,
                    -travel * (0.28f + Random.nextFloat() * 0.55f),
                )
                add(Fragment(Offset(x, y), drift, 0.23f * row / rows + Random.nextFloat() * 0.14f))
            }
        }
    }
}

@Composable
internal fun CourseDissolveOverlay(state: CourseDissolveState) {
    state.bursts.forEach { origin ->
        key(origin) {
            val fragments = remember { CourseFragments(origin) }
            val progress = remember { Animatable(0f) }
            LaunchedEffect(origin) {
                progress.animateTo(1f, tween(590, easing = LinearEasing))
                state.bursts.remove(origin)
            }
            // Only this layer reads progress. No bitmap capture, gesture handler or idle frame loop.
            Canvas(Modifier.fillMaxSize().graphicsLayer {}) {
                val phase = progress.value
                val cells = fragments.cells
                for (i in cells.indices) {
                    val cell = cells[i]
                    val t = ((phase - cell.delay) / (1f - cell.delay)).coerceIn(0f, 1f)
                    if (t >= 1f) continue
                    val remaining = 1f - t
                    val center = cell.center + cell.drift * (t * (2f - t))
                    val w = fragments.width * remaining * remaining
                    val h = fragments.height * remaining * remaining
                    drawRoundRect(
                        color = origin.color,
                        topLeft = Offset(center.x - w * 0.5f, center.y - h * 0.5f),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(minOf(w, h) * t),
                        alpha = 1f - t * t,
                    )
                }
            }
        }
    }
}
