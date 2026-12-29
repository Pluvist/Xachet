package com.pluvist.sachet.next

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.abs
import kotlin.math.roundToInt

private const val DRAFT_HOLD_MILLIS = 550L

internal data class ScheduleDraftSlot(val week: Int, val weekday: Int, val first: Int, val last: Int)

internal object ScheduleDraftSections {
    private val starts = FloatArray(11) { start(it + 1, false) }
    private val ends = FloatArray(11) { end(it + 1, false) }

    fun start(section: Int, staggered: Boolean) = axisMinute(LessonTimes.start(section, staggered))
    fun end(section: Int, staggered: Boolean) = axisMinute(LessonTimes.end(section, staggered))

    fun range(anchor: Float, finger: Float): IntRange {
        val initial = starts.indices.minBy { abs((starts[it] + ends[it]) / 2 - anchor) }
        return if (finger < anchor) {
            val start = (0..initial).minBy { abs(starts[it] - finger) }
            (start + 1)..(initial + 1)
        } else {
            val end = (initial..ends.lastIndex).minBy { abs(ends[it] - finger) }
            (initial + 1)..(end + 1)
        }
    }
}

internal data class ScheduleDraftGeometry(
    val origin: Offset,
    val width: Float,
    val pixelsPerMinute: Float,
) {
    fun snapped(slot: ScheduleDraftSlot, staggered: Boolean = false): Rect = Rect(
        left = origin.x,
        top = origin.y + ScheduleDraftSections.start(slot.first, staggered) * pixelsPerMinute,
        right = origin.x + width,
        bottom = origin.y + ScheduleDraftSections.end(slot.last, staggered) * pixelsPerMinute,
    )

    fun dragged(anchor: Float, finger: Float): Rect {
        val initial = ScheduleDraftSections.range(anchor, anchor).first
        val halfHeight = (ScheduleDraftSections.end(initial, false) - ScheduleDraftSections.start(initial, false)) / 2
        return Rect(
            left = origin.x,
            top = origin.y + minOf(anchor - halfHeight, finger).coerceAtLeast(0f) * pixelsPerMinute,
            right = origin.x + width,
            bottom = origin.y + maxOf(anchor + halfHeight, finger).coerceAtMost(ScheduleDraftSections.end(11, false)) * pixelsPerMinute,
        )
    }
}

internal data class ScheduleDraft(
    val slot: ScheduleDraftSlot,
    val geometry: ScheduleDraftGeometry,
    val releasedBounds: Rect,
)

internal data class ScheduleDraftStyle(
    val corner: Dp,
    val navigationClearance: Dp,
    val titleStyle: TextStyle,
    val colors: Map<String, Color>,
    val fallbackColor: Color,
)

@Stable
internal class ScheduleDraftState {
    var style by mutableStateOf<ScheduleDraftStyle?>(null)
    var rootCoordinates: LayoutCoordinates? = null
    var selecting by mutableStateOf(false)
    var dragBounds by mutableStateOf<Rect?>(null)
    var dragRange by mutableStateOf<IntRange?>(null)
    var draft by mutableStateOf<ScheduleDraft?>(null)
    var savingCourseId by mutableStateOf<String?>(null)
}

private class ScheduleRowCoordinates(var value: LayoutCoordinates? = null)

