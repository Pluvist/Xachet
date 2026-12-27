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
    private val now = 1_800_000_000_000L
    private val day = 86_400_000L

    private fun create(dir: File, name: String, age: Int = 40) = File(dir, name).apply {
        writeText("test")
        check(setLastModified(now - age * day))
    }

    @Test fun pruneOnlyKnownExpiredOutputs() {
        val cache = temp.newFolder("cache")
        val files = temp.newFolder("files")
        val queries = File(files, "native-query-cache/0123456789abcdefabcdef00").also { it.mkdirs() }
        val remove = listOf(create(cache, "sachet-transcript.pdf.new"), create(cache, "score_1234_5678.pdf"),
            create(cache, "sachet-transcript-550e8400-e29b-41d4-a716-446655440000.pdf.bak"),
            create(queries, "grades.json.new"))
        val keep = listOf(create(cache, "sachet-transcript.pdf", 0), create(cache, "user.pdf"),
            create(cache, "sachet-transcript-${"a".repeat(36)}.pdf"), create(cache, "score_1234_5678.pdf.bak"),
            create(queries, "exams.json.new", 0), create(queries, "unknown.json.new"),
            create(queries, "classrooms.json", 2), create(queries, "textbooks.json"),
            create(queries, "grades.json"), create(queries, "exams.json"), create(queries, "exams.json.bak"),
            create(files, "native-custom-courses.json"), create(files, "native-schedule.json"), create(files, "classrooms.json"))
        StorageMaintenance.prune(cache, files, now)
        keep.forEach { assertEquals(it.path, "test", it.readText()) }
        remove.forEach { assertFalse(it.path, it.exists()) }
    }

    @Test fun pruneOnlyStaleLegacyPickerCopies() {
        val cache = temp.newFolder("cache")
        val files = temp.newFolder("files")
        val picker = temp.newFolder("cache", "file_picker")
        val expired = File(picker, "${now - 2 * day}").also { it.mkdir() }
        create(expired, "课表.json")
        val mixed = File(picker, "${now - 3 * day}").also { it.mkdir() }
        val stale = create(mixed, "成绩.json")
        val keep = listOf(
            create(mixed, "成绩.pdf"), create(mixed, "recent.json", 0),
            create(File(mixed, "nested").also { it.mkdir() }, "课表.json"),
            create(File(picker, "$now").also { it.mkdir() }, "课表.json"),
            create(File(picker, "0${now - 2 * day}").also { it.mkdir() }, "课表.json"),
            create(File(picker, "manual").also { it.mkdir() }, "课表.json"),
            create(picker, "课表.json"), create(cache, "课表.json"),
            create(temp.newFolder("files", "class_schedule"), "课表.json"),
            create(temp.newFolder("files", "cached_data_zf"), "成绩.json"),
        )
        repeat(2) { StorageMaintenance.prune(cache, files, now) }
        assertFalse(expired.exists())
        assertFalse(stale.exists())
        keep.forEach { assertEquals(it.path, "test", it.readText()) }
    }

    @Test fun expiryRequiresAFullDayForBothPickerTimestampAndLastWrite() {
        val cache = temp.newFolder("cache")
        val files = temp.newFolder("files")
        val cutoff = now - day
        val picker = temp.newFolder("cache", "file_picker", cutoff.toString())
        val newer = temp.newFolder("cache", "file_picker", (cutoff + 1).toString())
        val expired = listOf(create(cache, "sachet-transcript.pdf", 1), create(picker, "old.json", 1))
        val almost = create(picker, "recent.json").apply { check(setLastModified(cutoff + 1)) }
        val justPicked = create(newer, "copy.json")
        val unknown = create(cache, "fixture-transcript.pdf").apply { check(setLastModified(0L)) }
        val reset = create(cache, "sachet-transcript.pdf.bak").apply { check(setLastModified(1000L)) }
        val future = create(cache, "sachet-transcript.pdf.new", -1)
        StorageMaintenance.prune(cache, files, now - 1)
        assertTrue(expired.all { it.isFile })
        StorageMaintenance.prune(cache, files, now)
        assertTrue(expired.none { it.exists() })
        assertTrue(almost.isFile && justPicked.isFile)
        StorageMaintenance.prune(cache, files, now + 1)
        assertFalse(almost.exists() || justPicked.exists())
        assertTrue(unknown.isFile && reset.isFile && future.isFile)
    }

    @Test fun invalidClockCannotExpireRecentFiles() {
        val cache = temp.newFolder("cache")
        val files = temp.newFolder("files")
        val fresh = create(cache, "sachet-transcript.pdf", 0)
        for (clock in listOf(0L, now - day, Long.MIN_VALUE, Long.MAX_VALUE)) {
            StorageMaintenance.prune(cache, files, clock)
            assertTrue("clock=$clock", fresh.isFile)
        }
    }

    @Test fun preserveOfflineSnapshotsAndIgnoreLookalikePaths() {
        val cache = temp.newFolder("cache")
        val files = temp.newFolder("files")
        val owner = temp.newFolder("files", "native-query-cache", "0123456789abcdefabcdef00")
        val other = temp.newFolder("files", "native-query-cache", "manual")
        val backup = """{"parameters":{"xnm":"2026"},"rows":[{"kcmc":"物理"}]}"""
        val snapshot = LocalJsonCodec.encodeQuery(
            """{"parameters":{},"rows":[],"schedule":$backup,"note":"${"A".repeat(8192)}"}"""
        )
        val keep = listOf(
            File(owner, "exams.json"), File(owner, "exams.json.bak"), File(owner, "textbooks.json"),
            File(owner, "classrooms.json"), File(other, "grades.json.new"), File(files, "grades.json.new"),
            File(temp.newFolder("files", "Downloads"), "sachet-transcript.pdf"),
        )
        keep.forEach {
            it.writeBytes(snapshot)
            check(it.setLastModified(now - 365 * day))
        }
        StorageMaintenance.prune(cache, files, now)
        keep.forEach { assertArrayEquals(it.path, snapshot, it.readBytes()) }
        val restored = LocalJsonCodec.parse(File(owner, "exams.json").readBytes())
        assertEquals(JSONObject(backup).toString(), restored?.optJSONObject("schedule").toString())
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
