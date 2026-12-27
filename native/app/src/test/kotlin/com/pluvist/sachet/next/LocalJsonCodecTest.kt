package com.pluvist.sachet.next

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.zip.GZIPOutputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalJsonCodecTest {
    @get:Rule val temp = TemporaryFolder()

    private val empty = """{"parameters":{"xnm":"","kcbj":"1"},"rows":[],"savedAt":1798300000123}"""

    @Test fun emptyResultStaysPlainAndIsNotAMiss() {
        val bytes = LocalJsonCodec.encodeQuery(empty)
        assertArrayEquals(empty.toByteArray(), bytes)
        val cache = requireNotNull(LocalJsonCodec.parse(bytes))
        assertEquals(0, cache.getJSONArray("rows").length())
        assertEquals("", cache.getJSONObject("parameters").getString("xnm"))
        assertEquals(1798300000123L, cache.getLong("savedAt"))
    }

    @Test fun fullGradeHistoryRoundTripsFromBothFormats() {
        val rows = JSONArray()
        repeat(160) { i ->
            rows.put(JSONObject().put("kcmc", "课程 ${i + 1}").put("xf", 3.5)
                .put("cj", 70 + i % 31).put("kcxzmc", "必修").put("khfsmc", "考试")
                .put("extra", JSONArray().put(true).put(JSONObject.NULL).put("教师 <张>\n\"甲\"")))
        }
        val document = JSONObject(empty).put("rows", rows).toString()
        val legacy = document.toByteArray()
        val packed = LocalJsonCodec.encodeQuery(document)
        println("grade query bytes ${legacy.size} -> ${packed.size}")
        assertTrue(packed.size < legacy.size / 4)
        for (bytes in listOf(legacy, packed)) {
            assertEquals(document, LocalJsonCodec.decode(bytes))
            val restored = requireNotNull(LocalJsonCodec.parse(bytes))
            assertEquals(rows.toString(), restored.getJSONArray("rows").toString())
        }
    }

    @Test fun filteredExamQueryKeepsItsSeparateScheduleAndEditableJson() {
        val previous = JSONObject(empty).put("parameters", JSONObject().put("cx_xnm", "2025"))
            .put("rows", JSONArray().put(JSONObject().put("kcmc", "数学").put("kssj", "待定")))
        val current = JSONObject(empty).put("parameters", JSONObject().put("cx_xnm", "2026"))
            .put("schedule", previous).put("unknown", "中文内容".repeat(600))
        val text = current.toString(2) + "\n"
        val bytes = LocalJsonCodec.encodeQuery(text)
        assertTrue(bytes.size < text.toByteArray().size)
        assertEquals(text, LocalJsonCodec.decode(bytes))
        val cache = requireNotNull(LocalJsonCodec.parse(bytes))
        assertEquals(0, cache.getJSONArray("rows").length())
        assertEquals(previous.toString(), cache.getJSONObject("schedule").toString())
    }

    @Test fun incompleteOrDamagedDocumentsAreMisses() {
        for (text in listOf("", "{", "{}", """{"rows":[]}""", """{"parameters":{}}""",
            """{"parameters":{},"rows":[null]}""", """{"parameters":{},"rows":"[]"}""",
            """{"parameters":{"xnm":null},"rows":[]}""", empty + "{}")) {
            assertNull(text, LocalJsonCodec.parse(text.toByteArray()))
        }
        val packed = LocalJsonCodec.encode(empty + " ".repeat(5000))
        assertNull(LocalJsonCodec.parse(packed.copyOf(packed.size - 1)))
        packed[packed.size - 8] = (packed[packed.size - 8].toInt() xor 1).toByte()
        assertNull(LocalJsonCodec.parse(packed))
        assertThrows(IOException::class.java) { LocalJsonCodec.decode(packed) }
    }

    @Test fun diskRoundTripKeepsLegacyAndCompressedFilesSeparateAtBlockBoundary() {
        val old = File(temp.newFolder("account-a"), "grades.json")
        val fresh = File(temp.newFolder("account-b"), "grades.json")
        val legacy = empty.padEnd(8192)
        old.writeText(legacy)
        for (size in listOf(4095, 4096, 4097, 65536)) {
            val document = empty.replace("1798300000123", "1798300000456").padEnd(size)
            fresh.writeBytes(LocalJsonCodec.encodeQuery(document))
            if (size <= 4096) assertEquals(size.toLong(), fresh.length()) else assertTrue(fresh.length() < size)
            for ((file, expected) in listOf(old to legacy, fresh to document)) {
                val bytes = file.inputStream().use { LocalJsonCodec.readQuery(it) }
                assertEquals(expected, LocalJsonCodec.decode(bytes))
                assertNotNull(LocalJsonCodec.parse(bytes))
            }
        }
        assertEquals(legacy, old.readText())
    }

    @Test fun rejectedEditsAndEncodingFailuresLeaveThePreviousFileIntact() {
        val file = temp.newFile("exams.json")
        val old = LocalJsonCodec.encodeQuery(empty.padEnd(8192))
        file.writeBytes(old)
        for (invalid in listOf("[]", "{}", empty + "{}", JSONObject(empty).put("schedule", JSONObject()).toString())) {
            assertThrows(IllegalArgumentException::class.java) { LocalJsonCodec.validateEdit(invalid) }
        }
        LocalJsonCodec.validateEdit(empty)
        // The UTF-8 bytes exceed the limit even though the Java string length does not.
        val tooLarge = JSONObject(empty).put("name", "课".repeat(5600000)).toString()
        assertThrows(IOException::class.java) { file.writeBytes(LocalJsonCodec.encodeQuery(tooLarge)) }
        assertArrayEquals(old, file.readBytes())
    }

    @Test fun truncatedAndOversizedFilesFailBeforeParsing() {
        val file = temp.newFile("classrooms.json")
        file.writeText(empty)
        val truncated = object : FileInputStream(file) {
            override fun available() = super.available() + 1
        }
        assertThrows(EOFException::class.java) { truncated.use { LocalJsonCodec.readQuery(it) } }
        RandomAccessFile(file, "rw").use { it.setLength(16L * 1024 * 1024 + 1) }
        assertThrows(IOException::class.java) { file.inputStream().use { LocalJsonCodec.readQuery(it) } }
    }

    @Test fun damagedPrimaryMayRecoverOnlyForTheTimetableAndNeverOverridesAnEmptyHit() {
        val previous = JSONObject(empty).put("rows", JSONArray().put(JSONObject().put("kcmc", "数学")))
        val invalid = JSONObject(empty).put("rows", "bad").put("schedule", previous)
        val text = invalid.toString().padEnd(8192)
        for (bytes in listOf(text.toByteArray(), LocalJsonCodec.encodeQuery(text))) {
            assertNull(LocalJsonCodec.parse(bytes))
            assertEquals(previous.toString(), LocalJsonCodec.parse(bytes, allowScheduleFallback = true).toString())
        }
        val valid = JSONObject(empty).put("schedule", previous).toString().toByteArray()
        val restored = requireNotNull(LocalJsonCodec.parse(valid, allowScheduleFallback = true))
        assertEquals(0, restored.getJSONArray("rows").length())
        val brokenNested = JSONObject(empty).put("schedule", JSONObject().put("parameters", JSONObject()))
        assertFalse(requireNotNull(LocalJsonCodec.parse(brokenNested.toString().toByteArray())).has("schedule"))
    }

    @Test fun oversizedInflatedContentIsRejectedEvenIfJsonIsValid() {
        val compressed = ByteArrayOutputStream()
        GZIPOutputStream(compressed).use { stream ->
            stream.write(empty.toByteArray())
            val spaces = ByteArray(8192) { 32 }
            repeat(2048) { stream.write(spaces) }
        }
        assertNull(LocalJsonCodec.parse(compressed.toByteArray()))
    }
}
