package com.pluvist.sachet.next

import androidx.compose.runtime.Immutable
import java.time.*
import java.time.temporal.ChronoUnit
import org.json.JSONArray
import org.json.JSONObject

@Immutable
data class Course(
    val id: String, val title: String, val place: String, val teacher: String,
    val weekday: Int, val first: Int, val last: Int, val weeks: Set<Int>,
    val routine: String = "auto",
    val isExperiment: Boolean = false,
    val experimentName: String = "",
    val experimentGroupName: String = "",
    val exam: ExamTiming? = null,
) {
    val isCustom: Boolean get() = id.startsWith(CustomCourseCodec.ID_PREFIX)
    val staggered: Boolean get() = exam == null && usesStaggeredLessonTimes(routine, place)
    fun interval(): Pair<LocalTime, LocalTime> =
        if (exam != null) exam.start.toLocalTime() to exam.end.toLocalTime()
        else LessonTimes.start(first, staggered) to LessonTimes.end(last, staggered)
}

internal fun usesStaggeredLessonTimes(routine: String, place: String): Boolean =
    routine == "staggered" ||
        (routine == "auto" && ("逸夫楼" in place || "信息科技大楼" in place || "信科楼" in place))

internal fun requireAvailableCourseTime(course: Course, schedule: List<Course>) {
    val (start, end) = course.interval()
    for (existing in schedule) {
        if (existing.id == course.id || existing.weekday != course.weekday) continue
        val firstSharedWeek = course.weeks.asSequence().filter { it in existing.weeks }.minOrNull() ?: continue
        val (existingStart, existingEnd) = existing.interval()
        require(start >= existingEnd || end <= existingStart) {
            "第 ${firstSharedWeek} 周与「${existing.title}」上课时间重叠"
        }
    }
}

enum class ExperimentCourseImportResult {
    NOT_REQUESTED,
    IMPORTED,
    EMPTY,
    FAILED,
}

@Immutable
data class ScheduleRefreshResult(
    val courses: List<Course>,
    val experimentResult: ExperimentCourseImportResult = ExperimentCourseImportResult.NOT_REQUESTED,
    val experimentCourseCount: Int = 0,
    val experimentError: String? = null,
    val examSyncFailed: Boolean = false,
    val syncWarning: String? = null,
)

internal val DefaultTeachingBuildings: List<String> = listOf(
    "第一教学楼",
    "第二教学楼",
    "第三教学楼",
    "逸夫楼",
    "信息科技大楼",
    "兴湘教学楼",
    "北山教学楼",
    "尚美楼",
    "土木楼",
    "化学化工大楼",
    "经管大楼",
    "物理楼",
    "体育馆",
    "图书馆",
)

internal fun extractBuildingName(place: String): String {
    val trimmed = place.trim()
    if (trimmed.isBlank()) return ""
    DefaultTeachingBuildings.firstOrNull { trimmed.startsWith(it) }?.let { return it }
    return trimmed
        .replace(Regex("[A-Za-z]?\\d{2,4}.*$"), "")
        .replace(Regex("[（(].*?[)）]$"), "")
        .trim()
        .ifBlank { trimmed }
}

internal fun resolveAvailableBuildings(courses: List<Course>): List<String> {
    val dynamic = courses.asSequence().filterNot { it.id.startsWith(CustomCourseCodec.ID_PREFIX) }.mapNotNull { c ->
        extractBuildingName(c.place).takeIf { it.isNotBlank() && it.length in 2..12 }
    }
    return (dynamic + DefaultTeachingBuildings.asSequence()).distinct().toList()
}

internal object CustomCourseCodec {
    const val ID_PREFIX = "custom-"
    private val weekInput = Regex("""(\d{1,2})(?:\s*[-~～]\s*(\d{1,2}))?""")

    fun parseWeekInput(raw: String): Set<Int>? {
        val weeks = sortedSetOf<Int>()
        for (part in raw.split(',', '，')) {
            val match = weekInput.matchEntire(part.trim()) ?: return null
            val start = match.groupValues[1].toInt()
            val end = match.groupValues[2].toIntOrNull() ?: start
            if (start !in 1..60 || end !in start..60) return null
            weeks.addAll(start..end)
        }
        return weeks
    }

