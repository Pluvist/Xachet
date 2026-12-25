@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)

package com.pluvist.sachet.next

import android.content.res.Configuration
import android.graphics.Paint
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

private const val MAX_WEEKS = 60
private val WeekAxisHeightMinutes =
    maxOf(axisMinute(LessonTimes.end(11, false)), axisMinute(LessonTimes.end(11, true))) + 24f
internal val WeekdayNames = listOf("一", "二", "三", "四", "五", "六", "日")
private val ScheduleSectionIndices = IntArray(11) { it + 1 }
private val SchedulePairIndices = intArrayOf(2, 4, 6, 8, 10)
private val MonthDayLabels = Array(32) { it.toString() }

// Sachet's standard Material course card palette, preserving deterministic title-to-color mapping.
private val StandardCoursePalette = listOf(
    Color(0xFFFFCA28), // amber400
    Color(0xFF42A5F5), // blue400
    Color(0xFF2979FF), // blueAccent400
    Color(0xFFFF7043), // deepOrange400
    Color(0xFF7E57C2), // deepPurple400
    Color(0xFF651FFF), // deepPurpleAccent400
    Color(0xFF9CCC65), // lightGreen400
    Color(0xFF3D5AFE), // indigoAccent400
    Color(0xFFFF9100), // orangeAccent400
    Color(0xFF26C6DA), // cyan400
    Color(0xFF66BB6A), // green400
    Color(0xFF5C6BC0), // indigo400
    Color(0xFFFFA726), // orange400
    Color(0xFF26A69A), // teal400
)

private const val WeekCharDurationMs = 390
private const val WeekCharDelayMs = 52
internal const val WeekTitleBouncePeak = 1.17f

internal fun weekTitleDuration(unitCount: Int) =
    WeekCharDurationMs + (unitCount - 1).coerceAtLeast(0) * WeekCharDelayMs

internal fun computeCharBounceScale(progress: Float, unitIndex: Int, unitCount: Int): Float {
    val time = progress * weekTitleDuration(unitCount) - unitIndex * WeekCharDelayMs
    val t = (time / WeekCharDurationMs).coerceIn(0f, 1f)
    // Meet with zero velocity at the peak, the slight undershoot and the final rest.
    fun blend(start: Float, end: Float, fraction: Float): Float =
        start + (end - start) * fraction * fraction * (3f - 2f * fraction)
    return when {
        t <= 0f || t >= 1f -> 1f
        t < 0.38f -> blend(1f, WeekTitleBouncePeak, t / 0.38f)
        t < 0.78f -> blend(WeekTitleBouncePeak, 0.984f, (t - 0.38f) / 0.4f)
        else -> blend(0.984f, 1f, (t - 0.78f) / 0.22f)
    }
}

internal fun computeScheduleTargetScrollPx(
    status: CourseStatus,
    page: WeekCoursePage,
    todayDayIndex: Int,
    scale: Float,
    densityPxPerDp: Float,
    viewportHeightPx: Int,
    bottomClearancePx: Int = 0,
    nowTime: LocalTime = LocalTime.now(),
): Int {
    val todayBlocks = if (todayDayIndex in page.days.indices) page.days[todayDayIndex] else emptyList()
    val matchingCurrent = status.current?.let { active ->
        todayBlocks.firstOrNull {
            it.course.first == active.course.first && it.course.title == active.course.title
        } ?: todayBlocks.firstOrNull { it.course.interval() == active.course.interval() }
    }
    val matchingNext = status.next?.let { upcoming ->
        todayBlocks.firstOrNull {
            it.course.first == upcoming.course.first && it.course.title == upcoming.course.title
        } ?: todayBlocks.firstOrNull { it.course.interval() == upcoming.course.interval() }
    }
    val targetBlock = when {
        matchingCurrent != null -> matchingCurrent
        matchingNext != null -> matchingNext
        todayBlocks.isNotEmpty() -> {
            val nextOrOngoingToday = todayBlocks
                .sortedBy { it.topMinute }
                .firstOrNull { it.course.interval().second.isAfter(nowTime) }
            nextOrOngoingToday ?: todayBlocks.maxBy { it.topMinute }
        }
        else -> null
    }
    val (targetTopMinute, targetHeightMinutes) = when {
        targetBlock != null -> targetBlock.topMinute to targetBlock.heightMinutes
        status.current != null -> status.current.course.interval().let { (s, e) ->
            val top = axisMinute(s)
            top to (axisMinute(e) - top).coerceAtLeast(30f)
        }
        status.next != null -> status.next.course.interval().let { (s, e) ->
            val top = axisMinute(s)
            top to (axisMinute(e) - top).coerceAtLeast(30f)
        }
        else -> axisMinute(nowTime).coerceAtLeast(0f) to 45f
    }
    val topPx = targetTopMinute * scale * densityPxPerDp + 6f * densityPxPerDp
    val bottomPx = topPx + targetHeightMinutes * scale * densityPxPerDp
    val visibleHeightPx = (viewportHeightPx - bottomClearancePx).coerceAtLeast(1)
    if (viewportHeightPx > 0 && bottomPx <= visibleHeightPx - 12f * densityPxPerDp) {
        return 0
    }
    val headRoomPx = if (viewportHeightPx > 0) {
        (viewportHeightPx * 0.22f).coerceIn(28f * densityPxPerDp, 120f * densityPxPerDp)
    } else {
        56f * densityPxPerDp
    }
    return (topPx - headRoomPx).roundToInt().coerceAtLeast(0)
}

@Immutable
internal data class ScheduleScaleTypography(
    val scalePercent: Int,
    val titleFontSizeSp: Float,
    val placeFontSizeSp: Float,
    val lineHeightFactor: Float,
    val titleMaxLines: Int,
    val placeMaxLines: Int,
    val axisNumberSp: Float,
    val axisTimeSp: Float,
    val axisWidthDp: Float,
    val headerWeekdaySp: Float,
    val headerDateSp: Float,
    val cardHorizontalPaddingDp: Float,
    val cardVerticalPaddingDp: Float,
    val cardMarginDp: Float,
)

