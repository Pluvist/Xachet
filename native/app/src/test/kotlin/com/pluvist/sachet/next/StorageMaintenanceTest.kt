package com.pluvist.sachet.next

import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StorageMaintenanceTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun pruneOnlyKnownExpiredOutputs() {
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        val cache = temp.newFolder("cache")
        val files = temp.newFolder("files")
        val queries = File(files, "native-query-cache/0123456789abcdefabcdef00").also { it.mkdirs() }
        fun create(dir: File, name: String, age: Int = 40) = File(dir, name).apply {
            writeText("test")
            check(setLastModified(now - age * day))
        }
        val remove = listOf(create(cache, "sachet-transcript.pdf.new"), create(cache, "score_1234_5678.pdf"),
            create(queries, "grades.json.new"), create(queries, "classrooms.json", 2), create(queries, "textbooks.json"))
        val keep = listOf(create(cache, "sachet-transcript.pdf", 0), create(cache, "user.pdf"),
            create(queries, "grades.json"), create(queries, "exams.json"), create(queries, "exams.json.bak"),
            create(files, "native-custom-courses.json"), create(files, "native-schedule.json"), create(files, "classrooms.json"))
        StorageMaintenance.prune(cache, files, now)
        assertTrue(keep.all { it.readText() == "test" })
        assertTrue(remove.none { it.exists() })
    }

    @Test fun widgetWindowMatchesFullTermIncludingBreaksAndLateClasses() {
        val semester = LocalDate.of(2026, 9, 7)
        val zone = ZoneId.of("Asia/Shanghai")
        val data = listOf(
            Course("a", "物理", "逸夫楼", "", 1, 1, 2, setOf(1, 3, 60)),
            Course("b", "高数", "一教", "", 1, 3, 4, setOf(1, 2, 3)),
            Course("c", "英语", "二教", "", 6, 5, 6, setOf(2, 3, 21)),
        )
        val saved = JSONObject().put("semester", semester.toString()).put("recurring", CourseTimeline.recurring(data))
        val parsed = JSONObject(saved.toString())
        val full = CourseClock.remainingTerm(data, semester, semester, zone)
        for (offset in listOf(-1L, 0, 1, 7, 12, 14, 30, 148, 413, 420)) {
            val day = semester.plusDays(offset)
            val now = day.atTime(8, 22).atZone(zone).toInstant().toEpochMilli()
            val future = full.map { it.start.atZone(zone).toLocalDate() }.firstOrNull { it > day }
            val expected = full.filter { it.start.atZone(zone).toLocalDate() in listOf(day, future) }.map {
                LiveLesson(it.course.title, it.course.place, it.start.toEpochMilli(), it.end.toEpochMilli(), it.section, it.course.id)
            }
            assertEquals("offset $offset", expected, CourseTimeline.lessons(parsed, now, zone))
        }
    }

    @Test fun recurringStorageDoesNotRepeatMetadataPerSection() {
        val semester = LocalDate.of(2026, 9, 7)
        val data = (1..20).map { Course("course-$it", "课程$it", "第一教学楼101", "", 1, 1, 2, (1..16).toSet()) }
        val flat = JSONArray()
        CourseClock.remainingTerm(data, semester, semester, ZoneId.of("Asia/Shanghai")).forEach {
            flat.put(JSONObject().put("title", it.course.title).put("place", it.course.place)
                .put("start", it.start.toEpochMilli()).put("end", it.end.toEpochMilli())
                .put("section", it.section).put("group", it.course.id))
        }
        val oldSize = flat.toString().toByteArray().size
        val newSize = CourseTimeline.recurring(data).toString().toByteArray().size
        println("timeline bytes $oldSize -> $newSize")
        assertTrue(newSize < oldSize / 10)
    }
}