    fun serialize(courses: List<Course>): String {
        val array = JSONArray()
        courses.forEach { c ->
            array.put(
                JSONObject()
                    .put("id", c.id)
                    .put("title", c.title)
                    .put("place", c.place)
                    .put("teacher", c.teacher)
                    .put("weekday", c.weekday)
                    .put("first", c.first)
                    .put("last", c.last)
                    .put("weeks", JSONArray(c.weeks.sorted()))
                    .put("routine", c.routine),
            )
        }
        return array.toString()
    }

    fun parse(body: String): List<Course> = runCatching {
        val array = JSONArray(body)
        buildList(array.length()) {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                val title = obj.optString("title").trim()
                val weekday = obj.optInt("weekday")
                val first = obj.optInt("first")
                val last = obj.optInt("last")
                val weeksArr = obj.optJSONArray("weeks") ?: continue
                val weeks = sortedSetOf<Int>()
                for (w in 0 until weeksArr.length()) {
                    val weekNum = weeksArr.optInt(w)
                    if (weekNum in 1..60) weeks.add(weekNum)
                }
                if (id.isBlank() || title.isBlank() || weekday !in 1..7 || first !in 1..11 || last !in first..11 || weeks.isEmpty()) {
                    continue
                }
                add(
                    Course(
                        id = if (id.startsWith(ID_PREFIX)) id else "$ID_PREFIX$id",
                        title = title,
                        place = obj.optString("place").trim(),
                        teacher = obj.optString("teacher").trim(),
                        weekday = weekday,
                        first = first,
                        last = last,
                        weeks = weeks,
                        routine = obj.optString("routine", "auto").takeIf { it in setOf("auto", "normal", "staggered") } ?: "auto",
                    ),
                )
            }
        }
    }.getOrDefault(emptyList())
}

object LessonTimes {
    private val starts = listOf("08:00", "08:55", "10:20", "11:15", "14:00", "14:55", "16:20", "17:15", "19:15", "20:10", "21:05").map(LocalTime::parse)
    fun start(section: Int, staggered: Boolean): LocalTime {
        require(section in 1..11) { "课程节次超出范围" }
        return starts[section - 1].plusMinutes(if (staggered && section <= 8) 10 else 0)
    }
    fun end(section: Int, staggered: Boolean): LocalTime = start(section, staggered).plusMinutes(45)
}

object CourseParser {
    const val EXPERIMENT_COURSES_KEY = "experimentCourses"

    private val experimentEntryPattern = Regex(
        """星期\s*([一二三四五六七日天])\s*\[([^\]]*)\]\s*([\s\S]*?)(?=\s*星期\s*[一二三四五六七日天]\s*\[|\s*$)""",
    )
    private val experimentWeekdayMap = mapOf(
        "一" to 1,
        "二" to 2,
        "三" to 3,
        "四" to 4,
        "五" to 5,
        "六" to 6,
        "七" to 7,
        "日" to 7,
        "天" to 7,
    )

    private fun optCleanString(obj: JSONObject, key: String): String =
        if (obj.isNull(key)) "" else obj.optString(key).trim()

    fun weeks(raw: String): Set<Int> {
        val result = sortedSetOf<Int>()
        raw.replace("周", "").replace('，', ',').replace(Regex("\\s"), "").split(',').filter(String::isNotEmpty).forEach { part ->
            val values = Regex("\\d+").findAll(part).map { it.value.toInt() }.toList()
            require(values.isNotEmpty() && values.size <= 2) { "无法解析周次：$raw" }
            val end = values.last(); val start = values.first()
            require(start in 1..60 && end in start..60) { "周次范围无效：$raw" }
            (start..end).filterTo(result) { (!part.contains("单") || it % 2 == 1) && (!part.contains("双") || it % 2 == 0) }
        }
        require(result.isNotEmpty()) { "课程周次为空" }
        return result
    }

    fun fromServer(body: String): List<Course> = fromServer(JSONObject(body))

