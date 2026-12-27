package com.pluvist.sachet.next

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.TimeZone

class CourseTimelineTest {
    private val zone = TimeZone.getTimeZone("Asia/Shanghai")
    private fun at(value: String, tz: TimeZone = zone) =
        SimpleDateFormat("yyyy-MM-dd HH:mm").apply { timeZone = tz }.parse(value)!!.time
    private fun t(time: String) = at("2026-10-16 $time")
    private val first get() = LiveLesson("数学", "逸夫楼201", t("08:10"), t("08:55"))
    private val second get() = LiveLesson("数学", "逸夫楼201", t("09:05"), t("09:50"))
    private val afternoon get() = LiveLesson("物理", "第一教学楼102", t("14:00"), t("14:45"))
    private val lessons get() = listOf(afternoon, second, first)
    private fun state(time: String, source: List<LiveLesson> = lessons) = CourseTimeline.resolve(t(time), source, zone)

    private fun legacyRows(courses: List<Course>) = JSONArray().apply {
        for (course in courses) put(JSONObject()
            .put("title", course.title).put("place", course.place).put("group", course.id)
            .put("day", course.weekday).put("weeks", JSONArray(course.weeks.sorted()))
            .put("first", course.first).put("last", course.last).put("staggered", course.staggered))
    }

    @Test fun compactAndLegacySnapshotsPreserveSparseWeeksAndStaggeredSections() {
        val start = LocalDate.of(2026, 10, 14) // Wednesday
        val courses = listOf(
            Course("a", "数学", "逸夫楼201", "", 5, 1, 2, setOf(60, 1)),
            Course("b", "物理", "", "", 1, 11, 11, setOf(1, 2, 60)),
        )
        val full = CourseClock.remainingTerm(courses, start, start, zone.toZoneId())
        for (rows in listOf(legacyRows(courses), CourseTimeline.recurring(courses))) {
            val data = JSONObject(JSONObject().put("semester", start.toString()).put("recurring", rows).toString())
            for (offset in listOf(-10L, 0L, 2L, 3L, 5L, 7L, 12L, 13L, 415L, 418L, 420L, 448L)) {
                val day = start.plusDays(offset)
                val now = day.atStartOfDay(zone.toZoneId()).toInstant().toEpochMilli()
                val next = full.map { it.start.atZone(zone.toZoneId()).toLocalDate() }.firstOrNull { it > day }
                val expected = full.filter { it.start.atZone(zone.toZoneId()).toLocalDate() in listOf(day, next) }
                    .map { LiveLesson(it.course.title, it.course.place.ifBlank { "地点待确认" },
                        it.start.toEpochMilli(), it.end.toEpochMilli(), it.section, it.course.id) }
                assertEquals("offset $offset", expected, CourseTimeline.lessons(data, now, zone.toZoneId()))
            }
        }
    }

    @Test fun compactSnapshotIsStableAndSmallerThanKeyedRows() {
        val courses = (1..20).map { Course("course-$it", "课程$it", "第一教学楼101", "", 1, 1, 2, (1..16).toSet()) }
        val encoded = CourseTimeline.recurring(courses).toString()
        assertEquals(encoded, CourseTimeline.recurring(courses.map { it.copy(weeks = (16 downTo 1).toSet()) }).toString())
        val before = legacyRows(courses).toString().toByteArray().size
        val after = encoded.toByteArray().size
        println("recurring bytes $before -> $after")
        assertTrue(after < before / 2)
    }

    @Test fun invalidWeeksCannotWrapIntoValidCoursesOrMaskFutureRows() {
        val courses = listOf(
            Course("bad", "无效", "", "", 5, 1, 2, setOf(-63, 0, 61, 65)),
            Course("valid", "数学", "逸夫楼201", "", 5, 1, 1, setOf(1)),
        )
        val rows = CourseTimeline.recurring(courses)
            .put(JSONArray().put("坏数据").put("").put("bad").put(5).put(1).put(2).put(-1L))
            .put(JSONArray().put("字段不全"))
            .put(JSONObject().put("day", 5))
        val data = JSONObject().put("semester", "2026-10-14").put("recurring", rows)
        assertEquals(listOf(first.copy(section = 1, group = "valid")),
            CourseTimeline.lessons(data, t("08:10"), zone.toZoneId()))
    }