internal fun resolveScheduleScaleTypography(uiScalePercent: Int): ScheduleScaleTypography = when {
    uiScalePercent <= 95 -> ScheduleScaleTypography(
        scalePercent = uiScalePercent,
        titleFontSizeSp = 14.5f,
        placeFontSizeSp = 11.8f,
        lineHeightFactor = 1.15f,
        titleMaxLines = 4,
        placeMaxLines = 3,
        axisNumberSp = 11.0f,
        axisTimeSp = 8.8f,
        axisWidthDp = 28f,
        headerWeekdaySp = 12.5f,
        headerDateSp = 11.2f,
        cardHorizontalPaddingDp = 2.0f,
        cardVerticalPaddingDp = 2.5f,
        cardMarginDp = 1.2f,
    )
    uiScalePercent <= 104 -> ScheduleScaleTypography(
        scalePercent = uiScalePercent,
        titleFontSizeSp = 13.5f,
        placeFontSizeSp = 11.0f,
        lineHeightFactor = 1.14f,
        titleMaxLines = 5,
        placeMaxLines = 3,
        axisNumberSp = 10.5f,
        axisTimeSp = 8.2f,
        axisWidthDp = 27f,
        headerWeekdaySp = 12.0f,
        headerDateSp = 10.6f,
        cardHorizontalPaddingDp = 1.8f,
        cardVerticalPaddingDp = 2.2f,
        cardMarginDp = 1.0f,
    )
    uiScalePercent <= 114 -> ScheduleScaleTypography(
        scalePercent = uiScalePercent,
        titleFontSizeSp = 12.4f,
        placeFontSizeSp = 10.0f,
        lineHeightFactor = 1.13f,
        titleMaxLines = 5,
        placeMaxLines = 4,
        axisNumberSp = 9.8f,
        axisTimeSp = 7.6f,
        axisWidthDp = 26f,
        headerWeekdaySp = 11.2f,
        headerDateSp = 10.0f,
        cardHorizontalPaddingDp = 1.5f,
        cardVerticalPaddingDp = 2.0f,
        cardMarginDp = 0.9f,
    )
    else -> ScheduleScaleTypography(
        scalePercent = uiScalePercent,
        titleFontSizeSp = 11.4f,
        placeFontSizeSp = 9.2f,
        lineHeightFactor = 1.12f,
        titleMaxLines = 6,
        placeMaxLines = 4,
        axisNumberSp = 9.0f,
        axisTimeSp = 7.0f,
        axisWidthDp = 25f,
        headerWeekdaySp = 10.5f,
        headerDateSp = 9.4f,
        cardHorizontalPaddingDp = 1.2f,
        cardVerticalPaddingDp = 1.8f,
        cardMarginDp = 0.8f,
    )
}

