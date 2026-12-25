package com.pluvist.sachet.next

import java.time.LocalDate
import org.json.JSONObject
import org.jsoup.Jsoup

internal val examFeature = QueryFeature.all.single { it.key == "exams" }

internal fun ScheduleRefreshTarget.examParameters() = mapOf("cx_xnm" to xnm, "cx_xqm" to xqm)

private fun JSONObject.examText(key: String): String {
    if (isNull(key)) return ""
    val value = optString(key).trim()
    return if ('<' in value || '&' in value) Jsoup.parseBodyFragment(value).text().trim() else value
}

/** A positive row count with no usable records is not an empty exam schedule. */
internal fun List<JSONObject>.validatedExams(): List<JSONObject> {
    for (row in this) {
        val raw = row.examText("kssj")
        require(row.examText("kcmc").isNotEmpty() || row.examText("ksmc").isNotEmpty()) { "考试名称为空" }
        require(row.has("kssj") && (raw.isBlank() || raw.contains("待定") || raw.contains("未安排") ||
            ExamPresentation.parse(raw) != null)) { "考试时间格式异常" }
    }
    return this
}

/** A filtered search for another term must not evict the timetable's offline results. */
private fun JSONObject.matchesTerm(term: Pair<String, String>?): Boolean {
    val parameters = optJSONObject("parameters") ?: return false
    val year = parameters.optString("cx_xnm", parameters.optString("xnm"))
    val part = parameters.optString("cx_xqm", parameters.optString("xqm"))
    return term == null || (year.isBlank() || year == term.first) && (part.isBlank() || part == term.second)
}

internal fun JSONObject.forSchedule(term: Pair<String, String>?): JSONObject? =
    if (matchesTerm(term)) this else optJSONObject("schedule")?.takeIf { it.matchesTerm(term) }

internal fun JSONObject.scheduleExamCourses(semester: LocalDate, term: Pair<String, String>?): List<Course> {
    val cache = forSchedule(term) ?: return emptyList()
    val rows = cache.optJSONArray("rows") ?: return emptyList()
    val params = cache.getJSONObject("parameters")
    val exactTerm = term != null && params.optString("cx_xnm", params.optString("xnm")) == term.first &&
        params.optString("cx_xqm", params.optString("xqm")) == term.second
    val exams = linkedMapOf<String, Course>()
    for (i in 0 until rows.length()) {
        val row = rows.optJSONObject(i) ?: continue
        val time = ExamPresentation.parse(row.examText("kssj")) ?: continue
        val date = time.start.toLocalDate()
        val week = CourseClock.week(date, semester)
        if (week !in 1..60) continue
        if (!exactTerm) {
            // An all-terms response can contain exams in next semester's date range.
            val year = row.examText("xnm").ifBlank { row.examText("xnmc").take(4) }
            val part = row.examText("xqm").ifBlank {
                when (row.examText("xqmmc")) {
                    "1", "第一学期" -> "3"
                    "2", "第二学期" -> "12"
                    "3", "第三学期" -> "16"
                    else -> ""
                }
            }
            if (term != null && (year.isNotBlank() && year != term.first || part.isNotBlank() && part != term.second)) continue
            if ((term == null || part.isBlank()) && week > 26) continue
        }
        val title = row.examText("kcmc").ifBlank { row.examText("ksmc") }.ifBlank { "考试" }
        val place = row.examText("cdmc").ifBlank { row.examText("cdjc") }
        val id = "exam-${time.start}-${time.end.toLocalTime()}-$title-$place"
        // Section indices are only anchors for existing course UI. The grid uses the exact interval.
        val first = (1..11).firstOrNull { LessonTimes.end(it, false) > time.start.toLocalTime() } ?: 11
        exams[id] = Course(
            id = id, title = title, place = place, teacher = row.examText("jsxx"),
            weekday = date.dayOfWeek.value, first = first, last = first, weeks = setOf(week), exam = time,
        )
    }
    return exams.values.toList()
}
