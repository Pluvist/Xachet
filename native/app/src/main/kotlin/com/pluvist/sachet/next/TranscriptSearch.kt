package com.pluvist.sachet.next

import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.text.Normalizer
import java.util.Locale

internal data class TranscriptPageMatch(val number:Int,val snippet:String)

internal data class TranscriptTextPage(val number: Int, val text: String) {
    private val projection by lazy { projectTranscriptText(text) }

    fun match(terms: List<String>): TranscriptPageMatch? {
        var firstHit = Int.MAX_VALUE
        var firstTerm = ""
        for (term in terms) {
            val offset = projection.text.indexOf(term)
            if (offset < 0) return null
            if (offset < firstHit) {
                firstHit = offset
                firstTerm = term
            }
        }
        val first = projection.sourceOffsets.getOrNull(firstHit) ?: 0
        val matchEnd = projection.sourceOffsets.getOrNull(firstHit + firstTerm.length - 1)?.let { offset ->
            offset + Character.charCount(text.codePointAt(offset))
        } ?: first
        val start = (first - 34).coerceAtLeast(0)
        val end = maxOf(start + 100, matchEnd).coerceAtMost(text.length)
        val excerpt = text.substring(start, end).replace(TranscriptWhitespace, " ").trim()
        val snippet = if (excerpt.isBlank()) "本页没有可提取的文字"
            else (if (start > 0) "…" else "") + excerpt + (if (end < text.length) "…" else "")
        return TranscriptPageMatch(number, snippet)
    }
}

private val TranscriptWhitespace = Regex("\\s+")
private data class SearchProjection(val text: String, val sourceOffsets: IntArray)

/** PDF text runs can split a Chinese word into individual characters separated by spaces. */
private fun projectTranscriptText(source: String): SearchProjection {
    val text = StringBuilder(source.length)
    var offsets = IntArray(source.length)
    var sourceOffset = 0
    while (sourceOffset < source.length) {
        val codePoint = source.codePointAt(sourceOffset)
        val normalized = Normalizer.normalize(String(Character.toChars(codePoint)), Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
        normalized.forEach { character ->
            if (!character.isWhitespace()) {
                if (text.length == offsets.size) offsets = offsets.copyOf(offsets.size * 2)
                offsets[text.length] = sourceOffset
                text.append(character)
            }
        }
        sourceOffset += Character.charCount(codePoint)
    }
    return SearchProjection(text.toString(), offsets.copyOf(text.length))
}

/** Extract once after download; searches of the same PDF reuse the in-memory pages. */
internal object TranscriptPdfSearch {
    @android.annotation.TargetApi(35)
    suspend fun indexPlatform(pdf:File):List<TranscriptTextPage> {
        val pages=ArrayList<TranscriptTextPage>()
        ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                for(index in 0 until renderer.pageCount) {
                    currentCoroutineContext().ensureActive()
                    renderer.openPage(index).use { page ->
                        pages += TranscriptTextPage(index+1,page.textContents.joinToString(" "){it.text})
                    }
                }
            }
        }
        return pages
    }

    private fun words(query:String)=Normalizer.normalize(query,Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).trim().split(TranscriptWhitespace).filter(String::isNotBlank)

    fun find(pages:List<TranscriptTextPage>,query:String):List<TranscriptPageMatch> {
        val terms=words(query)
        return pages.mapNotNull { it.match(terms) }
    }
}