@Composable
internal fun SchedulePage(
    courses: List<Course>,
    semester: LocalDate,
    status: CourseStatus,
    appearanceSnapshot: String,
    colors: Map<String, String>,
    uiScalePercent: Int = DEFAULT_UI_SCALE_PERCENT,
    isActive: Boolean = true,
    refreshing: Boolean = false,
    refreshRevision: Int = 0,
    draftState: ScheduleDraftState,
    contentPadding: PaddingValues,
    onOpenStatus: (heroKey: String) -> Unit,
    onOpenLesson: (Course, heroKey: String) -> Unit,
    onOpenDay: (LocalDate, heroKey: String) -> Unit,
    onRoutineChange: (Course, String) -> Unit,
    onScaleCommit: (Float) -> Unit,
    onRefresh: () -> Unit,
    onAddCustomCourse: (Course, (String?) -> Unit) -> Unit,
    syncNotice: String? = null,
    syncNoticeIsError: Boolean = false,
    onDismissSyncNotice: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var savedMode by rememberSaveable { mutableIntStateOf(0) }
    val mode = if (savedMode == 2) 2 else 0
    var showAddCustomSheet by rememberSaveable { mutableStateOf(false) }
    var openScrollTrigger by remember { mutableIntStateOf(0) }

    val appearance = remember(appearanceSnapshot) {
        runCatching { JSONObject(appearanceSnapshot) }.getOrElse { JSONObject() }
    }
    val storedCardHeight = appearance.optDouble("cardHeight", 60.0).toFloat().coerceIn(24f, 160f)
    var cardHeight by remember(storedCardHeight) { mutableFloatStateOf(storedCardHeight) }
    val scale = cardHeight / 60f

    val weekIndex = remember(courses) { WeekCourseIndex(courses) }
    val baseBodyStyle = XachetTypeTokens.ScheduleGridText
    val scaleTypography = remember(uiScalePercent) { resolveScheduleScaleTypography(uiScalePercent) }
    val cardStyle = remember(appearanceSnapshot, baseBodyStyle, scaleTypography) {
        WeekCardStyle(appearance, baseBodyStyle, scaleTypography)
    }
    val cardColors = remember(courses, colors) { resolveWeekColors(courses, colors) }
    val draftBarFallback = MaterialTheme.colorScheme.primaryContainer
    SideEffect {
        if (isActive) {
            draftState.style = ScheduleDraftStyle(
                cardStyle.radiusDp.dp,
                contentPadding.calculateBottomPadding(),
                cardStyle.title,
                cardColors,
                draftBarFallback,
            )
        }
    }
    val textMeasurer = rememberTextMeasurer()
    val blockLayoutCache = remember(cardStyle, textMeasurer) {
        CourseBlockLayoutCache(cardStyle, textMeasurer)
    }
    val normalAxisPaints = rememberTimeAxisPaints(scaleTypography)
    val staggeredAxisPaints = rememberTimeAxisPaints(scaleTypography)
    val dateHeaderPaints = rememberWeekHeaderPaints(textMeasurer, scaleTypography)

    val currentWeek = remember(semester) {
        CourseClock.week(LocalDate.now(), semester).coerceIn(1, MAX_WEEKS)
    }
    val weeksPerPage = if (landscape) 2 else 1
    val weekPager = rememberPagerState(
        initialPage = (currentWeek - 1) / weeksPerPage,
        pageCount = { MAX_WEEKS / weeksPerPage },
    )
    val monthStart = remember(semester) { YearMonth.from(semester) }
    val pullState = rememberPullToRefreshState()
    val pinchScaleModifier = if (mode == 0) {
        Modifier.pointerInput(storedCardHeight) {
            awaitEachGesture {
                do {
                    val event = awaitPointerEvent()
                    if (event.changes.count { it.pressed } >= 2) {
                        val zoom = event.calculateZoom()
                        if (zoom != 1f) {
                            val next = (cardHeight * zoom).coerceIn(28f, 140f)
                            if (next != cardHeight) {
                                cardHeight = next
                            }
                            event.changes.forEach { it.consume() }
                        }
                    }
                } while (event.changes.any { it.pressed })
            }
        }
    } else {
        Modifier
    }

    // Commit scaled card height smoothly after user pauses pinch adjustment
    LaunchedEffect(cardHeight) {
        if (cardHeight != storedCardHeight) {
            kotlinx.coroutines.delay(450L)
            onScaleCommit(cardHeight)
        }
    }

    LaunchedEffect(syncNotice, syncNoticeIsError) {
        if (syncNotice != null && !syncNoticeIsError) {
            kotlinx.coroutines.delay(4000L)
            onDismissSyncNotice()
        }
    }

    LaunchedEffect(isActive) {
        if (!isActive) {
            draftState.draft = null
            draftState.savingCourseId = null
        } else {
            if (mode == 0) {
                val targetPage = (currentWeek - 1) / weeksPerPage
                if (weekPager.currentPage != targetPage) {
                    weekPager.scrollToPage(targetPage)
                }
            }
            openScrollTrigger++
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                ScheduleTopBar(
                    mode = mode,
                    landscape = landscape,
                    weeksPerPage = weeksPerPage,
                    currentWeek = currentWeek,
                    semester = semester,
                    weekPager = weekPager,
                    status = status,
                    isActive = isActive,
                    onOpenStatus = onOpenStatus,
                    onJumpToToday = {
                        scope.launch {
                            weekPager.animateScrollToPage((currentWeek - 1) / weeksPerPage)
                        }
                    },
                    onAddCourse = { showAddCustomSheet = true },
                )
                ExpressiveConnectedToggleRow(
                    options = listOf("周视图", "学期视图"),
                    selectedIndex = mode / 2,
                    onSelect = { savedMode = it * 2 },
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp),
                )
                AnimatedVisibility(
                    visible = syncNotice != null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    syncNotice?.let { notice ->
                        ExpressiveMessageBanner(
                            message = notice,
                            isError = syncNoticeIsError,
                            onDismiss = onDismissSyncNotice,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        },
    ) { topPadding ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = onRefresh,
            state = pullState,
            indicator = {
                PullToRefreshDefaults.LoadingIndicator(
                    state = pullState,
                    isRefreshing = refreshing,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(top = topPadding.calculateTopPadding())
                .then(pinchScaleModifier),
        ) {
            val bottomClearance = contentPadding.calculateBottomPadding() + 16.dp
            val motionScheme = MaterialTheme.motionScheme

            BoxWithConstraints(
                modifier = Modifier.fillMaxSize(),
            ) {
                val viewportWidth = maxWidth
                val viewportHeight = maxHeight

                AnimatedContent(
                    targetState = mode,
                    transitionSpec = { ExpressiveMotion.sharedAxisTransform(motionScheme) },
                    modifier = Modifier.fillMaxSize(),
                    label = "ScheduleViewMode",
                ) { currentMode ->
                    when (currentMode) {
                        0 -> HorizontalPager(
                            state = weekPager,
                            key = { "week-$it-$weeksPerPage" },
                            beyondViewportPageCount = 1,
                            modifier = Modifier.fillMaxSize(),
                        ) { pageIndex ->
                            if (landscape) {
                                val paneWidth = ((viewportWidth - 24.dp) * 0.5f).coerceAtLeast(160.dp)
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    repeat(2) { offset ->
                                        val week = pageIndex * 2 + offset + 1
                                        WeekGrid(
                                            page = weekIndex[week],
                                            semester = semester,
                                            week = week,
                                            status = status,
                                            scrollTrigger = if (week == currentWeek) openScrollTrigger else 0,
                                            availableWidth = paneWidth,
                                            style = cardStyle,
                                            cardColors = cardColors,
                                            scaleTypography = scaleTypography,
                                            layoutCache = blockLayoutCache,
                                            normalAxis = normalAxisPaints,
                                            staggeredAxis = staggeredAxisPaints,
                                            dateHeader = dateHeaderPaints,
                                            scale = scale,
                                            bottomClearance = bottomClearance,
                                            modifier = Modifier.weight(1f),
                                            draftState = draftState,
                                            enableDraft = isActive && mode == 0 && !showAddCustomSheet,
                                            onCourse = onOpenLesson,
                                        )
                                    }
                                }
                            } else {
                                val week = pageIndex + 1
                                WeekGrid(
                                    page = weekIndex[week],
                                    semester = semester,
                                    week = week,
                                    status = status,
                                    scrollTrigger = if (week == currentWeek) openScrollTrigger else 0,
                                    availableWidth = viewportWidth,
                                    style = cardStyle,
                                    cardColors = cardColors,
                                    scaleTypography = scaleTypography,
                                    layoutCache = blockLayoutCache,
                                    normalAxis = normalAxisPaints,
                                    staggeredAxis = staggeredAxisPaints,
                                    dateHeader = dateHeaderPaints,
                                    scale = scale,
                                    bottomClearance = bottomClearance,
                                    modifier = Modifier.fillMaxSize(),
                                    draftState = draftState,
                                    enableDraft = isActive && mode == 0 && !showAddCustomSheet,
                                    onCourse = onOpenLesson,
                                )
                            }
                        }

                        else -> {
                            val dateStyle = MaterialTheme.typography.labelSmall.tabular()
                            val dateSize = remember(textMeasurer, dateStyle) {
                                textMeasurer.measure("88", dateStyle.copy(fontWeight = FontWeight.Black)).size
                            }
                            val density = LocalDensity.current
                            val (cellWidth, minCellHeight) = with(density) {
                                (dateSize.width.toDp() + 4.dp) to (dateSize.height.toDp() + 4.dp)
                            }
                            val overviewColumns = ((viewportWidth - 22.dp) / (cellWidth * 7 + 30.dp))
                                .toInt().coerceIn(1, if (landscape) 3 else 2)
                            val semesterRows = (6 + overviewColumns - 1) / overviewColumns
                            val availableHeight = (viewportHeight - bottomClearance - 16.dp).coerceAtLeast(240.dp)
                            val cellHeight = (((availableHeight - 10.dp * (semesterRows - 1)) / semesterRows - 56.dp) / 6)
                                .coerceIn(minCellHeight, maxOf(34.dp, minCellHeight))

                            LazyVerticalGrid(
                                columns = GridCells.Fixed(overviewColumns),
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 8.dp,
                                    bottom = bottomClearance,
                                ),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(6, key = { "semester-$it-$refreshRevision" }) { index ->
                                    MonthGrid(
                                        weekIndex = weekIndex,
                                        semester = semester,
                                        month = monthStart.plusMonths(index.toLong()),
                                        cellHeight = cellHeight,
                                        dateStyle = dateStyle,
                                        onDay = onOpenDay,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddCustomSheet) {
        val activeWeek = (weekPager.currentPage * weeksPerPage + 1).coerceIn(1, MAX_WEEKS)
        CustomCourseEditorSheet(
            courses = courses,
            initialWeek = activeWeek,
            initialCourse = null,
            onDismiss = { showAddCustomSheet = false },
            onConfirm = onAddCustomCourse,
        )
    }
}

/** Isolated top app bar so pager currentPage changes during swipes never recompose SchedulePage grids. */
@Composable
private fun ScheduleTopBar(
    mode: Int,
    landscape: Boolean,
    weeksPerPage: Int,
    currentWeek: Int,
    semester: LocalDate,
    weekPager: PagerState,
    status: CourseStatus,
    isActive: Boolean,
    onOpenStatus: (heroKey: String) -> Unit,
    onJumpToToday: () -> Unit,
    onAddCourse: () -> Unit,
) {
    val displayedWeekStart = weekPager.currentPage * weeksPerPage + 1
    val targetWeekPage = (currentWeek - 1) / weeksPerPage
    val isCurrentTarget = mode != 0 || targetWeekPage == weekPager.currentPage

    val topTitle = when (mode) {
        0 -> if (landscape) "第 $displayedWeekStart–${displayedWeekStart + 1} 周" else "第 $displayedWeekStart 周"
        else -> "学期总览"
    }
    val titleUnitCount = topTitle.count { !it.isWhitespace() }
    val bounceProgress = remember { Animatable(0f) }
    val settledPage = weekPager.settledPage
    var previousPage by remember { mutableIntStateOf(settledPage) }
    LaunchedEffect(settledPage, targetWeekPage, mode, isActive) {
        val returned = previousPage != targetWeekPage && settledPage == targetWeekPage
        previousPage = settledPage
        bounceProgress.snapTo(0f)
        if (isActive && mode == 0 && returned) {
            bounceProgress.animateTo(1f, tween(weekTitleDuration(titleUnitCount), easing = LinearEasing))
        }
    }

    val weekMonday = remember(semester, displayedWeekStart) {
        semester.plusWeeks((displayedWeekStart - 1).toLong())
    }
    val weekSunday = remember(weekMonday, weeksPerPage) {
        weekMonday.plusDays((weeksPerPage * 7 - 1).toLong())
    }

    TopAppBar(
        title = {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clearAndSetSemantics {
                        text = AnnotatedString(topTitle)
                    },
                ) {
                    var unitCursor = 0
                    topTitle.forEach { ch ->
                        if (ch.isWhitespace()) {
                            Spacer(Modifier.width(4.dp))
                        } else {
                            val unitIndex = unitCursor++
                            RollingNumberText(
                                text = ch.toString(),
                                style = MaterialTheme.typography.titleLargeEmphasized,
                                maxLines = 1,
                                animateSize = false,
                                modifier = Modifier.graphicsLayer {
                                    val s = if (mode == 0 && isCurrentTarget) {
                                        computeCharBounceScale(bounceProgress.value, unitIndex, titleUnitCount)
                                    } else 1f
                                    scaleX = s
                                    scaleY = s
                                    translationY = -(s - 1f) * 14.dp.toPx()
                                },
                            )
                        }
                    }
                }
                if (mode == 0) {
                    RollingNumberText(
                        text = "${weekMonday.monthValue}.${weekMonday.dayOfMonth}–" +
                            "${weekSunday.monthValue}.${weekSunday.dayOfMonth}" +
                            if (isCurrentTarget) " · 本周" else "",
                        style = XachetTypeTokens.CondensedMeta,
                        color = if (isCurrentTarget) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        animateSize = false,
                    )
                }
            }
        },
        actions = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val statusBgColor = when {
                    status.current != null -> MaterialTheme.colorScheme.primaryContainer
                    status.next != null -> MaterialTheme.colorScheme.secondaryContainer
                    else -> MaterialTheme.colorScheme.surfaceContainerHigh
                }
                Surface(
                    onClick = { onOpenStatus("schedule-status") },
                    shape = MaterialTheme.shapes.large,
                    color = statusBgColor,
                    contentColor = when {
                        status.current != null -> MaterialTheme.colorScheme.onPrimaryContainer
                        status.next != null -> MaterialTheme.colorScheme.onSecondaryContainer
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier
                        .padding(end = 4.dp)
                        .heroFlightSource(
                            key = "schedule-status",
                            containerColor = statusBgColor,
                            cornerDp = 16f,
                        ),
                ) {
                    val active = status.current
                    val next = status.next
                    Box(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                        if (active != null) {
                            LiveCourseCountdownText(
                                end = active.end,
                                style = XachetTypeTokens.PillStatus,
                            )
                        } else {
                            RollingNumberText(
                                text = when {
                                    next != null -> next.nextTimeLabel()
                                    status.completed -> "今日 ${status.today.size} 节"
                                    else -> "无课"
                                },
                                style = XachetTypeTokens.PillStatus,
                                maxLines = 1,
                                animateSize = false,
                            )
                        }
                    }
                }
                AnimatedVisibility(
                    visible = !isCurrentTarget,
                    enter = expandHorizontally(
                        animationSpec = spring(dampingRatio = 0.86f, stiffness = 700f),
                        expandFrom = Alignment.CenterHorizontally,
                    ) + scaleIn(
                        initialScale = 0.72f,
                        animationSpec = spring(dampingRatio = 0.78f, stiffness = 820f),
                    ) + fadeIn(animationSpec = tween(120)),
                    exit = shrinkHorizontally(
                        animationSpec = spring(dampingRatio = 0.94f, stiffness = 700f),
                        shrinkTowards = Alignment.CenterHorizontally,
                    ) + scaleOut(
                        targetScale = 0.72f,
                        animationSpec = spring(dampingRatio = 0.94f, stiffness = 820f),
                    ) + fadeOut(animationSpec = tween(90)),
                ) {
                    TextButton(
                        onClick = onJumpToToday,
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Rounded.Today, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "本周",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Clip,
                        )
                    }
                }
                IconButton(
                    onClick = onAddCourse,
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "添加自定义课程")
                }
            }
        },
        windowInsets = WindowInsets.statusBars,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    )
}

private data class CourseBlockLayoutKey(
    val title: String,
    val place: String,
    val exam: Boolean,
    val widthPx: Int,
    val heightPx: Int,
)

/**
 * Shared text-layout cache across all 60 week pages so swiping horizontally reuses shaped glyph runs.
 */
private class CourseBlockLayoutCache(
    private val style: WeekCardStyle,
    private val textMeasurer: TextMeasurer,
) {
    private val cache = object : LinkedHashMap<CourseBlockLayoutKey, List<TextLayoutResult>>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CourseBlockLayoutKey, List<TextLayoutResult>>) = size > 256
    }

    fun measureOrGet(course: Course, widthPx: Int, heightPx: Int): List<TextLayoutResult> {
        if (widthPx <= 0 || heightPx <= 0) return emptyList()
        val key = CourseBlockLayoutKey(course.title, course.place, course.exam != null, widthPx, heightPx)
        return cache.getOrPut(key) {
            val display = if (course.exam == null || "考试" in course.title) course else course.copy(title = "考试 · ${course.title}")
            val totalHeight = heightPx.toFloat()
            var chosen = measureAttempt(display, widthPx, totalHeight, fontStep = 1.0f, extraLines = 0)
            if (!chosen.second) {
                for ((step, extra) in listOf(0.92f to 1, 0.85f to 2, 0.78f to 3)) {
                    chosen = measureAttempt(display, widthPx, totalHeight, fontStep = step, extraLines = extra)
                    if (chosen.second) break
                }
            }
            // Prefer the actual subject over an ellipsized "考试" prefix in narrow lanes.
            if (!chosen.second && display !== course) {
                chosen = measureAttempt(course, widthPx, totalHeight, fontStep = 0.78f, extraLines = 3)
            }
            chosen.first
        }
    }

    private fun measureAttempt(
        course: Course,
        widthPx: Int,
        totalHeight: Float,
        fontStep: Float,
        extraLines: Int,
    ): Pair<List<TextLayoutResult>, Boolean> {
        val titleStyle = if (fontStep == 1f) {
            style.title
        } else {
            style.title.copy(
                fontSize = style.title.fontSize * fontStep,
                lineHeight = style.title.lineHeight * fontStep,
            )
        }
        val placeStyle = if (fontStep == 1f) {
            style.place
        } else {
            style.place.copy(
                fontSize = style.place.fontSize * fontStep,
                lineHeight = style.place.lineHeight * fontStep,
            )
        }
        val maxTitleLines = (style.titleLines + extraLines).coerceAtMost(12)
        val maxPlaceLines = (style.placeLines + extraLines).coerceAtMost(8)

        val placeProbe = if (course.place.isNotBlank()) {
            textMeasurer.measure(
                text = AnnotatedString(course.place),
                style = placeStyle,
                overflow = TextOverflow.Ellipsis,
                maxLines = maxPlaceLines,
                constraints = Constraints(maxWidth = widthPx),
            )
        } else {
            null
        }
        val reservedPlaceHeight = if (placeProbe != null) {
            minOf(placeProbe.size.height.toFloat(), totalHeight * 0.45f)
        } else {
            0f
        }
        val layouts = ArrayList<TextLayoutResult>(2)
        var usedHeight = 0f
        var allComplete = true

        if (course.title.isNotBlank()) {
            val availableForTitle = (totalHeight - reservedPlaceHeight).coerceAtLeast(0f)
            val titleProbe = textMeasurer.measure(
                text = AnnotatedString(course.title),
                style = titleStyle,
                overflow = TextOverflow.Ellipsis,
                maxLines = maxTitleLines,
                constraints = Constraints(maxWidth = widthPx),
            )
            var wholeTitleLines = 0
            for (i in 0 until titleProbe.lineCount) {
                if (titleProbe.getLineBottom(i) <= availableForTitle) {
                    wholeTitleLines++
                } else {
                    break
                }
            }
            if (wholeTitleLines == 0 && titleProbe.lineCount > 0 && titleProbe.getLineBottom(0) <= totalHeight) {
                wholeTitleLines = 1
            }
            if (titleProbe.hasVisualOverflow || wholeTitleLines < titleProbe.lineCount) {
                allComplete = false
            }
            val titleLayout = when {
                wholeTitleLines == 0 -> null
                wholeTitleLines == titleProbe.lineCount -> titleProbe
                else -> textMeasurer.measure(
                    text = AnnotatedString(course.title),
                    style = titleStyle,
                    overflow = TextOverflow.Ellipsis,
                    maxLines = wholeTitleLines,
                    constraints = Constraints(maxWidth = widthPx),
                )
            }
            if (titleLayout != null) {
                layouts += titleLayout
                usedHeight += titleLayout.size.height.toFloat()
            }
        }

        if (placeProbe != null) {
            val remaining = (totalHeight - usedHeight).coerceAtLeast(0f)
            var wholePlaceLines = 0
            for (i in 0 until placeProbe.lineCount) {
                if (placeProbe.getLineBottom(i) <= remaining) {
                    wholePlaceLines++
                } else {
                    break
                }
            }
            if (placeProbe.hasVisualOverflow || wholePlaceLines < placeProbe.lineCount) {
                allComplete = false
            }
            val placeLayout = when {
                wholePlaceLines == 0 -> null
                wholePlaceLines == placeProbe.lineCount -> placeProbe
                else -> textMeasurer.measure(
                    text = AnnotatedString(course.place),
                    style = placeStyle,
                    overflow = TextOverflow.Ellipsis,
                    maxLines = wholePlaceLines,
                    constraints = Constraints(maxWidth = widthPx),
                )
            }
            if (placeLayout != null) {
                layouts += placeLayout
            }
        }

        return layouts to allComplete
    }
}

@Composable
private fun WeekGrid(
    page: WeekCoursePage,
    semester: LocalDate,
    week: Int,
    status: CourseStatus,
    scrollTrigger: Int,
    availableWidth: Dp,
    style: WeekCardStyle,
    cardColors: Map<String, Color>,
    scaleTypography: ScheduleScaleTypography,
    layoutCache: CourseBlockLayoutCache,
    normalAxis: TimeAxisPaints,
    staggeredAxis: TimeAxisPaints,
    dateHeader: WeekHeaderPaints,
    scale: Float,
    bottomClearance: Dp,
    modifier: Modifier = Modifier,
    draftState: ScheduleDraftState,
    enableDraft: Boolean,
    onCourse: (Course, heroKey: String) -> Unit,
) {
    val density = LocalDensity.current
    val fontScale = density.fontScale
    val layoutScale = ((fontScale - 1f) * 0.55f + 1f).coerceAtLeast(1f)
    val verticalScroll = rememberScrollState()
    val daysHorizontalScroll = rememberScrollState()
    val mondayDate = remember(semester, week) { semester.plusWeeks((week - 1).toLong()) }
    val today = remember { LocalDate.now() }
    val todayIndex = remember(mondayDate, today) {
        val diff = ChronoUnit.DAYS.between(mondayDate, today).toInt()
        if (diff in 0..6) diff else -1
    }
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var appliedScrollTrigger by remember { mutableIntStateOf(0) }

    LaunchedEffect(scrollTrigger, viewportHeightPx) {
        if (scrollTrigger > appliedScrollTrigger && viewportHeightPx > 0) {
            if (verticalScroll.maxValue == Int.MAX_VALUE) {
                withFrameNanos {}
            }
            val targetPx = computeScheduleTargetScrollPx(
                status = status,
                page = page,
                todayDayIndex = todayIndex,
                scale = scale,
                densityPxPerDp = density.density,
                viewportHeightPx = viewportHeightPx,
                bottomClearancePx = with(density) { bottomClearance.roundToPx() },
            )
            appliedScrollTrigger = scrollTrigger
            verticalScroll.scrollTo(targetPx.coerceIn(0, verticalScroll.maxValue))
        }
    }

    val dividerColor = MaterialTheme.colorScheme.outlineVariant
    val todayColumnHighlight = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
    val staggeredStrokeColor = MaterialTheme.colorScheme.primary

    val axisWidth = (scaleTypography.axisWidthDp * layoutScale.coerceIn(1f, 1.4f)).dp
    val dayWidth = ((availableWidth - axisWidth * 2) / 7).coerceAtLeast(
        if (fontScale >= 1.2f) (48f * fontScale).dp else 0.dp,
    )

    Column(modifier = modifier.fillMaxSize().graphicsLayer {}) {
            if (fontScale >= 1.2f) {
                Text(
                    text = "第 $week 周 · 左右滑动查看日期",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                )
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                Spacer(Modifier.width(axisWidth))
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(daysHorizontalScroll, enabled = fontScale >= 1.2f),
                ) {
                    WeekDateHeader(
                        date = mondayDate,
                        todayIndex = todayIndex,
                        dayWidth = dayWidth,
                        style = dateHeader,
                    )
                }
                Spacer(Modifier.width(axisWidth))
            }
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { viewportHeightPx = it.height }
                    .verticalScroll(verticalScroll)
                    .padding(top = 6.dp, bottom = bottomClearance),
            ) {
                TimeAxis(staggered = false, scale = scale, paints = normalAxis, axisWidth = axisWidth)
                val softDividerColor = remember(dividerColor) { dividerColor.copy(alpha = 0.45f) }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(daysHorizontalScroll, enabled = fontScale >= 1.2f)
                        .scheduleDraftGesture(draftState, enableDraft, week, dayWidth, scale, style.margin)
                        .drawWithCache {
                            val minorStroke = 0.4.dp.toPx()
                            val majorStroke = 0.6.dp.toPx()
                            val dayW = dayWidth.toPx()
                            val minorY = FloatArray(ScheduleSectionIndices.size) { idx ->
                                (axisMinute(LessonTimes.start(ScheduleSectionIndices[idx], false)) * scale).dp.toPx()
                            }
                            val majorY = FloatArray(SchedulePairIndices.size) { idx ->
                                (axisMinute(LessonTimes.end(SchedulePairIndices[idx], false)) * scale).dp.toPx()
                            }
                            onDrawBehind {
                                if (todayIndex in 0..6) {
                                    drawRect(
                                        color = todayColumnHighlight,
                                        topLeft = Offset(dayW * todayIndex, 0f),
                                        size = androidx.compose.ui.geometry.Size(dayW, size.height),
                                    )
                                }
                                for (i in minorY.indices) {
                                    val y = minorY[i]
                                    drawLine(
                                        color = softDividerColor,
                                        start = Offset(0f, y),
                                        end = Offset(size.width, y),
                                        strokeWidth = minorStroke,
                                    )
                                }
                                for (i in majorY.indices) {
                                    val y = majorY[i]
                                    drawLine(
                                        color = dividerColor,
                                        start = Offset(0f, y),
                                        end = Offset(size.width, y),
                                        strokeWidth = majorStroke,
                                    )
                                }
                            }
                        },
                ) {
                    repeat(7) { day ->
                        Box(
                            modifier = Modifier
                                .width(dayWidth)
                                .height((WeekAxisHeightMinutes * scale).dp),
                        ) {
                            page.days[day].forEach { block ->
                                val course = block.course
                                if (course.isCustom && draftState.savingCourseId == course.id) return@forEach
                                val heroKey = remember(week, course.id, course.weekday, course.first, course.title) {
                                    "schedule-course-$week-${course.id}-${course.weekday}-${course.first}-${course.title.hashCode()}"
                                }
                                androidx.compose.runtime.key(course.id, course.weekday, course.first, course.title, course.routine) {
                                    val top = block.topMinute * scale
                                    val height = block.heightMinutes * scale
                                    val cardColor = if (course.exam != null) Color(0xFFAC405B) else cardColors.getValue(course.title)
                                    val laneWidth = dayWidth / block.laneCount
                                    val split = block.laneCount > 1

                                    Box(
                                        modifier = Modifier
                                            .offset(x = laneWidth * block.lane, y = top.dp)
                                            .width(laneWidth)
                                            .padding(horizontal = if (split) 0.5.dp else style.margin)
                                            .height(height.dp)
                                            .heroFlightSource(
                                                key = heroKey,
                                                containerColor = cardColor,
                                                cornerDp = style.radiusDp,
                                                parallelCourse = course,
                                            )
                                            .clip(style.shape)
                                            .background(cardColor, style.shape)
                                            .then(
                                                if (course.staggered) {
                                                    Modifier.border(1.5.dp, staggeredStrokeColor, style.shape)
                                                } else {
                                                    Modifier
                                                },
                                            )
                                            .semantics {
                                                contentDescription = course.exam?.let { exam ->
                                                    "考试，${course.title}，${course.place}，${exam.start.toLocalTime()}至${exam.end.toLocalTime()}"
                                                } ?: "${if (course.isExperiment) "实验课，" else ""}${course.title}，${course.place}，第${course.first}至${course.last}节"
                                            }
                                            .clickable { onCourse(course, heroKey) }
                                            .padding(horizontal = if (split) 0.5.dp else style.cardHorizontalPadding, vertical = style.cardVerticalPadding)
                                            .drawWithCache {
                                                val width = size.width.toInt().coerceAtLeast(0)
                                                val heightPx = size.height.toInt().coerceAtLeast(0)
                                                val layouts = layoutCache.measureOrGet(course, width, heightPx)
                                                onDrawBehind {
                                                    var y = 0f
                                                    for (layout in layouts) {
                                                        drawText(layout, topLeft = Offset(0f, y))
                                                        y += layout.size.height
                                                    }
                                                }
                                            },
                                    )
                                }
                            }
                        }
                    }
                }
                TimeAxis(staggered = true, scale = scale, paints = staggeredAxis, axisWidth = axisWidth)
            }
        }
}

