package com.pluvist.sachet.next

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.FileInputStream
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/** Keep the original UTF-8 JSON for single-block files and for older, uncompressed caches. */
internal object LocalJsonCodec {
    private const val BLOCK = 4096
    private const val MAX_INFLATED = 16 * 1024 * 1024

    private fun checkSize(size: Int) {
        if (size > MAX_INFLATED) throw IOException("本地数据超过 16 MiB 解压上限")
    }

    // Query-only bounds. Other documents using the generic codec can still be plain UTF-8.
    fun encodeQuery(text: String): ByteArray {
        checkSize(text.length)
        return encode(text).also { checkSize(it.size) }
    }

    fun readQuery(input: FileInputStream): ByteArray {
        val size = input.available()
        checkSize(size)
        return ByteArray(size).also { DataInputStream(input).readFully(it) }
    }

    fun encode(text: String): ByteArray {
        val raw = text.toByteArray()
        if (raw.size <= BLOCK || raw.size > MAX_INFLATED) return raw
        val compressed = ByteArrayOutputStream()
        GZIPOutputStream(compressed).use { it.write(raw) }
        // Avoid paying decompression cost for the same number of filesystem blocks.
        return if (compressed.size() <= (raw.size - 1) / BLOCK * BLOCK) compressed.toByteArray() else raw
    }

    // File management needs the exact editable document, including unknown fields and formatting.
    fun decode(bytes: ByteArray): String {
        if (bytes.size < 2 || bytes[0] != 0x1f.toByte() || bytes[1] != 0x8b.toByte()) {
            return String(bytes, Charsets.UTF_8)
        }
        val raw = GZIPInputStream(bytes.inputStream()).use { it.readNBytes(MAX_INFLATED + 1) }
        checkSize(raw.size)
        return String(raw, Charsets.UTF_8)
    }

    private fun JSONObject.isResult(): Boolean {
        val parameters = optJSONObject("parameters") ?: return false
        for (key in parameters.keys()) if (parameters.opt(key) !is String) return false
        val rows = optJSONArray("rows") ?: return false
        for (i in 0 until rows.length()) if (rows.optJSONObject(i) == null) return false
        return true
    }

    private fun document(text: String): JSONObject? {
        val tokens = JSONTokener(text)
        val root = tokens.nextValue() as? JSONObject ?: return null
        return root.takeIf { tokens.nextClean() == '\u0000' }
    }

    fun validateEdit(text: String) {
        checkSize(text.length)
        val root = document(text)
        require(root != null && root.isResult() &&
            (!root.has("schedule") || root.optJSONObject("schedule")?.isResult() == true)) {
            "查询缓存的参数或记录格式无效"
        }
    }

    /** Malformed caches are misses. An explicitly empty result remains a cache hit. */
    fun parse(bytes: ByteArray, allowScheduleFallback: Boolean = false): JSONObject? {
        return try {
            val root = document(decode(bytes)) ?: return null
            val schedule = root.optJSONObject("schedule")?.takeIf { it.isResult() }
            if (schedule == null) root.remove("schedule")
            if (root.isResult()) root else if (allowScheduleFallback) schedule else null
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        }
    }
}