    /** Never write the derived meeting ID back as jxb_id on each import. */
    internal fun forImport(body: String): JSONObject {
        if (!body.trimStart().startsWith("[")) {
            val source = JSONObject(body)
            validateImport(source)
            return JSONObject().put("kbList", source.getJSONArray("kbList")).apply {
                source.optJSONObject("xsxx")?.let { put("xsxx", it) }
                source.optJSONArray(EXPERIMENT_COURSES_KEY)?.let { put(EXPERIMENT_COURSES_KEY, it) }
            }
        }
        val rows = JSONArray()
        val legacy = fromLegacy(body)
        for (row in legacy) {
            require(row.weeks.isNotEmpty() && row.weeks.all { it in 1..60 }) { "课程周次无效" }
            if (row.isExperiment) continue
            rows.put(JSONObject().put("jxb_id", row.id).put("kcmc", row.title)
                .put("cdmc", row.place).put("xm", row.teacher).put("xqj", row.weekday.toString())
                .put("jc", "${row.first}-${row.last}节").put("zcd", row.weeks.sorted().joinToString(",")))
        }
        val experiments = legacy.filter { it.isExperiment }
        return JSONObject().put("kbList", rows).apply {
            if (experiments.isNotEmpty()) put(EXPERIMENT_COURSES_KEY, serializeExperimentCourses(experiments))
            validateImport(this)
        }
    }

    private fun validateImport(source: JSONObject) {
        val courses = fromServer(source)
        val labs = if (source.has(EXPERIMENT_COURSES_KEY)) source.getJSONArray(EXPERIMENT_COURSES_KEY).length() else 0
        require(courses.size == source.getJSONArray("kbList").length() + labs) { "实验课记录不完整或重复" }
    }

    internal fun fromServer(root: JSONObject): List<Course> {
        val rows = root.getJSONArray("kbList")
        val regularCourses = (0 until rows.length()).map { index ->
            val row = rows.getJSONObject(index)
            val sections = Regex("\\d+").findAll(row.getString("jc")).map { it.value.toInt() }.toList()
            val first = sections.firstOrNull() ?: error("课程节次为空")
            val last = sections.last()
            require(first in 1..11 && last in first..11) { "课程节次无效" }
            val day = row.optString("xqj").toInt()
            require(day in 1..7) { "课程星期无效" }
            val title = row.getString("kcmc")
            val place = optCleanString(row, "cdmc")
            val teacher = optCleanString(row, "xm")
            val weeksText = row.getString("zcd")
            val isExperiment = row.optBoolean("isExperimentCourse", false)
            val experimentName = optCleanString(row, "experimentName")
            val experimentGroupName = optCleanString(row, "experimentGroupName")
            Course(
                id = "${optCleanString(row, "jxb_id").ifBlank { title }}-$day-$first-$last-$place-$weeksText",
                title = title,
                place = place,
                teacher = teacher,
                weekday = day,
                first = first,
                last = last,
                weeks = weeks(weeksText),
                isExperiment = isExperiment,
                experimentName = experimentName,
                experimentGroupName = experimentGroupName,
            )
        }
        val experimentCourses = parsePersistedExperimentCourses(root.optJSONArray(EXPERIMENT_COURSES_KEY))
        return regularCourses + experimentCourses
    }

    fun fromExperimentServer(body: String): List<Course> =
        parseExperimentRows(JSONObject(body).optJSONArray("items") ?: JSONArray())