@Immutable
private class WeekCardStyle(
    appearance: JSONObject,
    defaults: TextStyle,
    scaleTypography: ScheduleScaleTypography,
) {
    private val titleScaleFactor = if (appearance.has("TitleFontSize")) {
        (appearance.optDouble("TitleFontSize", 14.0).toFloat() / 14f).coerceIn(0.75f, 1.6f)
    } else {
        1f
    }
    private val placeScaleFactor = if (appearance.has("PlaceFontSize")) {
        (appearance.optDouble("PlaceFontSize", 11.0).toFloat() / 11f).coerceIn(0.75f, 1.6f)
    } else {
        1f
    }
    val title = defaults.merge(
        courseTextStyle(
            appearance = appearance,
            prefix = "Title",
            fontSizeSp = scaleTypography.titleFontSizeSp * titleScaleFactor,
            defaultWeight = 6,
            lineHeightFactor = scaleTypography.lineHeightFactor,
        ),
    )
    val place = defaults.merge(
        courseTextStyle(
            appearance = appearance,
            prefix = "Place",
            fontSizeSp = scaleTypography.placeFontSizeSp * placeScaleFactor,
            defaultWeight = 5,
            lineHeightFactor = scaleTypography.lineHeightFactor,
        ),
    )
    val titleLines = if (appearance.has("TitleMaxLines") && appearance.optInt("TitleMaxLines", 3) !in setOf(3, 5)) {
        appearance.optInt("TitleMaxLines", scaleTypography.titleMaxLines).coerceIn(1, 30)
    } else {
        scaleTypography.titleMaxLines
    }
    val placeLines = if (appearance.has("PlaceMaxLines") && appearance.optInt("PlaceMaxLines", 5) !in setOf(4, 5)) {
        appearance.optInt("PlaceMaxLines", scaleTypography.placeMaxLines).coerceIn(1, 30)
    } else {
        scaleTypography.placeMaxLines
    }
    val cardHorizontalPadding = scaleTypography.cardHorizontalPaddingDp.dp
    val cardVerticalPadding = scaleTypography.cardVerticalPaddingDp.dp
    val margin = if (appearance.has("cardMargin") && appearance.optDouble("cardMargin", 2.0) != 2.0) {
        appearance.optDouble("cardMargin", 2.0).toFloat().coerceIn(0f, 10f).dp
    } else {
        scaleTypography.cardMarginDp.dp
    }
    val radiusDp = appearance.optDouble("cardBorderRadius", 6.0).toFloat().coerceIn(0f, 100f)
    val shape: Shape = RoundedCornerShape(radiusDp.dp)
}

