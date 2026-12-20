package com.abhyasmitra.ai.data.local.extract

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.abhyasmitra.ai.domain.model.Language
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import kotlin.math.roundToInt

/**
 * Extracts text from digital PDFs using pdfbox-android and falls back page-by-page
 * to Android PdfRenderer + ML Kit OCR for scanned pages.
 */
class PdfTextExtractor(
    private val context: Context,
    private val ocrEngine: MlKitOcrEngine,
) {

    suspend fun extract(
        file: File,
        preferredLanguage: Language,
        onProgress: (pagesDone: Int, totalPages: Int, ocrActive: Boolean) -> Unit = { _, _, _ -> },
    ): LocalExtractionResult {
        if (!file.isFile) {
            throw LocalExtractionException("The selected PDF file could not be found.")
        }
        ensurePdfBoxInitialized()

        val warnings = mutableListOf<String>()
        val pageTexts = mutableListOf<String>()
        val lowTextPageIndices = mutableListOf<Int>()
        var totalPages = 0

        try {
            PDDocument.load(file).use { document ->
                if (document.isEncrypted) {
                    throw LocalExtractionException(
                        "This PDF is password-protected. Please unlock it before importing."
                    )
                }
                totalPages = document.numberOfPages
                if (totalPages <= 0) {
                    throw LocalExtractionException("This PDF contains no pages.")
                }
                val pagesToProcess = minOf(totalPages, MAX_PDF_PAGES)
                if (totalPages > MAX_PDF_PAGES) {
                    warnings.add(
                        "This PDF has $totalPages pages; processed the first $MAX_PDF_PAGES pages for on-device performance."
                    )
                }

                val stripper = PDFTextStripper()
                for (index in 0 until pagesToProcess) {
                    currentCoroutineContext().ensureActive()
                    stripper.startPage = index + 1
                    stripper.endPage = index + 1
                    val extracted = stripper.getText(document)?.trim().orEmpty()
                    pageTexts.add(extracted)
                    if (extracted.count { !it.isWhitespace() } < MIN_DIGITAL_CHARS_PER_PAGE) {
                        lowTextPageIndices.add(index)
                    }
                    onProgress(index + 1, pagesToProcess, false)
                }
            }
        } catch (ex: LocalExtractionException) {
            throw ex
        } catch (ex: Throwable) {
            throw LocalExtractionException(
                "Could not read this PDF file: ${ex.message ?: "unsupported or damaged PDF"}",
                ex,
            )
        }

        var ocrUsed = false
        if (lowTextPageIndices.isNotEmpty()) {
            val ocrTargets = lowTextPageIndices.take(MAX_OCR_PAGES)
            if (lowTextPageIndices.size > MAX_OCR_PAGES) {
                warnings.add(
                    "${lowTextPageIndices.size} pages appear scanned; ran on-device OCR on the first $MAX_OCR_PAGES scanned pages."
                )
            }
            runOcrOnPages(
                file = file,
                pageIndices = ocrTargets,
                preferredLanguage = preferredLanguage,
                onPageOcr = { done, total ->
                    onProgress(done, total, true)
                },
            ).forEach { (pageIndex, ocrText) ->
                if (ocrText.isNotBlank()) {
                    ocrUsed = true
                    if (ocrText.length > pageTexts[pageIndex].length) {
                        pageTexts[pageIndex] = ocrText
                    }
                }
            }
        }

        val combined = pageTexts
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n\n")

        return LocalExtractionResult(
            text = combined,
            pagesProcessed = pageTexts.size.coerceAtLeast(totalPages),
            ocrUsed = ocrUsed,
            charactersExtracted = combined.length,
            warnings = warnings,
        )
    }

    private suspend fun runOcrOnPages(
        file: File,
        pageIndices: List<Int>,
        preferredLanguage: Language,
        onPageOcr: (done: Int, total: Int) -> Unit,
    ): Map<Int, String> {
        val results = mutableMapOf<Int, String>()
        val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        descriptor.use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                pageIndices.forEachIndexed { idx, pageIndex ->
                    currentCoroutineContext().ensureActive()
                    if (pageIndex in 0 until renderer.pageCount) {
                        val text = renderer.openPage(pageIndex).use { page ->
                            val bitmap = renderPageToBitmap(page)
                            try {
                                ocrEngine.recognizeBitmap(bitmap, preferredLanguage)
                            } finally {
                                bitmap.recycle()
                            }
                        }
                        results[pageIndex] = text
                    }
                    onPageOcr(idx + 1, pageIndices.size)
                }
            }
        }
        return results
    }

    private fun renderPageToBitmap(page: PdfRenderer.Page): Bitmap {
        val longestSide = maxOf(page.width, page.height).coerceAtLeast(1)
        val scale = (TARGET_RENDER_MAX_PX.toFloat() / longestSide.toFloat()).coerceIn(1f, 2.5f)
        val width = (page.width * scale).roundToInt().coerceAtLeast(1)
        val height = (page.height * scale).roundToInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawColor(Color.WHITE)
        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        return bitmap
    }

    private fun ensurePdfBoxInitialized() {
        if (!pdfBoxInitialized) {
            synchronized(initLock) {
                if (!pdfBoxInitialized) {
                    PDFBoxResourceLoader.init(context.applicationContext)
                    pdfBoxInitialized = true
                }
            }
        }
    }

    companion object {
        private const val MIN_DIGITAL_CHARS_PER_PAGE = 25
        private const val MAX_PDF_PAGES = 150
        private const val MAX_OCR_PAGES = 40
        private const val TARGET_RENDER_MAX_PX = 1654

        private val initLock = Any()
        @Volatile private var pdfBoxInitialized = false
    }
}