    @Test fun widgetBoundariesExcludeNotificationOnlyReminders() {
        fun boundary(time: String) = CourseTimeline.nextBoundary(t(time), state(time))
        assertEquals(t("08:10"), boundary("07:00"))
        assertEquals(t("08:55"), boundary("08:10"))
        assertEquals(t("09:05"), boundary("08:55"))
        assertEquals(at("2026-10-17 00:00"), boundary("14:45"))
    }

    @Test fun emptyOrCorruptSnapshotsCannotResurrectCoursesOrScheduleNotifications() {
        val flat = JSONArray().put(JSONObject().put("title", "旧课").put("start", first.start).put("end", first.end))
        val rows = CourseTimeline.recurring(listOf(Course("a", "数学", "", "", 5, 1, 1, setOf(1))))
        val now = t("08:15")
        for (data in listOf(
            JSONObject(), JSONObject().put("lessons", JSONArray()),
            JSONObject().put("semester", "2026-10-14").put("recurring", CourseTimeline.recurring(emptyList())).put("lessons", flat),
            JSONObject().put("semester", "not-a-date").put("recurring", rows),
            JSONObject().put("semester", LocalDate.MAX.toString()).put("recurring", rows),
        )) {
            val lessons = CourseTimeline.lessons(data, now, zone.toZoneId())
            val state = CourseTimeline.resolve(now, lessons, zone)
            assertTrue(lessons.isEmpty())
            assertEquals(LiveCoursePhase.NONE, state.phase)
            assertFalse(CourseTimeline.promote(state, now))
            assertNull(CourseTimeline.nextWake(now, lessons, state, zone = zone))
        }
    }

    @Test fun nullOrNonTextFieldsDoNotCreatePhantomLessonsInAnyFormat() {
        fun flat(title: Any) = JSONObject().put("title", title).put("place", JSONObject.NULL)
            .put("group", JSONObject.NULL).put("start", t("08:00")).put("end", t("08:45")).put("section", 1)
        fun keyed(title: Any) = JSONObject().put("title", title).put("place", JSONObject.NULL)
            .put("group", JSONObject.NULL).put("day", 5).put("weeks", JSONArray().put(1)).put("first", 1).put("last", 1)
        fun compact(title: Any, weeks: Any = 1) = JSONArray().put(title).put(JSONObject.NULL).put(JSONObject.NULL)
            .put(5).put(1).put(1).put(weeks)
        val flatRows = JSONArray().put(flat(42)).put(flat(JSONObject.NULL)).put(flat("数学"))
        val keyedRows = JSONArray().put(keyed(false)).put(keyed(JSONObject.NULL)).put(keyed("数学"))
        val compactRows = JSONArray().put(compact(JSONObject.NULL)).put(compact(42)).put(compact("数学"))
            .put(compact("错误周次", 1.5)).put(compact("错误周次", "1"))
        val expected = LiveLesson("数学", "地点待确认", t("08:00"), t("08:45"), section = 1)
        for (data in listOf(
            JSONObject().put("lessons", flatRows),
            JSONObject().put("semester", "2026-10-14").put("recurring", keyedRows),
            JSONObject().put("semester", "2026-10-14").put("recurring", compactRows),
        )) {
            assertEquals(listOf(expected), CourseTimeline.lessons(JSONObject(data.toString()), t("08:10"), zone.toZoneId()))
        }
    }

