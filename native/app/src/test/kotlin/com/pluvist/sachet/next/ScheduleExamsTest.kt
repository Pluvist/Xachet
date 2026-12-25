package com.pluvist.sachet.next

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ScheduleExamsTest {
    private val term = "2026" to "3"
    private val start = LocalDate.of(2026, 9, 7)
    private val params = mapOf("cx_xnm" to "2026", "cx_xqm" to "3")
    private val row = JSONObject().put("kssj", "2026-09-16（09：11～11：37）")
        .put("kcmc", "<b>高数</b>").put("cdmc", "逸夫楼201")

    private fun cache(parameters: Map<String, String>, vararg rows: JSONObject) =
        JSONObject().put("parameters", JSONObject(parameters)).put("rows", JSONArray(rows.toList()))

    @Test fun actualTimesAreUsedOnlyOnceAndDoNotFollowBuildingRoutines() {
        val list = cache(params, row, row, JSONObject(), JSONObject().put("kssj", "待定"))
            .scheduleExamCourses(start, term)
        val exam = list.single()
        assertEquals("高数", exam.title)
        assertEquals("逸夫楼201", exam.place)
        assertFalse(exam.isCustom)
        assertFalse(exam.staggered)
        assertEquals(setOf(2), exam.weeks)
        assertEquals(3, exam.weekday)
        assertEquals(LocalTime.of(9, 11) to LocalTime.of(11, 37), exam.interval())
        val zone = ZoneId.of("Asia/Shanghai")
        val day = start.plusDays(9)
        val item = CourseClock.onDate(list, start, day, zone).single()
        assertEquals(exam.exam!!.start.atZone(zone).toInstant(), item.start)
        assertEquals(exam.exam.end.atZone(zone).toInstant(), item.end)
        assertTrue(CourseClock.onDate(list, start, day.plusWeeks(1), zone).isEmpty())
        val course = Course("custom-1", "绘画", "", "", 3, 1, 2, setOf(2))
        assertThrows(IllegalArgumentException::class.java) { requireAvailableCourseTime(course, list) }
        requireAvailableCourseTime(course.copy(weeks = setOf(3)), list)
    }

    @Test fun switchingExamSearchDoesNotOverwriteOfflineSchedule() {
        val previous = cache(params, row)
        val other = cache(mapOf("xnm" to "2026", "xqm" to "12"), row)
        assertTrue(other.scheduleExamCourses(start, term).isEmpty())
        other.put("schedule", previous)
        assertSame(previous, other.forSchedule(term))
        assertEquals(1, other.scheduleExamCourses(start, term).size)
        assertTrue(cache(params).put("schedule", previous).scheduleExamCourses(start, term).isEmpty())
    }

    @Test fun allTermsFilterAndFallbackFields() {
        val other = JSONObject(row.toString()).put("xqm", "12").put("kcmc", "其他学期")
        val fallback = JSONObject().put("kssj", "2026-09-16(15:00-17:00)").put("ksmc", "英语")
            .put("cdjc", "一教101").put("xnmc", "2026-2027").put("xqmmc", "第一学期")
        val exam = cache(emptyMap(), other, fallback).scheduleExamCourses(start, term).single()
        assertEquals("英语", exam.title)
        assertEquals("一教101", exam.place)
    }

    @Test fun requestUsesTimetableTerm() {
        val request = AcademicRequests.parameters("exams", ScheduleRefreshTarget("2026", "12", start).examParameters())
        assertEquals("2026", request["xnm"])
        assertEquals("12", request["xqm"])
    }
}