private fun resolveWeekColors(courses: List<Course>, overrides: Map<String, String>): Map<String, Color> {
    val result = mutableMapOf<String, Color>()
    val regular = sortedSetOf<String>()
    for (course in courses) {
        if (course.exam != null) continue
        if (!course.isCustom) regular.add(course.title)
        overrides[course.title]?.let { parseHexColorOrNull(it) }?.let { result[course.title] = it }
    }
    var index = 0
    for (title in regular) {
        if (title !in result) result[title] = StandardCoursePalette[index++ % StandardCoursePalette.size]
    }
    // Editing one custom bar should never recolor its neighbors.
    for (course in courses) {
        if (course.isCustom) result.getOrPut(course.title) {
            StandardCoursePalette[Math.floorMod(course.title.hashCode(), StandardCoursePalette.size)]
        }
    }
    return result
}

private fun courseTextStyle(
    appearance: JSONObject,
    prefix: String,
    fontSizeSp: Float,
    defaultWeight: Int,
    lineHeightFactor: Float,
): TextStyle {
    val color = parseHexColor(appearance.optString("${prefix}TextColor", "#FFFFFFFF"), Color.White)
    return TextStyle(
        fontSize = fontSizeSp.sp,
        lineHeight = (fontSizeSp * lineHeightFactor).sp,
        letterSpacing = 0.sp,
        color = color,
        fontWeight = FontWeight(appearance.optInt("${prefix}FontWeight", defaultWeight).coerceIn(1, 9) * 100),
    )
}