    @Test fun everyDayOfSixtyWeeksMatchesFullScheduleAndNextTeachingMidnightAcrossDst() {
        val tz = TimeZone.getTimeZone("America/New_York")
        val id = tz.toZoneId()
        val start = LocalDate.of(2026, 2, 25)
        val courses = listOf(
            Course("sun", "实验", "逸夫楼", "", 7, 1, 2, (1..60).toSet()),
            Course("mon", "周一", "一教", "", 1, 3, 3, (1..60 step 2).toSet()),
            Course("wed", "周三", "二教", "", 3, 11, 11, setOf(1, 32, 53, 54, 60)),
            Course("tue", "周二", "三教", "", 2, 7, 8, setOf(2, 59, 60)),
        )
        val full = CourseClock.remainingTerm(courses, start, start, id).groupBy { it.start.atZone(id).toLocalDate() }
            .mapValues { (_, sections) -> sections.map {
                LiveLesson(it.course.title, it.course.place, it.start.toEpochMilli(), it.end.toEpochMilli(), it.section, it.course.id)
            } }
        for (rows in listOf(legacyRows(courses), CourseTimeline.recurring(courses))) {
            val snapshot = JSONObject(JSONObject().put("semester", start.toString()).put("recurring", rows).toString())
            for (offset in -1L..420L) {
                val day = start.plusDays(offset)
                val now = day.atStartOfDay(id).toInstant().toEpochMilli()
                val nextDay = full.keys.firstOrNull { it > day }
                val lessons = CourseTimeline.lessons(snapshot, now, id)
                val state = CourseTimeline.resolve(now, lessons, tz)
                assertEquals(day.toString(), full[day].orEmpty() + full[nextDay].orEmpty(), lessons)
                assertEquals(day.toString(), full[day].orEmpty(), state.today)
                assertEquals(day.plusDays(1).atStartOfDay(id).toInstant().toEpochMilli(), state.tomorrow)
                assertEquals(day.toString(), nextDay?.atStartOfDay(id)?.toInstant()?.toEpochMilli(),
                    CourseTimeline.nextWake(now, lessons, state, dismissed = true, zone = tz))
            }
        }
    }

    @Test fun refreshAfterUpgradeDoesNotChangePromotionCountdownOrCompletion() {
        val courses = listOf(Course("math", "数学", "逸夫楼201", "", 5, 1, 2, setOf(1, 3)))
        val flat = JSONArray()
        for (lesson in listOf(second, first)) flat.put(JSONObject()
            .put("title", lesson.title).put("place", lesson.place).put("group", "math")
            .put("start", lesson.start).put("end", lesson.end))
        flat.put(JSONObject().put("title", "数学").put("start", at("2026-10-30 08:10")).put("end", at("2026-10-30 08:55")))
        for (snapshot in listOf(
            JSONObject().put("lessons", flat),
            JSONObject().put("semester", "2026-10-12").put("recurring", legacyRows(courses)),
            JSONObject().put("semester", "2026-10-12").put("recurring", CourseTimeline.recurring(courses)),
        )) {
            for (time in listOf("07:39", "07:40", "08:05", "08:10", "08:55", "09:05", "09:50")) {
                val now = t(time)
                val lessons = CourseTimeline.lessons(snapshot, now, zone.toZoneId())
                val actual = CourseTimeline.resolve(now, lessons, zone)
                val expected = state(time, listOf(first, second))
                assertEquals(expected.phase, actual.phase)
                assertEquals(CourseTimeline.present(expected, now), CourseTimeline.present(actual, now))
                assertEquals(CourseTimeline.nextWake(now, expected.today, expected, zone = zone),
                    CourseTimeline.nextWake(now, lessons, actual, zone = zone))
                assertEquals(at("2026-10-30 00:00"), CourseTimeline.nextWake(now, lessons, actual, dismissed = true, zone = zone))
            }
        }
    }

    @Test fun lessonParserPreservesSectionAndSkipsCorruptRows() {
        val lessons = org.json.JSONArray()
            .put(org.json.JSONObject().put("title", "数学").put("place", "")
                .put("start", t("08:00")).put("end", t("08:45")).put("section", 1).put("group", "math"))
            .put(org.json.JSONObject().put("title", "坏").put("start", t("10:20")).put("end", t("10:10")))
            .put("not a lesson")
        val parsed = CourseTimeline.lessons(org.json.JSONObject().put("lessons", lessons)).single()
        assertEquals(1, parsed.section)
        assertEquals("math", parsed.group)
        assertEquals("地点待确认", parsed.place)
    }

    @Test fun emptyDayNeverProducesAnActivityEvenWithFutureCachedCourses() {
        val tomorrow = LiveLesson("明天", "教三", at("2026-10-17 08:00"), at("2026-10-17 08:45"))
        val empty = state("12:00", listOf(tomorrow))
        assertEquals(LiveCoursePhase.NONE, empty.phase)
        assertNull(empty.current); assertNull(empty.next)
        assertFalse(CourseTimeline.promote(empty, t("12:00")))
        assertEquals(at("2026-10-17 00:00"), CourseTimeline.nextWake(t("12:00"), listOf(tomorrow), empty, zone = zone))
        assertNull(CourseTimeline.nextWake(t("12:00"), emptyList(), state("12:00", emptyList()), zone = zone))
    }

