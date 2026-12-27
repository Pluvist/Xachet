package com.pluvist.sachet.next

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ScheduleStorageTest {
    @Test fun rejectIncompleteImportsBeforeReplacingTheSnapshot() {
        assertThrows(IllegalArgumentException::class.java) {
            CourseParser.forImport("""[[{"item":0,"title":"数学","weeks":[]}]]""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            CourseParser.forImport("""{"kbList":[],"experimentCourses":[{"title":"实验","weeks":[]}]}""")
        }
    }

    @Test fun legacyImportKeepsExperimentsAndIsStableAfterConversion() {
        val legacy = """[[{"title":"数学","weeks":[1,3],"item":0},{"title":"实验","weeks":[2,4],"item":1,"isExperimentCourse":true,"experimentName":"测量"}]]"""
        val first = CourseParser.forImport(legacy)
        val courses = CourseParser.fromServer(first)
        assertEquals(listOf("数学", "实验"), courses.map { it.title })
        assertEquals("测量", courses.last().experimentName)
        assertEquals(courses, CourseParser.fromServer(CourseParser.forImport(first.toString())))
    }

    @Test fun importingAgainDoesNotGrowIdsOrLoseWeekNotation() {
        val json = """{"kbList":[{"jxb_id":"A-1","kcmc":"数学","xqj":2,"cdmc":"一教","jc":"1-2节","zcd":"1-16周(单)"}],"nativeOwner":"other","xsxx":{"XNM":"2026"}}"""
        val original = CourseParser.fromServer(json)
        val first = CourseParser.forImport(json)
        assertFalse(first.has("nativeOwner"))
        assertEquals("2026", first.getJSONObject("xsxx").getString("XNM"))
        var text = first.toString()
        repeat(5) { text = CourseParser.forImport(text).toString() }
        assertEquals(first.toString(), text)
        assertEquals(original, CourseParser.fromServer(text))
    }

    @Test fun compressedAndLegacySnapshotsRetainMetadataAndCourses() {
        val source = JSONObject("""{"kbList":[{"kcmc":"测试","xqj":7,"jc":"11节","zcd":"60周"}]}""")
            .put("extra", "额外字段".repeat(3000)).put("nativeOwner", "owner").toString()
        val plain = source.toByteArray()
        val packed = LocalJsonCodec.encode(source)
        assertTrue(packed.size < 4096)
        for (bytes in listOf(plain, packed)) {
            val decoded = LocalJsonCodec.decode(bytes)
            assertEquals(source, decoded)
            assertEquals(setOf(60), CourseParser.fromServer(decoded).single().weeks)
        }
    }
}
