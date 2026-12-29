@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)

package com.pluvist.sachet.next

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberRangeSliderState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import java.time.LocalDate
import java.util.UUID
import kotlin.math.roundToInt

private val FormInset = 16.dp
private val LocationGap = 12.dp

// Reserve the trailing icon slot and OutlinedTextField insets. Fall back to two full rows when
// a long building name or a larger font would push the room label out of view.
internal fun courseRoomWidth(editorWidth: Dp, buildingText: Dp, roomLabel: Dp): Dp? {
    // Account for padding both outside and inside the section card.
    val available = editorWidth - FormInset * 4 - LocationGap
    val minimumBuilding = maxOf(138.dp, buildingText + 64.dp)
    val minimumRoom = maxOf(112.dp, roomLabel + 32.dp)
    if (available < minimumBuilding + minimumRoom) return null
    return (available * 0.4f).coerceIn(minimumRoom, available - minimumBuilding)
}

// Leave space for the focused input even in landscape or with a tall keyboard.
internal fun courseEditorScrollsAsPage(availableHeight: Dp, fontScale: Float): Boolean =
    availableHeight < 360.dp * fontScale.coerceAtLeast(1f)

private const val CustomPlaceOption = "自定义地点"
private val CourseRoutines = listOf("auto", "normal", "staggered")
private val FullRoutineLabels = listOf("自动识别", "普通作息", "错峰作息")
private val CompactRoutineLabels = listOf("自动", "普通", "错峰")

// The schedule's hero host owns motion, backdrop, and predictive back for this page.
@Composable
internal fun AddCustomCoursePage(
    courses: List<Course>,
    initialWeek: Int,
    onBack: () -> Unit,
    onSave: (Course, (String?) -> Unit) -> Unit,
) {
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    BackHandler(enabled = saving) {}
    Box(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        CustomCourseForm(
            modifier = Modifier.widthIn(max = 600.dp).fillMaxSize(),
            courses = courses,
            initialWeek = initialWeek,
            initialCourse = null,
            busy = saving,
            saveError = saveError,
            onCancel = onBack,
            onConfirm = { course ->
                if (!saving) {
                    saving = true
                    saveError = null
                    onSave(course) { error ->
                        saving = false
                        saveError = error
                        if (error == null) onBack()
                    }
                }
            },
        )
    }
}