    @Test fun firstLessonIsShownBeforeClassAndStartsInclusively() {
        val waiting = state("08:09")
        assertEquals(LiveCoursePhase.WAITING, waiting.phase)
        assertEquals(first, waiting.next)
        val current = state("08:10")
        assertEquals(LiveCoursePhase.IN_CLASS, current.phase)
        assertEquals(first, current.current)
        assertEquals(second, current.next)
        assertEquals(45 * 60_000L, current.current!!.end - t("08:10"))
    }

    @Test fun exactEndSwitchesToNextClassWithCorrectLocationDuringTheBreak() {
        val end = state("08:55")
        assertEquals(LiveCoursePhase.WAITING, end.phase)
        assertNull(end.current)
        assertEquals(second, end.next)
        assertEquals(LiveCoursePhase.IN_CLASS, state("09:05").phase)
        val lunch = state("09:50")
        assertEquals(LiveCoursePhase.WAITING, lunch.phase)
        assertEquals("第一教学楼102", lunch.next!!.place)
        assertEquals(t("14:00"), lunch.next!!.start)
    }

    @Test fun afterLastClassCompletesTodayWithoutSubstitutingTomorrow() {
        val tomorrow = LiveLesson("明天", "教三", at("2026-10-17 08:00"), at("2026-10-17 08:45"))
        val end = state("14:45", lessons + tomorrow)
        assertEquals(LiveCoursePhase.COMPLETED, end.phase)
        assertNull(end.current); assertNull(end.next)
        assertFalse(CourseTimeline.promote(end, t("14:45")))
        assertEquals(at("2026-10-17 00:00"), CourseTimeline.nextWake(t("14:45"), lessons + tomorrow, end, zone = zone))
        assertEquals(LiveCoursePhase.NONE, CourseTimeline.resolve(at("2026-10-17 00:00"), lessons, zone).phase)
    }

    @Test fun promotionStartsNearFirstClassAndStopsWhenFinished() {
        assertFalse(CourseTimeline.promote(state("07:39"), t("07:39")))
        assertTrue(CourseTimeline.promote(state("07:40"), t("07:40")))
        assertTrue(CourseTimeline.promote(state("08:30"), t("08:30")))
        assertTrue(CourseTimeline.promote(state("12:00"), t("12:00")))
        assertFalse(CourseTimeline.promote(state("18:00"), t("18:00")))
    }

    @Test fun alarmsAdvanceAtPromotionStartFiveMinMarkClassStartEndAndNextClass() {
        fun wake(time: String) = CourseTimeline.nextWake(t(time), lessons, state(time), zone = zone)
        assertEquals(t("07:40"), wake("06:00"))
        assertEquals(t("08:05"), wake("07:40"))
        assertEquals(t("08:10"), wake("08:05"))
        assertEquals(t("08:55"), wake("08:10"))
        assertEquals(t("09:00"), wake("08:55"))
        assertEquals(t("09:05"), wake("09:00"))
        assertEquals(t("09:50"), wake("09:05"))
    }