private class WeekHeaderPaints(
    val weekday: Paint,
    val weekdayToday: Paint,
    val date: Paint,
    val dateToday: Paint,
    val weekdayBaseline: Float,
    val dateBaseline: Float,
    val height: Int,
)

@Composable
private fun rememberWeekHeaderPaints(
    measurer: TextMeasurer,
    scaleTypography: ScheduleScaleTypography,
): WeekHeaderPaints {
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val primary = MaterialTheme.colorScheme.primary
    val density = LocalDensity.current
    val context = LocalContext.current
    val weekdayStyle = MaterialTheme.typography.labelMedium.copy(fontSize = scaleTypography.headerWeekdaySp.sp)
    val dateStyle = MaterialTheme.typography.labelSmall.tabular().copy(fontSize = scaleTypography.headerDateSp.sp)
    val weekdayFace = remember(context) {
        buildScheduleCanvasTypeface(context, weight = 520, width = 100f, roundness = 60f, opticalSize = 12f)
    }
    val dateFace = remember(context) {
        buildScheduleCanvasTypeface(context, weight = 640, width = 90f, roundness = 54f, opticalSize = 11f)
    }

    return remember(onSurface, onSurfaceVariant, primary, density, weekdayStyle, dateStyle, weekdayFace, dateFace, measurer) {
        fun paint(style: TextStyle, color: Color) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.toArgb()
            textSize = with(density) { style.fontSize.toPx() }
            typeface = if (style == dateStyle) dateFace else weekdayFace
            textAlign = Paint.Align.CENTER
            isSubpixelText = true
            fontFeatureSettings = style.fontFeatureSettings
        }
        val weekdayMeasured = measurer.measure(AnnotatedString("一"), weekdayStyle, maxLines = 1)
        val dateMeasured = measurer.measure(AnnotatedString("1/1"), dateStyle, maxLines = 1)
        WeekHeaderPaints(
            weekday = paint(weekdayStyle, onSurface),
            weekdayToday = paint(weekdayStyle.copy(fontWeight = FontWeight.Bold), primary),
            date = paint(dateStyle, onSurfaceVariant),
            dateToday = paint(dateStyle.copy(fontWeight = FontWeight.SemiBold), primary),
            weekdayBaseline = weekdayMeasured.firstBaseline,
            dateBaseline = weekdayMeasured.size.height + dateMeasured.firstBaseline,
            height = weekdayMeasured.size.height + dateMeasured.size.height + 4,
        )
    }
}

