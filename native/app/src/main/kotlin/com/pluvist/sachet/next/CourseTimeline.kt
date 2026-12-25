package com.pluvist.sachet.next

import java.util.Calendar
import java.util.TimeZone
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.time.Instant

data class LiveLesson(val title: String, val place: String, val start: Long, val end: Long,
    val section: Int = 0, val group: String = "")
enum class LiveCoursePhase { NONE, WAITING, IN_CLASS, COMPLETED }
data class LiveCourseState(val phase: LiveCoursePhase, val today: List<LiveLesson>,
    val current: LiveLesson?, val next: LiveLesson?, val midnight: Long, val tomorrow: Long)

data class CourseLivePresentation(
    val title: String,
    val content: String,
    val shortText: String,
    val progressMax: Int = 0,
    val progressCurrent: Int = 0,
    val hasProgress: Boolean = false,
    val requestPromoted: Boolean = false,
    val ongoing: Boolean = true,
)

/** Uses the same resolved section timestamps as the native homepage and widgets. */
object CourseTimeline {
    /** Store each course once, even for a full semester of multi-section meetings. */
    internal fun recurring(courses: List<Course>): JSONArray = JSONArray().apply {
        for (course in courses) {
            put(JSONObject()
                .put("title", course.title).put("place", course.place).put("group", course.id)
                .put("day", course.weekday).put("weeks", JSONArray(course.weeks.sorted()))
                .put("first", course.first).put("last", course.last).put("staggered", course.staggered))
        }
    }