    @Test fun courseLivePresentationFormatsInClassBreaksAndFocusDemotionCorrectly() {
        // In-class: title shows course + countdown, content shows next course + place, progress bar enabled, shortText is countdown
        val inClass = CourseTimeline.present(state("08:15"), t("08:15"), focusLiveActive = false)
        assertEquals("数学 · 40:00", inClass.title)
        assertEquals("下一节：数学 · 逸夫楼201", inClass.content)
        assertEquals("40:00", inClass.shortText)
        assertTrue(inClass.hasProgress)
        assertEquals(45 * 60, inClass.progressMax)
        assertEquals(5 * 60, inClass.progressCurrent)
        assertTrue(inClass.requestPromoted)

        // Break <= 5 min remaining (09:02 -> 09:05): collapsed shows countdown
        val shortBreak = CourseTimeline.present(state("09:02"), t("09:02"), focusLiveActive = false)
        assertEquals("数学 · 03:00", shortBreak.title)
        assertEquals("上课地点：逸夫楼201", shortBreak.content)
        assertEquals("03:00", shortBreak.shortText)
        assertFalse(shortBreak.hasProgress)
        assertTrue(shortBreak.requestPromoted)

        // Break > 5 min remaining (10:00 -> 14:00): collapsed shows classroom place
        val longBreak = CourseTimeline.present(state("10:00"), t("10:00"), focusLiveActive = false)
        assertEquals("物理 · 04:00:00", longBreak.title)
        assertEquals("上课地点：第一教学楼102", longBreak.content)
        assertEquals("一教楼102", longBreak.shortText)
        assertFalse(longBreak.hasProgress)
        assertTrue(longBreak.requestPromoted)

        // When Tomato Focus Live Activity occupies the promoted slot, Course Live Activity demotes to regular notification
        val demotedInClass = CourseTimeline.present(state("08:15"), t("08:15"), focusLiveActive = true)
        assertFalse(demotedInClass.requestPromoted)
        val demotedBreak = CourseTimeline.present(state("09:02"), t("09:02"), focusLiveActive = true)
        assertFalse(demotedBreak.requestPromoted)
    }

    @Test fun dismissalSkipsTheRestOfTodayAndResumesOnNextTeachingDay() {
        val future = LiveLesson("下周", "教三", at("2026-10-19 08:00"), at("2026-10-19 08:45"))
        assertEquals(at("2026-10-19 00:00"),
            CourseTimeline.nextWake(t("08:30"), lessons + future, state("08:30"), dismissed = true, zone = zone))
        assertNull(CourseTimeline.nextWake(t("08:30"), lessons, state("08:30"), dismissed = true, zone = zone))
    }

    @Test fun unsortedAndInvalidCoursesCannotCreatePhantomLessons() {
        val invalid = first.copy(start = t("10:00"), end = t("09:00"))
        assertEquals(listOf(first, second, afternoon), state("08:30", lessons + invalid).today)
        assertEquals(LiveCoursePhase.NONE, state("08:30", listOf(invalid)).phase)
    }

    @Test fun midnightUsesCalendarDaysAcrossDaylightSavingTime() {
        val tz = TimeZone.getTimeZone("America/New_York")
        val now = at("2026-03-08 12:00", tz)
        val day = CourseTimeline.resolve(now, emptyList(), tz)
        assertEquals(at("2026-03-08 00:00", tz), day.midnight)
        assertEquals(at("2026-03-09 00:00", tz), day.tomorrow)
        assertEquals(23 * 60 * 60_000L, day.tomorrow - day.midnight)
    }

    @Test fun numericCountdownRoundsWithoutWordsAndClampsAtZero() {
        assertEquals("45:00", CourseTimeline.countdown(2_700_000))
        assertEquals("42:18", CourseTimeline.countdown(2_538_000))
        assertEquals("00:01", CourseTimeline.countdown(1))
        assertEquals("00:00", CourseTimeline.countdown(-1))
        assertEquals("01:00:00", CourseTimeline.countdown(3_600_000))
        assertTrue(CourseTimeline.countdown(2_538_000).matches(Regex("[0-9:]+")))
    }

    @Test fun compactChipRetainsTimeAndRecognizableBuildingName() {
        assertEquals("信科楼204", CourseTimeline.compactPlace("信息科技大楼204"))
        assertEquals("逸夫楼201", CourseTimeline.compactPlace("逸夫楼201"))
        assertEquals("三教楼217", CourseTimeline.compactPlace("第三教学楼217"))
        assertEquals("一教楼102", CourseTimeline.compactPlace("第一教学楼102"))
        assertEquals("体育馆", CourseTimeline.compactPlace("  体育馆  "))
        assertEquals("信科B204", CourseTimeline.compactPlace("信息科技大楼 B204"))
        assertEquals("研创1203", CourseTimeline.compactPlace("研创新实验大楼1203"))
        assertEquals("123456", CourseTimeline.compactPlace("信息科技大楼123456"))
        assertEquals("信科楼204", CourseTimeline.compactPlace("信息科技大楼 204室"))
    }
}