    internal fun parseExperimentRows(items: JSONArray): List<Course> {
        if (items.length() == 0) return emptyList()
        val parsed = ArrayList<Course>(items.length())
        val seenIds = HashSet<String>(items.length() * 2)
        for (index in 0 until items.length()) {
            val row = items.optJSONObject(index) ?: error("实验课记录格式异常")
            val title = optCleanString(row, "kcmc")
            require(title.isNotBlank()) { "实验课程名称为空" }
            val teacher = optCleanString(row, "jsxm")
            val experimentName = optCleanString(row, "xmmc")
            val experimentGroupName = optCleanString(row, "syfzmc")
            val rawSchedule = optCleanString(row, "sksjdd")
            require(rawSchedule.isNotBlank()) { "实验课上课时间和地点为空：$title" }

            val matches = experimentEntryPattern.findAll(rawSchedule).toList()
            require(matches.isNotEmpty()) { "解析实验课时间地点失败：$rawSchedule" }

            val rowKey = optCleanString(row, "xmz_id")
                .ifBlank { optCleanString(row, "row_id") }
                .ifBlank { optCleanString(row, "kch") }
                .ifBlank { title }

            for (match in matches) {
                val dayChar = match.groupValues[1]
                val weekday = experimentWeekdayMap[dayChar] ?: error("实验课星期解析失败：星期$dayChar")
                val sessionsAndWeeks = match.groupValues[2].trim()
                require(sessionsAndWeeks.isNotBlank()) { "实验课缺少节次和周次：${match.value}" }
                val place = match.groupValues[3]
                    .trim()
                    .replace(Regex("""\s*[,，]\s*$"""), "")
                    .trim()

                val normalized = sessionsAndWeeks
                    .replace('，', ',')
                    .replace(Regex(""",\s+"""), ",")
                val parts = normalized.split(Regex("""\s+""")).filter(String::isNotEmpty)
                require(parts.size >= 2) { "实验课节次周次格式无效：$sessionsAndWeeks" }

                val sessionsStr = parts[0]
                val weeksStr = parts.drop(1).joinToString("")
                val weekSet = weeks(weeksStr)
                val sessionParts = sessionsStr.split(',').map(String::trim).filter(String::isNotEmpty)
                require(sessionParts.isNotEmpty()) { "实验课节次为空：$sessionsAndWeeks" }

                for (sessionToken in sessionParts) {
                    val nums = Regex("""\d+""").findAll(sessionToken).map { it.value.toInt() }.toList()
                    val first = nums.firstOrNull() ?: error("实验课节次解析失败：$sessionToken")
                    val last = nums.last()
                    require(nums.size <= 2 && first in 1..11 && last in first..11) { "实验课节次范围无效：$sessionToken" }

                    val baseId = "exp-$rowKey-$weekday-$first-$last-$place-${weekSet.joinToString(",")}-$experimentName-$experimentGroupName"
                    var uniqueId = baseId
                    var suffix = 1
                    while (!seenIds.add(uniqueId)) {
                        suffix++
                        uniqueId = "$baseId#$suffix"
                    }
                    parsed += Course(
                        id = uniqueId,
                        title = title,
                        place = place,
                        teacher = teacher,
                        weekday = weekday,
                        first = first,
                        last = last,
                        weeks = weekSet,
                        isExperiment = true,
                        experimentName = experimentName,
                        experimentGroupName = experimentGroupName,
                    )
                }
            }
        }
        return parsed
    }

    fun serializeExperimentCourses(courses: List<Course>): JSONArray {
        val array = JSONArray()
        courses.filter { it.isExperiment }.forEach { course ->
            array.put(
                JSONObject()
                    .put("id", course.id)
                    .put("title", course.title)
                    .put("place", course.place)
                    .put("teacher", course.teacher)
                    .put("weekday", course.weekday)
                    .put("first", course.first)
                    .put("last", course.last)
                    .put("weeks", JSONArray(course.weeks.sorted()))
                    .put("isExperiment", true)
                    .put("experimentName", course.experimentName)
                    .put("experimentGroupName", course.experimentGroupName),
            )
        }
        return array
    }

    private fun parsePersistedExperimentCourses(array: JSONArray?): List<Course> {
        if (array == null || array.length() == 0) return emptyList()
        val seenIds = HashSet<String>(array.length())
        return buildList(array.length()) {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val title = optCleanString(obj, "title")
                val place = optCleanString(obj, "place")
                val teacher = optCleanString(obj, "teacher")
                val weekday = obj.optInt("weekday")
                val first = obj.optInt("first")
                val last = obj.optInt("last")
                val weeksArr = obj.optJSONArray("weeks") ?: continue
                val weeks = sortedSetOf<Int>()
                for (w in 0 until weeksArr.length()) {
                    val weekNum = weeksArr.optInt(w)
                    if (weekNum in 1..60) weeks.add(weekNum)
                }
                if (title.isBlank() || weekday !in 1..7 || first !in 1..11 || last !in first..11 || weeks.isEmpty()) {
                    continue
                }
                val experimentName = optCleanString(obj, "experimentName")
                val experimentGroupName = optCleanString(obj, "experimentGroupName")
                val rawId = optCleanString(obj, "id")
                    .ifBlank { "exp-$title-$weekday-$first-$last-$place-${weeks.joinToString(",")}-$experimentName-$experimentGroupName" }
                var uniqueId = rawId
                var suffix = 1
                while (!seenIds.add(uniqueId)) {
                    suffix++
                    uniqueId = "$rawId#$suffix"
                }
                add(
                    Course(
                        id = uniqueId,
                        title = title,
                        place = place,
                        teacher = teacher,
                        weekday = weekday,
                        first = first,
                        last = last,
                        weeks = weeks,
                        isExperiment = obj.optBoolean("isExperiment", true),
                        experimentName = experimentName,
                        experimentGroupName = experimentGroupName,
                    ),
                )
            }
        }
    }

    fun fromLegacy(body: String): List<Course> {
        val slots = JSONArray(body)
        return buildList {
            for (slot in 0 until slots.length()) {
                val rows = slots.getJSONArray(slot)
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i)
                    val item = row.optInt("item", slot)
                    val first = listOf(1, 3, 5, 7, 9)[item % 5]
                    val weeks = row.getJSONArray("weeks")
                    val title = row.getString("title")
                    val isExperiment = row.optBoolean("isExperimentCourse", false)
                    val experimentName = optCleanString(row, "experimentName")
                    val experimentGroupName = optCleanString(row, "experimentGroupName")
                    val id = if (isExperiment) {
                        "exp-$item-$i-$title-$experimentName-$experimentGroupName"
                    } else {
                        "$item-$i-$title"
                    }
                    add(
                        Course(
                            id = id,
                            title = title,
                            place = optCleanString(row, "place"),
                            teacher = optCleanString(row, "instructor"),
                            weekday = item / 5 + 1,
                            first = first,
                            last = (first + row.optInt("length", 2) - 1).coerceAtMost(11),
                            weeks = (0 until weeks.length()).map { weeks.getInt(it) }.toSet(),
                            isExperiment = isExperiment,
                            experimentName = experimentName,
                            experimentGroupName = experimentGroupName,
                        ),
                    )
                }
            }
        }
    }
}

