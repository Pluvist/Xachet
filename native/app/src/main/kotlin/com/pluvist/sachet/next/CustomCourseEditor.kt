@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)

package com.pluvist.sachet.next

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID
import kotlin.math.roundToInt

private const val CustomPlaceOption = "自定义地点"
private val CourseRoutines = listOf("auto", "normal", "staggered")
private val FullRoutineLabels = listOf("自动识别作息", "普通作息", "错峰作息")
private val CompactRoutineLabels = listOf("自动", "普通", "错峰")

@Composable
internal fun CustomCourseEditorSheet(
    courses: List<Course>,
    initialWeek: Int,
    initialCourse: Course?,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onConfirm: (Course, (String?) -> Unit) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var saving by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        confirmValueChange = { it != SheetValue.Hidden || !saving || closing },
    )
    val motion = MaterialTheme.motionScheme
    val adding = initialCourse == null
    val sheetMotion = remember(motion, adding) {
        if (!adding) motion else object : MotionScheme by motion {
            override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = motion.fastSpatialSpec()
            override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = motion.defaultEffectsSpec()
        }
    }
    val close: (() -> Unit) -> Unit = { afterClose ->
        closing = true
        focus.clearFocus(force = true)
        keyboard?.hide()
        scope.launch {
            sheetState.hide()
            if (!sheetState.isVisible) afterClose()
        }
    }

    MaterialTheme(motionScheme = sheetMotion) {
        ModalBottomSheet(
            onDismissRequest = { if (!saving && !closing) onDismiss() },
            sheetState = sheetState,
            sheetGesturesEnabled = !saving && !closing,
            dragHandle = { BottomSheetDefaults.DragHandle() },
            shape = MaterialTheme.shapes.extraLargeIncreased,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            MaterialTheme(motionScheme = motion) {
                CustomCourseForm(
                    courses = courses,
                    initialWeek = initialWeek,
                    initialCourse = initialCourse,
                    modifier = Modifier
                        .heightIn(max = LocalWindowInfo.current.containerDpSize.height * 0.93f)
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState()),
                    busy = saving || closing,
                    saveError = saveError,
                    onDelete = onDelete?.let { delete -> { close { onDismiss(); delete() } } },
                    onConfirm = { course ->
                        saving = true
                        saveError = null
                        onConfirm(course) { error ->
                            if (error == null) close(onDismiss)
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
    var firstSection by rememberSaveable(initialCourse) { mutableIntStateOf(initialCourse?.first ?: slot?.first ?: 1) }
    var lastSection by rememberSaveable(initialCourse) { mutableIntStateOf(initialCourse?.last ?: slot?.last ?: 2) }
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
    val roomField: @Composable (Modifier) -> Unit = { fieldModifier ->
        val custom = selectedBuilding == CustomPlaceOption
        CourseEditorTextField(
            value = if (custom) customPlace else roomText,
            onValueChange = { if (custom) customPlace = it else roomText = it },
            label = if (custom) "自定义地点" else if (compact) "门牌号" else "门牌号（可选）",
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
            else -> 10.dp
        }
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
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) {
            if (!tight) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (initialCourse == null) "添加自定义课程" else "编辑自定义课程",
                        style = if (compact) MaterialTheme.typography.titleMediumEmphasized else MaterialTheme.typography.headlineSmallEmphasized,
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
            } else {
                nameField(Modifier.fillMaxWidth())
                teacherField(Modifier.fillMaxWidth())
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("上课星期", style = MaterialTheme.typography.titleSmallEmphasized)
                    ExpressiveConnectedToggleRow(
                        options = WeekdayNames,
                        selectedIndex = (weekday - 1).coerceIn(0, WeekdayNames.lastIndex),
                        onSelect = { idx -> if (!busy) weekday = idx + 1 },
                        compact = true,
                    )
                }
            }

            val placement = slot?.let { "${it.week}周 · 周${WeekdayNames[it.weekday - 1]} · " }.orEmpty()
            val routineLabel = if (previewStaggered) "错峰" else "普通"
            val sectionSummary = "${placement}第${sections}节 · $timePreview · $routineLabel"
            if (compact) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "占用节数",
                            style = MaterialTheme.typography.labelLargeEmphasized,
                            maxLines = 1,
                        )
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f, fill = false),
                        ) {
                            RollingNumberText(
                                text = sectionSummary,
                                style = MaterialTheme.typography.labelSmallEmphasized.tabular(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                animateSize = false,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                    RangeSlider(
                        value = firstSection.toFloat()..lastSection.toFloat(),
                        onValueChange = {
                            firstSection = it.start.roundToInt()
                            lastSection = it.endInclusive.roundToInt()
                        },
                        enabled = !busy,
                        valueRange = 1f..11f,
                        steps = 9,
                        modifier = Modifier.fillMaxWidth().systemGestureExclusion(),
                    )
                }
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "占用节数",
                                style = MaterialTheme.typography.titleSmallEmphasized,
                            )
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ) {
                                    RollingNumberText(
                                        text = sectionSummary,
                                        style = MaterialTheme.typography.labelMediumEmphasized.tabular(),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        animateSize = false,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                        RangeSlider(
                            value = firstSection.toFloat()..lastSection.toFloat(),
                            onValueChange = {
                                firstSection = it.start.roundToInt()
                                lastSection = it.endInclusive.roundToInt()
                            },
                            enabled = !busy,
                            valueRange = 1f..11f,
                            steps = 9,
                            modifier = Modifier.fillMaxWidth().systemGestureExclusion(),
                        )
                    }
                }
            }

            if (!compact) {
                BuildingSelectorField(
                    selectedBuilding = selectedBuilding,
                    enabled = !busy,
                    compact = false,
                    onClick = ::chooseBuilding,
                    modifier = Modifier.fillMaxWidth(),
                )
                roomField(Modifier.fillMaxWidth())
            }
            if (!tight) routineSelector(Modifier)
            if (!compact) {
                OutlinedTextField(
                    shape = MaterialTheme.shapes.extraLarge,
                    enabled = !busy,
                    value = weeksText,
                    onValueChange = {
                        weeksText = it
                        validationError = null
                    },
                    label = { Text("上课周数") },
                    placeholder = { Text("如：1~8，10,12-16") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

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
                    val actionPadding = if (compact) ButtonDefaults.ContentPadding else ButtonDefaults.MediumContentPadding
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
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                            androidx.compose.foundation.layout.Spacer(Modifier.size(6.dp))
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
                        Text(if (initialCourse == null) "添加到课表" else "保存修改", maxLines = 1)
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
            shape = MaterialTheme.shapes.extraLarge,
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
                .clip(MaterialTheme.shapes.extraLarge)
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
) {
    OutlinedTextField(
        shape = MaterialTheme.shapes.extraLarge,
        enabled = enabled,
        value = value,
        onValueChange = onValueChange,
        label = {
            if (compact) Text(label, style = MaterialTheme.typography.labelMedium)
            else Text(label)
        },
        placeholder = placeholder?.let { { Text(it) } },
        textStyle = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
        singleLine = true,
        modifier = modifier,
    )
}
