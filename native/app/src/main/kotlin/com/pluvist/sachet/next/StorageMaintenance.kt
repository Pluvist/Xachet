package com.pluvist.sachet.next

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

/** Only disposable app outputs. A short allowlist keeps downloads, edited files and offline records intact. */
internal object StorageMaintenance {
    private const val DAY = 86_400_000L
    private val transcript = Regex("""(?:sachet-transcript(?:-[0-9a-f-]{36})?|fixture-transcript|score_\d+_\d+)\.pdf(?:\.new|\.bak)?""")
    private val account = Regex("[0-9a-f]{24}")
    private val abandonedWrite = Regex("""(?:grades|exams|gpa|textbooks|classrooms|cultivation)\.json\.new""")

    private fun File.directory() = Files.isDirectory(toPath(), NOFOLLOW_LINKS)
    private fun File.expire(before: Long) {
        if (Files.isRegularFile(toPath(), NOFOLLOW_LINKS) && lastModified() in 1..before) delete()
    }

    fun prune(cache: File, files: File, now: Long = System.currentTimeMillis()) {
        val cutoff = now - DAY
        if (cache.directory()) cache.listFiles()?.forEach {
            if (transcript.matches(it.name)) it.expire(cutoff)
        }
        val queries = File(files, "native-query-cache")
        if (!queries.directory()) return
        queries.listFiles()?.forEach { folder ->
            if (!account.matches(folder.name) || !folder.directory()) return@forEach
            folder.listFiles()?.forEach { entry ->
                when {
                    entry.name == "classrooms.json" || abandonedWrite.matches(entry.name) -> entry.expire(cutoff)
                    entry.name == "textbooks.json" -> entry.expire(now - 30 * DAY)
                }
            }
        }
    }
}