@Composable
internal fun CustomCourseEditorDialog(
    courses: List<Course>,
    initialWeek: Int,
    initialCourse: Course?,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onConfirm: (Course, (String?) -> Unit) -> Unit,
) {
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var afterClose by remember { mutableStateOf<(() -> Unit)?>(null) }
    val busy = saving || afterClose != null

    Dialog(
        onDismissRequest = { if (!busy) afterClose = onDismiss },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnClickOutside = false,
            dismissOnBackPress = !busy,
        ),
    ) {
        val colors = MaterialTheme.colorScheme
        val lightBackground = colors.surface.luminance() > 0.5f
        val motion = MaterialTheme.motionScheme
        val view = LocalView.current
        LaunchedEffect(view, lightBackground) {
            val window = (view.parent as? DialogWindowProvider)?.window ?: return@LaunchedEffect
            window.setDimAmount(0f)
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = lightBackground
                isAppearanceLightNavigationBars = lightBackground
            }
        }
        val focus = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        val progress = remember { Animatable(0f) }
        LaunchedEffect(afterClose) {
            val finish = afterClose
            if (finish == null) {
                progress.animateTo(1f, motion.defaultEffectsSpec())
            } else {
                focus.clearFocus(force = true)
                keyboard?.hide()
                progress.animateTo(0f, motion.fastEffectsSpec())
                finish()
            }
        }
        Box(
            modifier = Modifier.fillMaxSize().graphicsLayer {
                alpha = progress.value
                translationY = (1f - progress.value) * size.height * 0.08f
            }.background(colors.surface).windowInsetsPadding(WindowInsets.safeDrawing),
            contentAlignment = Alignment.TopCenter,
        ) {
            CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
                CustomCourseForm(
                    modifier = Modifier.widthIn(max = 600.dp).fillMaxSize(),
                    courses = courses,
                    initialWeek = initialWeek,
                    initialCourse = initialCourse,
                    busy = busy,
                    saveError = saveError,
                    onCancel = { if (!busy) afterClose = onDismiss },
                    onDelete = onDelete?.let { delete -> { afterClose = { onDismiss(); delete() } } },
                    onConfirm = { course ->
                        saving = true
                        saveError = null
                        onConfirm(course) { error ->
                            if (error == null) afterClose = onDismiss
                            else {
                                saving = false
                                saveError = error
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun CourseFormSection(
    title: String,
    icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(FormInset),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.semantics(mergeDescendants = true) { heading() },
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
            }
            content()
        }
    }
}

@Composable
internal fun CustomCourseForm(
    courses: List<Course>,
    initialWeek: Int,
    initialCourse: Course?,
    onConfirm: (Course) -> Unit,
    modifier: Modifier = Modifier,
    slot: ScheduleDraftSlot? = null,
    busy: Boolean = false,
    saveError: String? = null,
    onDelete: (() -> Unit)? = null,
    onCancel: (() -> Unit)? = null,
) {
    val buildings = remember(courses) { resolveAvailableBuildings(courses) }
    val initialPlace = initialCourse?.place.orEmpty()
    val initialBuilding = remember(initialCourse, buildings) {
        if (initialCourse == null) buildings.first()
        else buildings.filter(initialPlace::startsWith).maxByOrNull(String::length) ?: CustomPlaceOption
    }

    val courseId = rememberSaveable(initialCourse) {
        initialCourse?.id ?: "${CustomCourseCodec.ID_PREFIX}${UUID.randomUUID()}"
    }
    var title by rememberSaveable(initialCourse) { mutableStateOf(initialCourse?.title.orEmpty()) }
    var teacher by rememberSaveable(initialCourse) { mutableStateOf(initialCourse?.teacher.orEmpty()) }
    var weekday by rememberSaveable(initialCourse) {
        mutableIntStateOf(initialCourse?.weekday ?: slot?.weekday ?: LocalDate.now().dayOfWeek.value)
    }
    val sectionState = key(courseId) {
        rememberRangeSliderState(
            (initialCourse?.first ?: slot?.first ?: 1).toFloat(),
            (initialCourse?.last ?: slot?.last ?: 2).toFloat(),
            steps = 9,
            trackRange = 1f..11f,
        )
    }
    val firstSection = sectionState.startValue.roundToInt()
    val lastSection = sectionState.endValue.roundToInt()
    var selectedBuilding by rememberSaveable(initialCourse) { mutableStateOf(initialBuilding) }
    var roomText by rememberSaveable(initialCourse) {
        mutableStateOf(if (initialBuilding == CustomPlaceOption) "" else initialPlace.removePrefix(initialBuilding).trim())
    }
    var customPlace by rememberSaveable(initialCourse) {
        mutableStateOf(if (initialBuilding == CustomPlaceOption) initialPlace else "")
    }
    var showBuildingChoices by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var weeksText by rememberSaveable(initialCourse, initialWeek) {
        mutableStateOf(initialCourse?.weeks?.sorted()?.joinToString(",") ?: initialWeek.coerceIn(1, 60).toString())
    }
    var routine by rememberSaveable(initialCourse) { mutableStateOf(initialCourse?.routine ?: "auto") }
    var validationError by remember { mutableStateOf<String?>(null) }
    val compact = slot != null

    val combinedPlace = if (selectedBuilding == CustomPlaceOption) customPlace.trim() else selectedBuilding + roomText.trim()
    val previewStaggered = usesStaggeredLessonTimes(routine, combinedPlace)
    val sections = if (firstSection == lastSection) "$firstSection" else "$firstSection–$lastSection"
    val timePreview = remember(firstSection, lastSection, previewStaggered) {
        val safeFirst = firstSection.coerceIn(1, 11)
        val safeLast = lastSection.coerceIn(safeFirst, 11)
        "${LessonTimes.start(safeFirst, previewStaggered)}–${LessonTimes.end(safeLast, previewStaggered)}"
    }

    fun chooseBuilding() {
        if (busy) return
        focus.clearFocus(force = true)
        keyboard?.hide()
        showBuildingChoices = true
    }

    val nameField: @Composable (Modifier) -> Unit = { fieldModifier ->
        CourseEditorTextField(
            value = title,
            onValueChange = { title = it; validationError = null },
            label = if (compact) "课程名称" else "课程名称 *",
            placeholder = if (compact) null else "如：专业选修研讨、体育加练",
            enabled = !busy,
            compact = compact,
            modifier = fieldModifier,
        )
    }
    val teacherField: @Composable (Modifier) -> Unit = { fieldModifier ->
        CourseEditorTextField(
            value = teacher,
            onValueChange = { teacher = it },
            label = if (compact) "授课教师" else "授课教师 / 备注（可选）",
            enabled = !busy,
            compact = compact,
            modifier = fieldModifier,
        )
    }
    val custom = selectedBuilding == CustomPlaceOption
    val roomLabel = if (custom) "自定义地点" else if (compact) "门牌号" else "门牌号（可选）"
    val roomField: @Composable (Modifier) -> Unit = { fieldModifier ->
        CourseEditorTextField(
            value = if (custom) customPlace else roomText,
            onValueChange = { if (custom) customPlace = it else roomText = it },
            label = roomLabel,
            placeholder = if (compact) null else if (custom) "如：东坡田径场" else "如：201",
            enabled = !busy,
            compact = compact,
            modifier = fieldModifier,
        )
    }
    val routineSelector: @Composable (Modifier) -> Unit = { rowModifier ->
        ExpressiveConnectedToggleRow(
            options = if (compact) CompactRoutineLabels else FullRoutineLabels,
            selectedIndex = CourseRoutines.indexOf(routine).coerceAtLeast(0),
            onSelect = { if (!busy) routine = CourseRoutines[it] },
            modifier = rowModifier,
            compact = true,
        )
    }

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val tight = compact && maxHeight < 392.dp * density.fontScale.coerceIn(1f, 1.3f)
        val spacing = when {
            tight -> 4.dp
            compact -> 8.dp
            else -> 16.dp
        }
        val roomWidth = if (!compact && !custom) {
            val measurer = rememberTextMeasurer()
            val textStyle = MaterialTheme.typography.bodyLarge
            remember(measurer, textStyle, density, selectedBuilding, roomLabel, maxWidth) {
                with(density) {
                    courseRoomWidth(
                        maxWidth,
                        measurer.measure(selectedBuilding, textStyle, maxLines = 1).size.width.toDp(),
                        measurer.measure(roomLabel, textStyle, maxLines = 1).size.width.toDp(),
                    )
                }
            }
        } else null
        fun submit() {
            val cleanTitle = title.trim()
            if (cleanTitle.isBlank()) {
                focus.clearFocus(force = true)
                keyboard?.hide()
                validationError = "请填写课程名称"
                return
            }
            val selectedWeeks = slot?.let { setOf(it.week) } ?: CustomCourseCodec.parseWeekInput(weeksText)
            if (selectedWeeks == null) {
                validationError = "请输入 1–60 内的周次，例如 1~8，10,12-16"
                return
            }
            onConfirm(
                Course(
                    id = courseId,
                    title = cleanTitle,
                    place = combinedPlace,
                    teacher = teacher.trim(),
                    weekday = slot?.weekday ?: weekday,
                    first = firstSection,
                    last = lastSection.coerceAtLeast(firstSection),
                    weeks = selectedWeeks,
                    routine = routine,
                ),
            )
        }
        val sectionPicker: @Composable () -> Unit = {
            val placement = slot?.let { "${it.week}周 · 周${WeekdayNames[it.weekday - 1]} · " }.orEmpty()
            val routineLabel = if (previewStaggered) "错峰" else "普通"
            val sectionSummary = "${placement}第${sections}节 · $timePreview · $routineLabel"
            Column(verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 6.dp)) {
                val summary: @Composable (Modifier) -> Unit = { badge ->
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = badge,
                    ) {
                        RollingNumberText(
                            text = sectionSummary,
                            style = if (compact) MaterialTheme.typography.labelSmallEmphasized.tabular()
                                else MaterialTheme.typography.labelLargeEmphasized.tabular(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            animateSize = false,
                            modifier = Modifier.padding(
                                horizontal = if (compact) 8.dp else 12.dp,
                                vertical = if (compact) 3.dp else 5.dp,
                            ),
                        )
                    }
                }
                if (compact) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("占用节数", style = MaterialTheme.typography.labelLargeEmphasized, maxLines = 1)
                        summary(Modifier.weight(1f, fill = false))
                    }
                } else {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("占用节数", style = MaterialTheme.typography.titleSmallEmphasized,
                            modifier = Modifier.padding(end = 8.dp))
                        summary(Modifier)
                    }
                }
                RangeSlider(
                    state = sectionState,
                    onValueChange = { range ->
                        sectionState.startValue = range.start
                        sectionState.endValue = range.endInclusive
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().systemGestureExclusion(),
                )
            }
        }

        val fields: @Composable () -> Unit = {
            if (compact && !tight) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (initialCourse == null) "添加自定义课程" else "编辑自定义课程",
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (onCancel != null) {
                        FilledTonalIconButton(
                            onClick = onCancel,
                            enabled = !busy,
                            shapes = IconButtonDefaults.shapes(),
                            modifier = Modifier.size(38.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "取消添加",
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
            if (slot != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    nameField(Modifier.weight(1f))
                    teacherField(Modifier.weight(1f))
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BuildingSelectorField(
                        selectedBuilding = selectedBuilding,
                        enabled = !busy,
                        compact = true,
                        onClick = ::chooseBuilding,
                        modifier = Modifier.weight(1.35f),
                    )
                    roomField(Modifier.weight(1f))
                }
                sectionPicker()
                if (!tight) routineSelector(Modifier)
            } else {
                CourseFormSection("课程信息", Icons.Rounded.School) {
                    nameField(Modifier.fillMaxWidth())
                    teacherField(Modifier.fillMaxWidth())
                }
                CourseFormSection("上课时间", Icons.Rounded.Schedule) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("上课星期", style = MaterialTheme.typography.titleSmallEmphasized)
                        ExpressiveConnectedToggleRow(
                            options = WeekdayNames,
                            selectedIndex = (weekday - 1).coerceIn(0, WeekdayNames.lastIndex),
                            onSelect = { idx -> if (!busy) weekday = idx + 1 },
                            compact = true,
                        )
                    }
                    sectionPicker()
                    CourseEditorTextField(
                        value = weeksText,
                        onValueChange = {
                            weeksText = it
                            validationError = null
                        },
                        label = "上课周数",
                        supportingText = "例如 1-8，10，12~16",
                        enabled = !busy,
                        compact = false,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                CourseFormSection("地点与作息", Icons.Rounded.Place) {
                    val building: @Composable (Modifier) -> Unit = { fieldModifier ->
                        BuildingSelectorField(selectedBuilding, !busy, false, ::chooseBuilding, fieldModifier)
                    }
                    if (roomWidth != null) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LocationGap)) {
                            building(Modifier.weight(1f))
                            roomField(Modifier.width(roomWidth))
                        }
                    } else {
                        building(Modifier.fillMaxWidth())
                        roomField(Modifier.fillMaxWidth())
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("作息安排", style = MaterialTheme.typography.titleSmallEmphasized)
                        routineSelector(Modifier.fillMaxWidth())
                    }
                }
            }
        }

        val narrowActions = initialCourse != null && maxWidth < 380.dp * density.fontScale
        val actions: @Composable () -> Unit = {
            val error = validationError ?: saveError
            if (error != null) {
                if (compact) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = error,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                } else {
                    ExpressiveMessageBanner(
                        message = error,
                        isError = true,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (tight) {
                    routineSelector(Modifier.weight(1f))
                    FilledIconButton(
                        onClick = ::submit,
                        enabled = !busy,
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = "添加到课表")
                    }
                } else {
                    val actionPadding = if (compact || narrowActions) ButtonDefaults.ContentPadding
                        else ButtonDefaults.MediumContentPadding
                    if (initialCourse != null && onDelete != null) {
                        FilledTonalButton(
                            onClick = onDelete,
                            enabled = !busy,
                            shapes = ButtonDefaults.shapes(),
                            contentPadding = actionPadding,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            ),
                            modifier = Modifier.weight(1f),
                        ) {
                            if (!narrowActions) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                            }
                            Text("删除课程", maxLines = 1)
                        }
                    }
                    Button(
                        enabled = !busy,
                        onClick = ::submit,
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = actionPadding,
                        modifier = Modifier.weight(1f),
                    ) {
                        if (!compact && initialCourse == null) {
                            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        }
                        Text(if (initialCourse == null) "添加到课表" else "保存修改", maxLines = 1)
                    }
                }
            }
        }

        if (compact) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(FormInset),
                verticalArrangement = Arrangement.spacedBy(spacing),
            ) {
                fields()
                actions()
            }
        } else {
            // Use a single scroll owner. Keep the fields in the same composition
            // when the IME changes the viewport so text focus survives resizing.
            val scroll = rememberScrollState()
            val scrollPage = courseEditorScrollsAsPage(maxHeight, density.fontScale)
            val barBehavior = TopAppBarDefaults.pinnedScrollBehavior()
            Column(
                modifier = Modifier.fillMaxSize().then(
                    if (scrollPage) Modifier.verticalScroll(scroll)
                    else Modifier.nestedScroll(barBehavior.nestedScrollConnection),
                ),
            ) {
                TopAppBar(
                    title = {
                        Text(
                            if (initialCourse == null) "添加自定义课程" else "编辑自定义课程",
                            modifier = Modifier.semantics { heading() },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        if (onCancel != null) {
                            IconButton(onClick = onCancel, enabled = !busy) {
                                Icon(Icons.Rounded.Close, contentDescription = "关闭")
                            }
                        }
                    },
                    windowInsets = WindowInsets(0),
                    scrollBehavior = if (scrollPage) null else barBehavior,
                )
                val viewport = if (scrollPage) Modifier else Modifier.weight(1f).verticalScroll(scroll)
                Column(
                    modifier = viewport.fillMaxWidth().padding(FormInset),
                    verticalArrangement = Arrangement.spacedBy(spacing),
                ) {
                    fields()
                }
                Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = FormInset, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        actions()
                    }
                }
            }
        }
    }

    if (showBuildingChoices) {
        ExpressiveChoiceSheet(
            title = "选择教学楼",
            options = (buildings + CustomPlaceOption).map { it to it },
            selectedKey = selectedBuilding,
            onSelect = { (building, _) -> selectedBuilding = building },
            onDismiss = { showBuildingChoices = false },
        )
    }

}

