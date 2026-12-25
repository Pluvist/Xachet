package com.pluvist.sachet.next

import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

/** Empty lists are authoritative. An exception means this part must not replace good data. */
internal inline fun <T> fetchSchedulePart(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    Result.failure(failure)
}

internal class ScheduleWarnings {
    private val retained = mutableListOf<String>()
    private val missing = mutableListOf<String>()

    fun failed(part: String, reused: Boolean) {
        (if (reused) retained else missing).add(part)
    }

    fun message(): String? = buildList {
        if (retained.isNotEmpty()) add("${retained.joinToString("、")}刷新失败，已保留上次数据")
        if (missing.isNotEmpty()) add("${missing.joinToString("、")}刷新失败，暂无可用缓存")
    }.joinToString("；").ifEmpty { null }
}

internal fun parseTheory(body: String): JSONArray {
    val root = JSONObject(body)
    val rows = root.getJSONArray("kbList")
    // Validate the entire response before opening the atomic file.
    val courses = CourseParser.fromServer(root)
    require(courses.all { it.title.isNotBlank() && it.title != "null" }) { "课程名称为空" }
    return rows
}

internal fun parseExperiments(body: String): List<Course> {
    val root = JSONObject(body)
    val rows = root.getJSONArray("items")
    require(root.optInt("totalResult", rows.length()) <= rows.length()) { "实验课记录不完整" }
    return CourseParser.parseExperimentRows(rows)
}

internal fun JSONObject.matchesSchedule(target: ScheduleRefreshTarget, owner: String, studentId: String): Boolean {
    return AcademicProtocol.cachedScheduleTerm(this) == (target.xnm to target.xqm) && belongsTo(owner, studentId)
}

internal fun JSONObject.belongsTo(owner: String, studentId: String): Boolean {
    val savedOwner = optString("nativeOwner")
    if (savedOwner.isNotBlank()) return savedOwner == owner
    val oldId = optJSONObject("xsxx")?.optString("XH").orEmpty()
    return oldId.isBlank() || oldId == studentId
}

/** The caller only passes an account- and term-matched previous snapshot. */
internal fun mergeSchedule(
    target: ScheduleRefreshTarget, owner: String, previous: JSONObject?,
    theory: JSONArray?, experiments: List<Course>?, includeExperiments: Boolean,
    warnings: ScheduleWarnings,
): JSONObject {
    val rows = theory ?: previous?.optJSONArray("kbList")
        ?: error("理论课表刷新失败，缺少本学期缓存，原课表未更改")
    if (theory == null) warnings.failed("理论课表", true)
    val result = JSONObject().put("nativeOwner", owner)
        .put("xsxx", JSONObject().put("XNM", target.xnm).put("XQM", target.xqm))
        .put("kbList", rows)
    val key = CourseParser.EXPERIMENT_COURSES_KEY
    if (!includeExperiments && theory == null) {
        // A failed theory-only import did not change the saved file.
        previous?.optJSONArray(key)?.let { result.put(key, it) }
    } else if (includeExperiments) {
        if (experiments != null) {
            result.put(key, CourseParser.serializeExperimentCourses(experiments))
        } else {
            val old = previous?.optJSONArray(key)
            warnings.failed("实验课表", old != null)
            if (old != null) result.put(key, old)
        }
    }
    return result
}