@Composable
private fun WeekDateHeader(
    date: LocalDate,
    todayIndex: Int,
    dayWidth: Dp,
    style: WeekHeaderPaints,
) {
    val density = LocalDensity.current
    val columnPx = with(density) { dayWidth.roundToPx() }
    val headerWidth = with(density) { (columnPx * 7).toDp() }
    val headerHeight = with(density) { style.height.toDp() }
    val todayPill = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
    val dates = remember(date) { List(7) { date.plusDays(it.toLong()).let { d -> "${d.monthValue}/${d.dayOfMonth}" } } }

    Row(
        modifier = Modifier
            .width(headerWidth)
            .height(headerHeight)
            .drawWithCache {
                onDrawBehind {
                    drawContext.canvas.nativeCanvas.apply {
                        repeat(7) { day ->
                            val isToday = day == todayIndex
                            if (isToday) {
                                drawRect(
                                    color = todayPill,
                                    topLeft = Offset(columnPx * day.toFloat(), 0f),
                                    size = androidx.compose.ui.geometry.Size(columnPx.toFloat(), size.height),
                                )
                            }
                            val center = columnPx * (day + 0.5f)
                            drawText(
                                WeekdayNames[day],
                                center,
                                style.weekdayBaseline,
                                if (isToday) style.weekdayToday else style.weekday,
                            )
                            drawText(
                                dates[day],
                                center,
                                style.dateBaseline,
                                if (isToday) style.dateToday else style.date,
                            )
                        }
                    }
                }
            },
    ) {
        repeat(7) { day ->
            Box(
                modifier = Modifier
                    .width(dayWidth)
                    .fillMaxHeight()
                    .semantics { contentDescription = "周${WeekdayNames[day]} ${dates[day]}" },
            )
        }
    }
}

