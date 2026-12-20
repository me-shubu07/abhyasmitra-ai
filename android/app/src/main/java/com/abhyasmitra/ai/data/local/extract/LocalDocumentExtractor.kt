package com.abhyasmitra.ai.data.local.extract

import android.content.Context
import com.abhyasmitra.ai.domain.model.Language
import com.abhyasmitra.ai.domain.util.TextProcessing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Coordinates on-device extraction across PDF, DOCX, and image files, followed by
 * Unicode cleanup and validation.
 */
class LocalDocumentExtractor(context: Context) {

    private val appContext = context.applicationContext
    private val ocrEngine = MlKitOcrEngine(appContext)
    private val pdfExtractor = PdfTextExtractor(appContext, ocrEngine)

    suspend fun extract(
        file: File,
        extension: String,
        preferredLanguage: Language,
        onProgress: (pagesDone: Int, totalPages: Int, ocrActive: Boolean) -> Unit = { _, _, _ -> },
    ): LocalExtractionResult = withContext(Dispatchers.IO) {
        val ext = extension.lowercase(Locale.US).trimStart('.')
        val raw = when (ext) {
            "pdf" -> pdfExtractor.extract(file, preferredLanguage, onProgress)
            "docx" -> DocxTextExtractor.extract(file)
            "jpg", "jpeg", "png" -> ocrEngine.recognizeImageFile(file, preferredLanguage)
            else -> throw LocalExtractionException("Unsupported file type: .$ext")
        }

        val cleaned = TextProcessing.cleanText(raw.text)
        if (cleaned.length < MIN_REQUIRED_CHARACTERS) {
            throw LocalExtractionException(
                "Very little readable text was found in this file. Try a clearer image or a text-based PDF/DOCX."
            )
        }

        val warnings = raw.warnings.toMutableList()
        if (TextProcessing.devanagariRatio(cleaned) > 0.15) {
            warnings.add(
                "This document contains significant Devanagari text. On-device small models may be less accurate than Cloud Gemini for Hindi/Marathi; review carefully."
            )
        }

        raw.copy(
            text = cleaned,
            charactersExtracted = cleaned.length,
            warnings = warnings.distinct(),
        )
    }

    companion object {
        private const val MIN_REQUIRED_CHARACTERS = 30
    }
}
