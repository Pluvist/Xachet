package com.pluvist.sachet.next

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

/** Only disposable app outputs. A short allowlist keeps downloads, edited files and offline records intact. */
internal object StorageMaintenance {
    private const val DAY = 86_400_000L
    // Only trust 13-digit Unix milliseconds (2001–2286), including after a clock reset.
    private val epochMillis = 1_000_000_000_000L..9_999_999_999_999L
    private val transcript = Regex(
        """sachet-transcript(?:-[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})?\.pdf(?:\.new|\.bak)?""" +
            """|(?:fixture-transcript|score_\d+_\d+)\.pdf"""
    )
    private val account = Regex("[0-9a-f]{24}")
    private val abandonedWrite = Regex("""(?:grades|exams|gpa|textbooks|classrooms|cultivation)\.json\.new""")

    private fun File.directory() = Files.isDirectory(toPath(), NOFOLLOW_LINKS)
    private fun File.expire(before: Long) {
        if (Files.isRegularFile(toPath(), NOFOLLOW_LINKS) && lastModified() in epochMillis.first..before) delete()
    }

    // Flutter file_picker 8 copied imports to cache/file_picker/<epoch millis>/<name>.
    // The imported document lives separately under filesDir.
    private fun prunePickerCopies(picker: File, cutoff: Long) {
        if (!picker.directory()) return
        picker.listFiles()?.forEach { batch ->
            val pickedAt = batch.name.toLongOrNull() ?: return@forEach
            if (pickedAt !in epochMillis.first..cutoff || pickedAt.toString() != batch.name || !batch.directory()) return@forEach
            batch.listFiles()?.forEach { copy ->
                if (copy.extension.equals("json", ignoreCase = true)) copy.expire(cutoff)
            }
            batch.delete() // Only succeeds for an empty directory.
        }
    }

    fun prune(cache: File, files: File, now: Long = System.currentTimeMillis()) {
        if (now !in epochMillis) return
        val cutoff = now - DAY
        if (cache.directory()) cache.listFiles()?.forEach {
            when {
                it.name == "file_picker" -> prunePickerCopies(it, cutoff)
                transcript.matches(it.name) -> it.expire(cutoff)
            }
        }
        val queries = File(files, "native-query-cache")
        if (!files.directory() || !queries.directory()) return
        queries.listFiles()?.forEach { folder ->
            if (!account.matches(folder.name) || !folder.directory()) return@forEach
            // All committed queries can be edited and shown offline, including rooms and textbooks.
            folder.listFiles()?.forEach { entry ->
                // Check age and unlink under the writer's lock: AtomicFile reuses the same .new path.
                if (abandonedWrite.matches(entry.name)) synchronized(LocalJsonCodec) { entry.expire(cutoff) }
            }
        }
    }
}
