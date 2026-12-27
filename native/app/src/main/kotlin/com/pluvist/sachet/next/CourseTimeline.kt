package com.pluvist.sachet.next

import java.util.Calendar
import java.util.TimeZone
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
import java.time.DateTimeException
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
    private val byStart = Comparator<LiveLesson> { a, b -> a.start.compareTo(b.start) }
    private const val MAX_WEEKS = 60
    private fun weekBit(week: Int) = if (week in 1..MAX_WEEKS) 1L shl (week - 1) else 0L
    // Android's optString turns JSON null into the literal "null".
    private fun text(value: Any?) = value as? String ?: ""
    private fun place(value: Any?) = text(value).ifBlank { "地点待确认" }

    // [title, place, group, weekday, first, last, teaching weeks, staggered?]
    // A JSON integer keeps all 60 week bits in a Long, including non-consecutive weeks.
    internal fun recurring(courses: List<Course>): JSONArray = JSONArray().apply {
        for (course in courses) {
            var weeks = 0L
            for (week in course.weeks) weeks = weeks or weekBit(week)
            val row = JSONArray().put(course.title).put(course.place).put(course.id)
                .put(course.weekday).put(course.first).put(course.last).put(weeks)
            if (course.staggered) row.put(true)
            put(row)
        }
    }

    // Boot and widget callbacks may receive a pre-upgrade snapshot before republish().
    private fun legacyRow(row: JSONObject): JSONArray? {
        val source = row.optJSONArray("weeks") ?: return null
        var weeks = 0L
        for (i in 0 until source.length()) weeks = weeks or weekBit(source.optInt(i))
        return JSONArray().put(row.opt("title")).put(row.opt("place")).put(row.opt("group"))
            .put(row.optInt("day")).put(row.optInt("first")).put(row.optInt("last")).put(weeks)
            .put(row.optBoolean("staggered"))
    }

    fun lessons(
        data: JSONObject, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault(),
    ): List<LiveLesson> {
        data.optJSONArray("recurring")?.let { rows ->
            return try {
                val semester = LocalDate.parse(data.optString("semester"))
                window(rows, semester, Instant.ofEpochMilli(now).atZone(zone).toLocalDate(), zone)
            } catch (_: DateTimeException) {
                emptyList()
            } catch (_: ArithmeticException) {
                // A valid ISO date can still be outside the epoch-millisecond range.
                emptyList()
            }
        }
        // The original snapshot stored absolute timestamps for every section.
        val array = data.optJSONArray("lessons") ?: return emptyList()
        val lessons = ArrayList<LiveLesson>()
        for (index in 0 until array.length()) {
            val row = array.optJSONObject(index) ?: continue
            val start = row.optLong("start"); val end = row.optLong("end")
            val title = text(row.opt("title")).trim()
            if (title.isBlank() || start <= 0 || end <= start) continue
            lessons.add(LiveLesson(title, place(row.opt("place")), start, end,
                row.optInt("section"), text(row.opt("group"))))
        }
        lessons.sortWith(byStart)
        return lessons
    }

    /** Only today's sections and the next teaching date are needed for display and alarm scheduling. */
    private fun window(rows: JSONArray, semester: LocalDate, today: LocalDate, zone: ZoneId): List<LiveLesson> {
        val todayOffset = today.toEpochDay() - semester.toEpochDay()
        if (todayOffset >= MAX_WEEKS * 7) return emptyList()
        val remainingWeeks = -1L shl (todayOffset.coerceAtLeast(0) / 7).toInt()
        var nextOffset = Long.MAX_VALUE
        val lessons = ArrayList<LiveLesson>()
        val future = ArrayList<LiveLesson>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONArray(i) ?: rows.optJSONObject(i)?.let(::legacyRow) ?: continue
            val day = row.optInt(3)
            val first = row.optInt(4)
            val last = row.optInt(5)
            if (day !in 1..7 || first !in 1..11 || last !in first..11) continue
            // optLong would truncate fractions and round string values through Double on Android.
            val mask = when (val value = row.opt(6)) {
                is Int -> value.toLong()
                is Long -> value
                else -> continue
            }
            if (mask !in 1L until (1L shl MAX_WEEKS)) continue
            var weeks = mask and remainingWeeks
            val weekday = Math.floorMod(day - semester.dayOfWeek.value, 7)
            val staggered = row.optBoolean(7)
            while (weeks != 0L) {
                val offset = weeks.countTrailingZeroBits() * 7L + weekday
                weeks = weeks and (weeks - 1)
                if (offset < todayOffset) continue
                if (offset > nextOffset) break
                val title = text(row.opt(0))
                if (title.isBlank()) break
                val place = place(row.opt(1))
                val group = text(row.opt(2))
                val target = if (offset == todayOffset) lessons else future
                if (offset > todayOffset && offset < nextOffset) {
                    nextOffset = offset
                    future.clear()
                }
                val date = semester.plusDays(offset)
                for (section in first..last) {
                    val start = date.atTime(LessonTimes.start(section, staggered)).atZone(zone).toInstant()
                    val end = date.atTime(LessonTimes.end(section, staggered)).atZone(zone).toInstant()
                    target.add(LiveLesson(title, place, start.toEpochMilli(), end.toEpochMilli(), section, group))
                }
                if (offset > todayOffset) break
            }
        }
        lessons.addAll(future)
        lessons.sortWith(byStart)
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
        val today = lessons.filterTo(ArrayList()) { it.start >= midnight && it.start < tomorrow && it.end > it.start }
        today.sortWith(byStart)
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

    internal fun nextBoundary(now: Long, state: LiveCourseState): Long {
        var boundary = state.tomorrow
        for (lesson in state.today) {
            if (lesson.start > now) boundary = minOf(boundary, lesson.start)
            if (lesson.end > now) boundary = minOf(boundary, lesson.end)
        }
        return boundary
    }

    fun nextWake(now: Long, lessons: List<LiveLesson>, state: LiveCourseState,
        dismissed: Boolean = false, zone: TimeZone = TimeZone.getDefault()): Long? {
        if (dismissed || state.phase == LiveCoursePhase.NONE) {
            var next = Long.MAX_VALUE
            for (lesson in lessons) {
                if (lesson.start >= state.tomorrow && lesson.end > lesson.start) next = minOf(next, lesson.start)
            }
            return if (next == Long.MAX_VALUE) null else dayStart(next, zone)
        }
        if (state.phase == LiveCoursePhase.COMPLETED) return state.tomorrow
        val boundary = nextBoundary(now, state)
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