private class TimeAxisPaints(val number: Paint, val time: Paint)

@Composable
private fun rememberTimeAxisPaints(scaleTypography: ScheduleScaleTypography): TimeAxisPaints {
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val density = LocalDensity.current
    val context = LocalContext.current
    val numberFace = remember(context) {
        buildScheduleCanvasTypeface(context, weight = 660, width = 90f, roundness = 64f, opticalSize = 11f)
    }
    val timeFace = remember(context) {
        buildScheduleCanvasTypeface(context, weight = 520, width = 88f, roundness = 52f, opticalSize = 10f)
    }

    return remember(onSurface, onSurfaceVariant, density, numberFace, timeFace, scaleTypography) {
        val number = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = onSurface.toArgb()
            textSize = with(density) { scaleTypography.axisNumberSp.sp.toPx() }
            typeface = numberFace
            isSubpixelText = true
            fontFeatureSettings = "tnum"
        }
        val time = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = onSurfaceVariant.toArgb()
            textSize = with(density) { scaleTypography.axisTimeSp.sp.toPx() }
            typeface = timeFace
            isSubpixelText = true
            fontFeatureSettings = "tnum"
        }
        TimeAxisPaints(number = number, time = time)
    }
}

private data class TimeAxisEntry(
    val sectionLabel: String,
    val startLabel: String,
    val endLabel: String,
    val startMinute: Float,
)

@Composable
private fun TimeAxis(
    staggered: Boolean,
    scale: Float,
    paints: TimeAxisPaints,
    axisWidth: Dp,
) {
    val labels = remember(staggered) {
        (1..11).map { section ->
            val start = LessonTimes.start(section, staggered)
            TimeAxisEntry(
                sectionLabel = section.toString(),
                startLabel = start.toString(),
                endLabel = LessonTimes.end(section, staggered).toString(),
                startMinute = axisMinute(start),
            )
        }
    }
    val description = remember(labels) {
        labels.joinToString("；") { "第${it.sectionLabel}节 ${it.startLabel}至${it.endLabel}" }
    }

    Box(
        modifier = Modifier
            .width(axisWidth)
            .height((WeekAxisHeightMinutes * scale).dp)
            .semantics { contentDescription = description }
            .drawWithCache {
                val xPad = 1.5.dp.toPx()
                val gap1 = paints.number.textSize
                val gap2 = gap1 + paints.time.textSize + 3.dp.toPx()
                val gap3 = gap1 + paints.time.textSize * 2 + 5.5.dp.toPx()
                val baseY = FloatArray(labels.size) { idx ->
                    (labels[idx].startMinute * scale).dp.toPx()
                }
                onDrawBehind {
                    val canvas = drawContext.canvas.nativeCanvas
                    for (i in labels.indices) {
                        val entry = labels[i]
                        val y = baseY[i]
                        canvas.drawText(entry.sectionLabel, xPad, y + gap1, paints.number)
                        canvas.drawText(entry.startLabel, xPad, y + gap2, paints.time)
                        canvas.drawText(entry.endLabel, xPad, y + gap3, paints.time)
                    }
                }
            },
    )
}

@Composable
private fun MonthGrid(
    weekIndex: WeekCourseIndex,
    semester: LocalDate,
    month: YearMonth,
    cellHeight: Dp,
    dateStyle: TextStyle,
    onDay: (LocalDate, heroKey: String) -> Unit,
) {
    val firstColumn = month.atDay(1).dayOfWeek.value - 1
    val counts = remember(weekIndex, semester, month) { CalendarMonthData.counts(weekIndex, semester, month) }
    val today = remember { LocalDate.now() }
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow),
    ) {
        Column(Modifier.fillMaxWidth().padding(10.dp)) {
            Text(
                text = "${month.year}年${month.monthValue}月",
                style = MaterialTheme.typography.titleSmallEmphasized,
                color = colors.onSurface,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            Row(Modifier.fillMaxWidth()) {
                WeekdayNames.forEach { weekday ->
                    Text(
                        text = weekday,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        style = dateStyle,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            repeat(6) { row ->
                Row(Modifier.fillMaxWidth().height(cellHeight)) {
                    repeat(7) { column ->
                        val day = row * 7 + column - firstColumn + 1
                        if (day !in 1..month.lengthOfMonth()) {
                            Spacer(Modifier.weight(1f))
                        } else {
                            val date = month.atDay(day)
                            val count = counts[day] ?: 0
                            val isToday = date == today
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .padding(1.dp)
                                    .clip(MaterialTheme.shapes.small)
                                    .then(if (isToday) Modifier.background(colors.primaryContainer) else Modifier)
                                    .clickable { onDay(date, "schedule-day-semester-$date") }
                                    .semantics { contentDescription = "$date，${count}节课程" },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = MonthDayLabels[day],
                                    style = dateStyle,
                                    maxLines = 1,
                                    fontWeight = when {
                                        count > 0 -> FontWeight.Black
                                        isToday -> FontWeight.Bold
                                        else -> FontWeight.Normal
                                    },
                                    color = when {
                                        isToday -> colors.onPrimaryContainer
                                        count > 0 -> colors.primary
                                        else -> colors.onSurface
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
