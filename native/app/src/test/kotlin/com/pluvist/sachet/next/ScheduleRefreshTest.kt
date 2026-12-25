package com.pluvist.sachet.next

import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ScheduleRefreshTest {
    private val target = ScheduleRefreshTarget("2026", "3", null)
    private fun rows(name: String) = parseTheory("""{"kbList":[{"kcmc":"$name","xqj":1,"jc":"1-2节","zcd":"1-12周"}]}""")
    private val lab = Course("lab", "实验", "", "", 3, 2, 4, setOf(1, 3), isExperiment = true)
    private val old = mergeSchedule(target, "a", null, rows("原课程"), listOf(lab), true, ScheduleWarnings())

    @Test fun failedLabsKeepOnlyPreviousLabs() {
        val warnings = ScheduleWarnings()
        val merged = mergeSchedule(target, "a", old, rows("新课程"), null, true, warnings)
        assertEquals(listOf("新课程", "实验"), CourseParser.fromServer(merged).map { it.title })
        assertEquals("实验课表刷新失败，已保留上次数据", warnings.message())
    }

    @Test fun failedTheoryCanStillUpdateLabs() {
        val warnings = ScheduleWarnings()
        val merged = mergeSchedule(target, "a", old, null, listOf(lab.copy(title="新实验")), true, warnings)
        assertEquals(listOf("原课程", "新实验"), CourseParser.fromServer(merged).map { it.title })
        assertEquals("理论课表刷新失败，已保留上次数据", warnings.message())
    }

    @Test fun emptyIsDifferentFromFailureOrOptOut() {
        val warnings = ScheduleWarnings()
        val empty = mergeSchedule(target, "a", old, JSONArray(), emptyList(), true, warnings)
        assertTrue(CourseParser.fromServer(empty).isEmpty())
        val disabled = mergeSchedule(target, "a", old, rows("新课程"), null, false, warnings)
        assertFalse(disabled.has(CourseParser.EXPERIMENT_COURSES_KEY))
        assertNull(warnings.message())
        val reuseEmpty = mergeSchedule(target, "a", empty, null, null, true, warnings)
        assertTrue(CourseParser.fromServer(reuseEmpty).isEmpty())
        warnings.failed("考试安排", false)
        assertEquals("理论课表、实验课表刷新失败，已保留上次数据；考试安排刷新失败，暂无可用缓存", warnings.message())
    }

    @Test fun rejectWrongAccountTermAndInvalidResponses() {
        assertFalse(old.matchesSchedule(target, "b", ""))
        assertFalse(old.matchesSchedule(target.copy(xqm = "12"), "a", ""))
        assertTrue(old.matchesSchedule(target, "a", ""))
        assertTrue(fetchSchedulePart { parseTheory("{}") }.isFailure)
        assertTrue(fetchSchedulePart { parseExperiments("{}") }.isFailure)
        assertTrue(fetchSchedulePart { parseExperiments("""{"items":[],"totalResult":2}""") }.isFailure)
        assertTrue(fetchSchedulePart { listOf(JSONObject().put("kcmc","物理").put("kssj","bad")).validatedExams() }.isFailure)
        assertTrue(parseExperiments("""{"items":[]}""").isEmpty())
        assertTrue(fetchSchedulePart {
            AcademicProtocol.queryRows(emptyMap()) { """{"items":[],"totalResult":3}""" }
        }.isFailure)
        assertEquals(1, CourseParser.fromServer("""{"kbList":[{"xqj":"1","kcmc":"英语","zcd":"1周","jc":"2节"}]}""").single().weekday)
        assertThrows(CancellationException::class.java) { fetchSchedulePart<Unit> { throw CancellationException() } }
    }
}