@Composable
private fun BuildingSelectorField(
    selectedBuilding: String,
    enabled: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(modifier = modifier) {
        OutlinedTextField(
            shape = if (compact) MaterialTheme.shapes.extraLarge else MaterialTheme.shapes.large,
            enabled = enabled,
            readOnly = true,
            value = selectedBuilding,
            onValueChange = {},
            label = {
                if (compact) Text("教学楼", style = MaterialTheme.typography.labelMedium)
                else Text("教学楼")
            },
            textStyle = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
            trailingIcon = {
                Icon(
                    imageVector = Icons.Rounded.UnfoldMore,
                    contentDescription = null,
                    modifier = Modifier.size(if (compact) 18.dp else 20.dp),
                )
            },
            singleLine = true,
            interactionSource = interactionSource,
            modifier = Modifier.fillMaxWidth(),
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(top = 8.dp)
                .clip(if (compact) MaterialTheme.shapes.extraLarge else MaterialTheme.shapes.large)
                .clickable(
                    enabled = enabled,
                    interactionSource = interactionSource,
                    indication = ripple(),
                    role = Role.Button,
                    onClickLabel = "更改教学楼",
                    onClick = onClick,
                ),
        )
    }
}

@Composable
private fun CourseEditorTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    enabled: Boolean,
    compact: Boolean,
    modifier: Modifier,
    placeholder: String? = null,
    supportingText: String? = null,
) {
    OutlinedTextField(
        shape = if (compact) MaterialTheme.shapes.extraLarge else MaterialTheme.shapes.large,
        enabled = enabled,
        value = value,
        onValueChange = onValueChange,
        label = {
            if (compact) Text(label, style = MaterialTheme.typography.labelMedium)
            else Text(label)
        },
        placeholder = placeholder?.let { { Text(it) } },
        supportingText = supportingText?.let { { Text(it) } },
        textStyle = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
        singleLine = true,
        modifier = modifier,
    )
}
