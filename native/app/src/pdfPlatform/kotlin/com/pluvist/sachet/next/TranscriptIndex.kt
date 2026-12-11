package com.pluvist.sachet.next

import android.content.Context
import java.io.File

internal suspend fun Context.readTranscriptPages(pdf: File): List<TranscriptTextPage> =
    TranscriptPdfSearch.indexPlatform(pdf)