@Composable
internal fun Modifier.scheduleDraftGesture(
    state: ScheduleDraftState,
    enabled: Boolean,
    week: Int,
    dayWidth: Dp,
    scale: Float,
    margin: Dp,
): Modifier {
    val haptics = LocalHapticFeedback.current
    val direction = LocalLayoutDirection.current
    val coordinates = remember { ScheduleRowCoordinates() }
    if (!enabled) return this
    return onGloballyPositioned { coordinates.value = it }
        .pointerInput(state, week, dayWidth, scale, margin, direction) {
            val dayWidthPx = dayWidth.toPx()
            val marginPx = margin.toPx()
            val pixelsPerMinute = scale.dp.toPx()
            if (dayWidthPx <= 2 * marginPx || pixelsPerMinute <= 0) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (state.draft != null || state.selecting) return@awaitEachGesture
                val column = (down.position.x / dayWidthPx).toInt()
                if (column !in 0..6) return@awaitEachGesture
                val weekday = if (direction == LayoutDirection.Rtl) 7 - column else column + 1

                // Leave taps, pans, pager swipes and pinches to the normal schedule until the hold wins.
                val cancelled = withTimeoutOrNull(DRAFT_HOLD_MILLIS) {
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Final)
                        val change = event.changes.firstOrNull { it.id == down.id }
                        val moved = change != null &&
                            (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                    } while (change != null && change.pressed && !moved &&
                        event.changes.count { it.pressed } == 1 &&
                        !(change.isConsumed && change.position != change.previousPosition))
                    true
                }
                if (cancelled == true) return@awaitEachGesture

                val row = coordinates.value?.takeIf { it.isAttached } ?: return@awaitEachGesture
                val root = state.rootCoordinates?.takeIf { it.isAttached } ?: return@awaitEachGesture
                val origin = root.localPositionOf(row, Offset(column * dayWidthPx + marginPx, 0f))
                val geometry = ScheduleDraftGeometry(origin, dayWidthPx - 2 * marginPx, pixelsPerMinute)
                val anchor = down.position.y / pixelsPerMinute
                val maxMinute = ScheduleDraftSections.end(11, false)
                if (anchor !in 0f..maxMinute) return@awaitEachGesture
                state.dragBounds = geometry.dragged(anchor, anchor)
                state.dragRange = ScheduleDraftSections.range(anchor, anchor)
                state.selecting = true
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        change.consume()
                        if (event.changes.any { it.id != down.id && it.pressed }) break
                        val finger = (change.position.y / pixelsPerMinute).coerceIn(0f, maxMinute)
                        val bounds = geometry.dragged(anchor, finger)
                        val sections = ScheduleDraftSections.range(anchor, finger)
                        if (!change.pressed) {
                            state.draft = ScheduleDraft(
                                ScheduleDraftSlot(week, weekday, sections.first, sections.last),
                                geometry,
                                bounds,
                            )
                            break
                        }
                        state.dragBounds = bounds
                        state.dragRange = sections
                    }
                } finally {
                    state.selecting = false
                    state.dragBounds = null
                    state.dragRange = null
                }
            }
        }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScheduleDraftOverlay(
    state: ScheduleDraftState,
    courses: List<Course>,
    shade: () -> Float,
    corner: Dp,
    navigationClearance: Dp,
    titleStyle: TextStyle,
    courseColor: (Course) -> Color,
    onSave: (Course, (String?) -> Unit) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val draft = state.draft
    Box(
        Modifier.fillMaxSize().drawBehind {
            val opacity = shade()
            if (opacity > 0f) drawRect(colors.scrim.copy(alpha = 0.24f * opacity))
        },
    )
    if (draft == null) {
        if (state.selecting) {
            val dragShape = RoundedCornerShape(corner)
            Box(
                Modifier.absoluteOffset {
                    val bounds = state.dragBounds ?: Rect.Zero
                    IntOffset(bounds.left.roundToInt(), bounds.top.roundToInt())
                }.layout { measurable, _ ->
                    val bounds = state.dragBounds ?: Rect.Zero
                    val width = bounds.width.roundToInt().coerceAtLeast(0)
                    val height = bounds.height.roundToInt().coerceAtLeast(0)
                    val bar = measurable.measure(Constraints.fixed(width, height))
                    layout(width, height) { bar.place(0, 0) }
                }
                    .background(colors.primaryContainer, dragShape)
                    .border(1.5.dp, colors.primary, dragShape)
                    .padding(horizontal = 3.dp, vertical = 4.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                state.dragRange?.let { range ->
                    val rangeLabel = if (range.first == range.last) "${range.first}" else "${range.first}–${range.last}"
                    Text(
                        text = "${rangeLabel}节",
                        style = XachetTypeTokens.PillStatus,
                        color = colors.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                    )
                }
            }
        }
        return
    }

    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val motion = MaterialTheme.motionScheme
    val snap = remember(draft) { Animatable(0f) }
    val expansion = remember(draft) { Animatable(0f) }
    var closing by remember(draft) { mutableStateOf(false) }
    var ready by remember(draft) { mutableStateOf(false) }
    var closeVelocity by remember(draft) { mutableFloatStateOf(0f) }
    var submitted by remember(draft) { mutableStateOf<Course?>(null) }
    var error by remember(draft) { mutableStateOf<String?>(null) }
    val busy = state.savingCourseId != null

    fun close() {
        closeVelocity = expansion.velocity
        closing = true
    }

    fun dismiss() {
        if (busy || closing) return
        focus.clearFocus(force = true)
        keyboard?.hide()
        close()
    }

    BackHandler { dismiss() }
    LaunchedEffect(draft, closing) {
        if (closing) {
            expansion.animateTo(0f, ContainerCloseSpring, initialVelocity = closeVelocity)
            state.draft = null
            state.savingCourseId = null
        } else {
            snap.animateTo(1f, motion.fastEffectsSpec())
            expansion.animateTo(1f, ContainerOpenSpring)
            ready = true
        }
    }

    Box(
        Modifier.fillMaxSize().clickable(
            interactionSource = null,
            indication = null,
            onClick = ::dismiss,
        ).clearAndSetSemantics {},
    )
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val safe = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)
        val top = safe.getTop(density)
        val bottom = maxOf(safe.getBottom(density), with(density) { navigationClearance.roundToPx() })
        val panelWidth = with(density) {
            minOf(constraints.maxWidth - 32.dp.roundToPx(), 400.dp.roundToPx()).coerceAtLeast(1)
        }
        val usableHeight = (constraints.maxHeight - top - bottom).coerceAtLeast(1)
        val panelMaxHeight = with(density) { (usableHeight - 24.dp.roundToPx()).coerceAtLeast(1) }
        var preferredHeight by remember(draft) { mutableIntStateOf(0) }
        fun panelBounds(): Rect {
            val height = (preferredHeight.takeIf { it > 0 } ?: panelMaxHeight).coerceAtMost(panelMaxHeight)
            val x = (constraints.maxWidth - panelWidth) / 2f
            val y = top + (usableHeight - height) / 2f
            return Rect(x, y, x + panelWidth, y + height)
        }
        val snappedSlot = submitted?.let { draft.slot.copy(first = it.first, last = it.last) } ?: draft.slot
        val snapped = draft.geometry.snapped(snappedSlot, submitted?.staggered == true)
        val sourceCornerPx = with(density) { corner.toPx() }
        val destinationCornerPx = with(density) { CENTERED_CARD_CORNER_DP.dp.toPx() }
        fun frame() = computeContainerHeroFrameFromFraction(
            fraction = expansion.value,
            srcRect = interpolateDraftBounds(draft.releasedBounds, snapped, snap.value),
            dstRect = panelBounds(),
            srcCornerPx = sourceCornerPx,
            dstCornerPx = destinationCornerPx,
        )
        val barColor = submitted?.let(courseColor) ?: colors.primaryContainer
        Box(
            Modifier.absoluteOffset {
                frame().rect.let { IntOffset(it.left.roundToInt(), it.top.roundToInt()) }
            }.graphicsLayer {
                clip = true
                shape = RoundedCornerShape(with(density) { frame().cornerPx.toDp() })
            }.drawBehind {
                drawRect(lerp(barColor, colors.surfaceContainerLow, frame().colorMix))
            }.drawWithContent {
                drawContent()
                val mix = frame().colorMix
                if (mix > 0.01f) {
                    val strokePx = 1.dp.toPx()
                    val half = strokePx / 2f
                    val radiusPx = frame().cornerPx.coerceAtLeast(0f)
                    drawRoundRect(
                        color = colors.outlineVariant.copy(alpha = 0.45f * mix),
                        topLeft = Offset(half, half),
                        size = Size((size.width - strokePx).coerceAtLeast(0f), (size.height - strokePx).coerceAtLeast(0f)),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                        style = Stroke(width = strokePx),
                    )
                }
            }.layout { measurable, _ ->
                val form = measurable.measure(Constraints(minWidth = panelWidth, maxWidth = panelWidth, maxHeight = panelMaxHeight))
                if (form.height != preferredHeight) preferredHeight = form.height
                val bounds = frame().rect
                layout(bounds.width.roundToInt().coerceAtLeast(1), bounds.height.roundToInt().coerceAtLeast(1)) {
                    form.place(0, 0)
                }
            }.pointerInput(Unit) { detectTapGestures {} }.semantics { paneTitle = "添加自定义课程" },
        ) {
            CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
                CustomCourseForm(
                    courses = courses,
                    initialWeek = draft.slot.week,
                    initialCourse = null,
                    slot = draft.slot,
                    busy = busy || closing || !ready,
                    onCancel = ::dismiss,
                    saveError = error,
                    modifier = Modifier.graphicsLayer {
                        alpha = frame().targetAlpha
                    }.then(if (ready && !closing) Modifier else Modifier.semantics { hideFromAccessibility() }),
                    onConfirm = { course ->
                        if (state.savingCourseId != null) return@CustomCourseForm
                        focus.clearFocus(force = true)
                        keyboard?.hide()
                        state.savingCourseId = course.id
                        error = null
                        onSave(course) { failure ->
                            if (failure == null) {
                                submitted = course
                                close()
                            } else {
                                state.savingCourseId = null
                                error = failure
                            }
                        }
                    },
                )
            }
            submitted?.let { course ->
                Text(
                    text = course.title,
                    modifier = Modifier.padding(4.dp).graphicsLayer {
                        alpha = frame().sourceAlpha
                    }.clearAndSetSemantics {},
                    style = titleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun interpolateDraftBounds(from: Rect, to: Rect, progress: Float): Rect {
    val fraction = progress.coerceIn(0f, 1f)
    return Rect(
        lerp(from.left, to.left, fraction),
        lerp(from.top, to.top, fraction),
        lerp(from.right, to.right, fraction),
        lerp(from.bottom, to.bottom, fraction),
    )
}