@Immutable
data class DatedCourse(val course: Course, val start: Instant, val end: Instant,val section:Int=course.first) {
    fun startTime(zone:ZoneId=ZoneId.systemDefault())=start.atZone(zone).toLocalTime()
    fun nextTimeLabel() = "下节 ${startTime()}"
    fun endTime(zone:ZoneId=ZoneId.systemDefault())=end.atZone(zone).toLocalTime()
}
@Immutable
data class CourseStatus(val current: DatedCourse?, val next: DatedCourse?, val today: List<DatedCourse>) {
    val completed: Boolean get() = today.isNotEmpty() && current == null && next == null
}

object CourseClock {
    /** Persist remaining actual teaching dates, including courses more than 60 days away. */
    fun remainingTerm(courses:List<Course>,semester:LocalDate,first:LocalDate,zone:ZoneId):List<DatedCourse> {
        val lessons = buildList {
            for (course in courses) {
                if (course.weekday !in 1..7) continue
                val weekdayOffset = Math.floorMod(course.weekday - semester.dayOfWeek.value, 7).toLong()
                for (week in course.weeks) {
                    val date = semester.plusWeeks(week.toLong() - 1).plusDays(weekdayOffset)
                    if (!date.isBefore(first)) addSections(course, date, zone)
                }
            }
        }
        return lessons.sortedBy { it.start }
    }
    fun week(date: LocalDate, semester: LocalDate) = Math.floorDiv(ChronoUnit.DAYS.between(semester, date).toInt(), 7) + 1
    fun onDate(courses: List<Course>, semester: LocalDate, date: LocalDate, zone: ZoneId): List<DatedCourse> {
        val week = week(date, semester)
        val weekday = date.dayOfWeek.value
        return buildList {
            for (course in courses) {
                if (course.weekday == weekday && week in course.weeks) addSections(course, date, zone)
            }
        }.sortedBy { it.start }
    }
    private fun MutableList<DatedCourse>.addSections(course: Course, date: LocalDate, zone: ZoneId) {
        course.exam?.let { exam ->
            if (date == exam.start.toLocalDate()) {
                add(DatedCourse(course, exam.start.atZone(zone).toInstant(), exam.end.atZone(zone).toInstant()))
            }
            return
        }
        val staggered = course.staggered
        for (section in course.first..course.last) {
            val start = date.atTime(LessonTimes.start(section, staggered)).atZone(zone).toInstant()
            val end = date.atTime(LessonTimes.end(section, staggered)).atZone(zone).toInstant()
            add(DatedCourse(course, start, end, section))
        }
    }
    fun status(courses: List<Course>, semester: LocalDate, now: Instant, zone: ZoneId = ZoneId.systemDefault()): CourseStatus {
        return status(onDate(courses, semester, now.atZone(zone).toLocalDate(), zone), now)
    }
    internal fun status(today: List<DatedCourse>, now: Instant): CourseStatus {
        val current = today.firstOrNull { !now.isBefore(it.start) && now.isBefore(it.end) }
        val next = today.firstOrNull { if (current == null) it.start.isAfter(now) else !it.start.isBefore(current.end) }
        return CourseStatus(current, next, today)
    }
}
