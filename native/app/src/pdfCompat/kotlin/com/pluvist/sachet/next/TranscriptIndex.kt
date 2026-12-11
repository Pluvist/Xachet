package com.pluvist.sachet.next

import android.content.Context
import android.os.Build
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File

internal suspend fun Context.readTranscriptPages(pdf: File): List<TranscriptTextPage> {
    if (Build.VERSION.SDK_INT >= 35) return TranscriptPdfSearch.indexPlatform(pdf)

    PDFBoxResourceLoader.init(applicationContext)
    return PDDocument.load(pdf).use { document ->
        val extractor = PDFTextStripper().apply { sortByPosition = true }
        List(document.numberOfPages) { index ->
            currentCoroutineContext().ensureActive()
            val page = index + 1
            extractor.startPage = page
            extractor.endPage = page
            TranscriptTextPage(page, extractor.getText(document))
        }
    }
}