    fun lessons(
        data: JSONObject, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault(),
    ): List<LiveLesson> {
        data.optJSONArray("recurring")?.let { rows ->
            val semester = runCatching { LocalDate.parse(data.optString("semester")) }.getOrNull()
                ?: return emptyList()
            return window(rows, semester, Instant.ofEpochMilli(now).atZone(zone).toLocalDate(), zone)
        }
        // A widget or boot receiver can run before the first launch after an upgrade.
        val array = data.optJSONArray("lessons") ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val row = array.optJSONObject(index) ?: return@mapNotNull null
            val start = row.optLong("start"); val end = row.optLong("end")
            val title = row.optString("title").trim()
            if (title.isBlank() || start <= 0 || end <= start) null else LiveLesson(title,
                row.optString("place").ifBlank { "地点待确认" }, start, end,
                row.optInt("section"), row.optString("group"))
        }.sortedBy { it.start }
    }

    /** Only today's sections and the next teaching date are needed for display and alarm scheduling. */
    private fun window(rows: JSONArray, semester: LocalDate, today: LocalDate, zone: ZoneId): List<LiveLesson> {
        val todayOffset = today.toEpochDay() - semester.toEpochDay()
        var nextOffset = Long.MAX_VALUE
        val lessons = ArrayList<LiveLesson>()
        val future = ArrayList<LiveLesson>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val weeks = row.optJSONArray("weeks") ?: continue
            val day = row.optInt("day")
            val first = row.optInt("first")
            val last = row.optInt("last")
            if (day !in 1..7 || first !in 1..11 || last !in first..11) continue
            val weekday = Math.floorMod(day - semester.dayOfWeek.value, 7)
            val staggered = row.optBoolean("staggered")
            for (j in 0 until weeks.length()) {
                val week = weeks.optInt(j)
                if (week !in 1..60) continue
                val offset = (week - 1) * 7L + weekday
                if (offset < todayOffset) continue
                if (offset > nextOffset) break
                val target = if (offset == todayOffset) lessons else future
                if (offset > todayOffset && offset < nextOffset) {
                    nextOffset = offset
                    future.clear()
                }
                val date = semester.plusDays(offset)
                for (section in first..last) {
                    val start = date.atTime(LessonTimes.start(section, staggered)).atZone(zone).toInstant()
                    val end = date.atTime(LessonTimes.end(section, staggered)).atZone(zone).toInstant()
                    target.add(LiveLesson(row.optString("title"), row.optString("place").ifBlank { "地点待确认" },
                        start.toEpochMilli(), end.toEpochMilli(), section, row.optString("group")))
                }
                if (offset > todayOffset) break
            }
        }
        lessons.addAll(future)
        lessons.sortBy { it.start }
        return lessons
    }

    fun dayStart(time: Long, zone: TimeZone = TimeZone.getDefault()): Long =
        Calendar.getInstance(zone).apply {
            timeInMillis = time; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    fun resolve(now: Long, lessons: List<LiveLesson>, zone: TimeZone = TimeZone.getDefault()): LiveCourseState {
        val midnight = dayStart(now, zone)
        val tomorrow = Calendar.getInstance(zone).apply {
            timeInMillis = midnight; add(Calendar.DAY_OF_MONTH, 1)
        }.timeInMillis
        val today = lessons.filter { it.start >= midnight && it.start < tomorrow && it.end > it.start }
            .sortedBy { it.start }
        val current = today.firstOrNull { it.start <= now && it.end > now }
        val next = today.firstOrNull { if (current == null) it.start > now else it.start >= current.end }
        val phase = when {
            today.isEmpty() -> LiveCoursePhase.NONE
            current != null -> LiveCoursePhase.IN_CLASS
            next != null -> LiveCoursePhase.WAITING
            else -> LiveCoursePhase.COMPLETED
        }
        return LiveCourseState(phase, today, current, next, midnight, tomorrow)
    }

    private const val FIVE_MINUTES_MILLIS = 5 * 60_000L

    fun promote(state: LiveCourseState, now: Long): Boolean =
        state.current != null || (state.next != null &&
            (state.today.any { it.start <= now } || state.next.start - now <= 30*60_000L))

    fun nextWake(now: Long, lessons: List<LiveLesson>, state: LiveCourseState,
        dismissed: Boolean = false, zone: TimeZone = TimeZone.getDefault()): Long? {
        if (dismissed || state.phase == LiveCoursePhase.NONE) {
            return lessons.asSequence().filter { it.start >= state.tomorrow && it.end > it.start }
                .minByOrNull { it.start }?.let { dayStart(it.start, zone) }
        }
        if (state.phase == LiveCoursePhase.COMPLETED) return state.tomorrow
        var boundary = state.tomorrow
        for (lesson in state.today) {
            if (lesson.start > now) boundary = minOf(boundary, lesson.start)
            if (lesson.end > now) boundary = minOf(boundary, lesson.end)
        }
        val promoteAt = if (promote(state, now)) null else
            state.next?.start?.minus(30*60_000L)?.takeIf { it > now }
        val fiveMinAt = if (state.phase == LiveCoursePhase.WAITING) {
            state.next?.start?.minus(FIVE_MINUTES_MILLIS)?.takeIf { it > now }
        } else {
            null
        }
        return minOf(boundary, promoteAt ?: boundary, fiveMinAt ?: boundary)
    }

    fun present(
        state: LiveCourseState,
        now: Long,
        focusLiveActive: Boolean = false,
    ): CourseLivePresentation {
        val canPromote = !focusLiveActive && promote(state, now)
        val current = state.current
        if (state.phase == LiveCoursePhase.IN_CLASS && current != null) {
            val remainingText = countdown(current.end - now)
            val durationSec = ((current.end - current.start) / 1000L).toInt().coerceAtLeast(1)
            val elapsedSec = ((now - current.start) / 1000L).toInt().coerceIn(0, durationSec)
            val nextContent = state.next?.let { next ->
                val placeText = next.place.ifBlank { "地点待确认" }
                "下一节：${next.title} · $placeText"
            } ?: "今天没有下一节课啦"
            return CourseLivePresentation(
                title = "${current.title} · $remainingText",
                content = nextContent,
                shortText = remainingText,
                progressMax = durationSec,
                progressCurrent = elapsedSec,
                hasProgress = true,
                requestPromoted = canPromote,
                ongoing = true,
            )
        }
        val next = state.next
        if (state.phase == LiveCoursePhase.WAITING && next != null) {
            val remainingMs = (next.start - now).coerceAtLeast(0L)
            val remainingText = countdown(remainingMs)
            val placeText = next.place.ifBlank { "地点待确认" }
            val withinFiveMin = remainingMs <= FIVE_MINUTES_MILLIS
            return CourseLivePresentation(
                title = "${next.title} · $remainingText",
                content = "上课地点：$placeText",
                shortText = if (withinFiveMin) remainingText else compactPlace(placeText),
                hasProgress = false,
                requestPromoted = canPromote,
                ongoing = true,
            )
        }
        return CourseLivePresentation(
            title = "课程已完成",
            content = "今天的课程都已结束",
            shortText = "",
            hasProgress = false,
            requestPromoted = false,
            ongoing = false,
        )
    }

    /** Digits only; ceil prevents showing zero while a positive fraction remains. */
    fun countdown(remainingMillis: Long): String {
        val millis = remainingMillis.coerceIn(0, 86_400_000L)
        val seconds = millis / 1000 + if (millis % 1000 == 0L) 0 else 1
        return if (seconds >= 3600) String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
            else String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
    }

    private const val COMPACT_PLACE_LIMIT = 6
    private val roomSuffix = Regex("""([A-Za-z]?-?\d[A-Za-z0-9-]*)(?:教室|室)?$""")
    private val abbreviatedBuildings = listOf(
        "信息科技大楼" to "信科楼",
        "第一教学楼" to "一教楼",
        "第二教学楼" to "二教楼",
        "第三教学楼" to "三教楼",
        "兴湘教学楼" to "兴湘楼",
        "北山教学楼" to "北山楼",
        "化学化工大楼" to "化工楼",
        "经济管理大楼" to "经管楼",
        "经管大楼" to "经管楼",
    )

    fun compactPlace(place: String): String {
        val trimmed = place.trim()
        if (trimmed.length <= COMPACT_PLACE_LIMIT) return trimmed
        val location = trimmed.filterNot(Char::isWhitespace)
        if (location.length <= COMPACT_PLACE_LIMIT) return location
        val suffix = roomSuffix.find(location)
        val room = suffix?.groupValues?.get(1).orEmpty().takeLast(COMPACT_PLACE_LIMIT)
        val building = if (suffix == null) location else location.substring(0, suffix.range.first)
        val abbreviation = abbreviatedBuildings.firstOrNull { (fullName, _) -> fullName in building }
            ?.second ?: building
        return abbreviation.take(COMPACT_PLACE_LIMIT - room.length).trimEnd(Char::isHighSurrogate) + room
    }
}
