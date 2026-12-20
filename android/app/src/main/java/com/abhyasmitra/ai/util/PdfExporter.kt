package com.abhyasmitra.ai.util

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.abhyasmitra.ai.R
import com.abhyasmitra.ai.domain.model.McqItem
import com.abhyasmitra.ai.domain.model.QuestionItem
import com.abhyasmitra.ai.domain.model.StudyResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * Generates a readable, paginated PDF locally with Unicode Devanagari support.
 * No network is required; the file is created in the app cache and can then be
 * saved via the Storage Access Framework or shared.
 */
class PdfExporter(private val context: Context) {

    private val devanagari = Regex("[\\u0900-\\u097F]")

    private val notoRegular: Typeface = runCatching {
        Typeface.createFromAsset(context.assets, "fonts/NotoSansDevanagari-Regular.ttf")
    }.getOrDefault(Typeface.SANS_SERIF)

    private val notoBold: Typeface = runCatching {
        Typeface.createFromAsset(context.assets, "fonts/NotoSansDevanagari-Bold.ttf")
    }.getOrElse { notoRegular }

    private val poppinsRegular: Typeface =
        ResourcesCompat.getFont(context, R.font.poppins_regular) ?: Typeface.SANS_SERIF

    private val poppinsBold: Typeface =
        ResourcesCompat.getFont(context, R.font.poppins_bold) ?: Typeface.DEFAULT_BOLD

    suspend fun export(result: StudyResult): File = withContext(Dispatchers.IO) {
        val writer = PdfWriter()
        try {
            writer.drawCover(result)
            writer.drawSection("Summary")
            writer.drawSummaryMarkdown(result.summary.text)
            if (result.summary.keyConcepts.isNotEmpty()) {
                writer.drawSubheading("Important concepts")
                writer.drawBody(result.summary.keyConcepts.joinToString("  •  "), size = 10.5f, color = COLOR_TEAL_DARK)
            }

            writer.drawQuestionSection("Important Questions", result.questions.important)
            writer.drawQuestionSection("2-Mark Questions", result.questions.twoMark)
            writer.drawQuestionSection("5-Mark Questions", result.questions.fiveMark)

            if (result.mcqs.isNotEmpty()) {
                writer.drawSection("Multiple Choice Questions")
                result.mcqs.forEachIndexed { index, mcq -> writer.drawMcq(index + 1, mcq) }
            }

            if (result.definitions.isNotEmpty()) {
                writer.drawSection("Important Definitions")
                result.definitions.forEach { definition ->
                    writer.drawBody(definition.term, size = 11f, bold = true, spaceAfter = 2f)
                    writer.drawBody(definition.definition, size = 10.5f, spaceAfter = 8f)
                }
            }

            if (result.keyPoints.isNotEmpty()) {
                writer.drawSection("Key Points")
                result.keyPoints.forEach { writer.drawBullet(it) }
            }

            if (result.shortNotes.isNotEmpty()) {
                writer.drawSection("Short Notes")
                result.shortNotes.forEach { note ->
                    writer.drawSubheading(note.heading)
                    note.points.forEach { writer.drawBullet(it) }
                }
            }

            if (result.quickRevision.isNotEmpty()) {
                writer.drawSection("Quick Revision")
                result.quickRevision.forEachIndexed { index, line ->
                    writer.drawBody("${index + 1}.  $line", size = 10.5f, spaceAfter = 6f)
                }
            }

            writer.drawClosingNote()
            writer.finish()
        } catch (throwable: Throwable) {
            writer.abort()
            throw IOException("Could not create the PDF: ${throwable.message}", throwable)
        }
    }

    suspend fun writeToUri(file: File, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(uri)?.use { output ->
                file.inputStream().use { input -> input.copyTo(output) }
            } ?: return@runCatching false
            true
        }.getOrDefault(false)
    }

    fun suggestedFileName(result: StudyResult): String {
        val base = result.document.fileName
            .substringBeforeLast('.', result.document.fileName)
            .replace(Regex("[^A-Za-z0-9 _-]"), "_")
            .trim()
            .take(60)
            .ifBlank { "StudyMaterial" }
        return "${base}_AbhyasMitra_${DateFormatter.todayForFile()}.pdf"
    }

    private inner class PdfWriter {
        private val document = PdfDocument()
        private var page: PdfDocument.Page? = null
        private var canvas: Canvas? = null
        private var pageNumber = 0
        private var y = 0f

        private val pageWidth = 595
        private val pageHeight = 842
        private val margin = 46f
        private val footerTop = pageHeight - 38f
        private val contentWidth = (pageWidth - margin * 2).toInt()
        private val bottomLimit = footerTop - 12f

        fun drawCover(result: StudyResult) {
            newPage()
            val current = canvas ?: return
            val band = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_NAVY }
            current.drawRect(0f, 0f, pageWidth.toFloat(), 132f, band)
            val accent = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_TEAL }
            current.drawRect(0f, 132f, pageWidth.toFloat(), 136f, accent)

            val brand = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 25f
                typeface = poppinsBold
            }
            current.drawText("AbhyasMitra AI", margin, 60f, brand)
            val tagline = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#9FE9DF")
                textSize = 8.5f
                typeface = poppinsRegular
                letterSpacing = 0.12f
            }
            current.drawText("AI DOCUMENT SUMMARIZER  ·  SMART STUDY MATERIAL", margin, 80f, tagline)

            y = 168f
            drawBody(result.document.fileName, size = 18f, color = COLOR_NAVY, bold = true, spaceAfter = 6f)
            val meta = buildString {
                append(result.document.languageActual.displayName)
                append("  ·  ")
                append(if (result.document.pagesProcessed > 0) "${result.document.pagesProcessed} page(s)" else "Document")
                if (result.document.ocrUsed) append("  ·  OCR used")
                append("  ·  Generated ")
                append(DateFormatter.todayForFile())
            }
            drawBody(meta, size = 9f, color = COLOR_MUTED, spaceAfter = 10f)
            val divider = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_DIVIDER }
            canvas?.drawRect(margin, y, pageWidth - margin, y + 1f, divider)
            y += 18f
        }

        fun drawSection(title: String) {
            ensureSpace(54f)
            y += 8f
            val current = canvas ?: return
            val label = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_TEAL_DARK
                textSize = 8.5f
                typeface = poppinsBold
                letterSpacing = 0.11f
            }
            current.drawText(title.uppercase(Locale.ENGLISH), margin, y + 10f, label)
            y += 18f
            val accent = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_TEAL }
            current.drawRect(margin, y, margin + 34f, y + 2.4f, accent)
            y += 13f
        }

        fun drawSubheading(title: String) {
            ensureSpace(32f)
            drawBody(title, size = 11f, color = COLOR_NAVY, bold = true, spaceAfter = 3f)
        }

        fun drawQuestionSection(title: String, questions: List<QuestionItem>) {
            if (questions.isEmpty()) return
            drawSection(title)
            questions.forEachIndexed { index, question ->
                drawBody("Q${index + 1}.  ${question.question}", size = 11f, color = COLOR_NAVY, bold = true, spaceAfter = 3f)
                if (question.answer.isNotBlank()) {
                    drawBody("Answer: ${question.answer}", size = 10.2f, color = COLOR_MUTED, spaceAfter = 10f)
                }
            }
        }

        fun drawMcq(number: Int, mcq: McqItem) {
            drawBody("Q$number.  ${mcq.question}", size = 11f, color = COLOR_NAVY, bold = true, spaceAfter = 4f)
            val letters = listOf("A", "B", "C", "D")
            mcq.options.forEachIndexed { index, option ->
                val letter = letters.getOrElse(index) { "${index + 1}" }
                val isCorrect = index == mcq.correctIndex
                drawBody(
                    "$letter)  $option" + if (isCorrect) "   ✓" else "",
                    size = 10.2f,
                    color = if (isCorrect) COLOR_SUCCESS else COLOR_MUTED,
                    bold = isCorrect,
                    spaceAfter = 2f,
                )
            }
            if (mcq.explanation.isNotBlank()) {
                drawBody("Explanation: ${mcq.explanation}", size = 9.6f, color = COLOR_MUTED, spaceAfter = 9f)
            } else {
                y += 7f
            }
        }

        fun drawBullet(text: String) {
            drawBody("•  $text", size = 10.5f, spaceAfter = 4f)
        }

        /** Render the structured Markdown summary as headings, numbers and bullets. */
        fun drawSummaryMarkdown(markdown: String) {
            val blocks = SummaryMarkdown.parse(markdown)
            if (blocks.isEmpty()) {
                drawBody(SummaryMarkdown.plain(markdown), size = 11.5f)
                return
            }
            blocks.forEachIndexed { index, block ->
                val text = SummaryMarkdown.plain(block.text)
                when (block) {
                    is SummaryBlock.Heading -> {
                        if (index > 0) y += 6f
                        drawBody(
                            text,
                            size = 13f,
                            color = COLOR_TEAL_DARK,
                            bold = true,
                            spaceAfter = 5f,
                        )
                    }

                    is SummaryBlock.Paragraph ->
                        drawBody(text, size = 11f, spaceAfter = 5f)

                    is SummaryBlock.Bullet ->
                        drawBody("•  $text", size = 10.5f, spaceAfter = 4f)

                    is SummaryBlock.Numbered ->
                        drawBody("${block.number}.  $text", size = 10.5f, spaceAfter = 4f)
                }
            }
            y += 4f
        }

        fun drawClosingNote() {
            ensureSpace(60f)
            y += 12f
            drawBody(
                "Generated by AbhyasMitra AI. AI-generated material can contain mistakes — " +
                    "always verify important facts with your textbook or teacher.",
                size = 8.6f,
                color = COLOR_MUTED,
                spaceAfter = 0f,
            )
        }

        fun finish(): File {
            finishPage()
            val directory = File(context.cacheDir, "exports").apply { mkdirs() }
            val name = suggestedFileNameSafe()
            val target = File(directory, name)
            target.outputStream().use { out -> document.writeTo(out) }
            document.close()
            return target
        }

        fun abort() {
            runCatching { finishPage() }
            runCatching { document.close() }
        }

        private fun suggestedFileNameSafe(): String {
            val stamp = System.currentTimeMillis()
            return "AbhyasMitra_Study_$stamp.pdf"
        }

        fun drawBody(
            text: String,
            size: Float,
            color: Int = COLOR_TEXT,
            bold: Boolean = false,
            spaceAfter: Float = 8f,
        ) {
            val cleaned = text.replace("\r", "").trim()
            if (cleaned.isEmpty()) return
            val paint = textPaint(size, color, bold, cleaned)
            for (rawBlock in cleaned.split(Regex("\n{1,}"))) {
                var remaining = rawBlock.trim()
                while (remaining.isNotEmpty()) {
                    if (bottomLimit - y < size * 2.2f) newPage()
                    val available = bottomLimit - y
                    var layout = layoutFor(remaining, paint)
                    if (layout.height <= available) {
                        drawLayout(layout)
                        y += layout.height + spaceAfter
                        remaining = ""
                        continue
                    }
                    var low = 1
                    var high = remaining.length
                    var best = 0
                    while (low <= high) {
                        val mid = (low + high) / 2
                        val candidate = layoutFor(remaining.substring(0, mid), paint)
                        if (candidate.height <= available) {
                            best = mid
                            low = mid + 1
                        } else {
                            high = mid - 1
                        }
                    }
                    if (best < 12) {
                        newPage()
                        continue
                    }
                    var cut = remaining.lastIndexOf(' ', best)
                    if (cut < best / 2) cut = best
                    val part = remaining.substring(0, cut).trim()
                    val partLayout = layoutFor(part, paint)
                    drawLayout(partLayout)
                    y += partLayout.height + 4f
                    remaining = remaining.substring(cut).trim()
                    if (remaining.isNotEmpty()) newPage()
                }
            }
        }

        private fun textPaint(size: Float, color: Int, bold: Boolean, sample: String): TextPaint {
            val typeface = if (devanagari.containsMatchIn(sample)) {
                if (bold) notoBold else notoRegular
            } else {
                if (bold) poppinsBold else poppinsRegular
            }
            return TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                textSize = size
                this.typeface = typeface
            }
        }

        private fun layoutFor(text: String, paint: TextPaint): StaticLayout =
            StaticLayout.Builder.obtain(text, 0, text.length, paint, contentWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.32f)
                .setIncludePad(false)
                .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
                .build()

        private fun drawLayout(layout: StaticLayout) {
            val current = canvas ?: return
            current.save()
            current.translate(margin, y)
            layout.draw(current)
            current.restore()
        }

        private fun ensureSpace(needed: Float) {
            if (canvas == null || y + needed > bottomLimit) newPage()
        }

        private fun newPage() {
            finishPage()
            pageNumber++
            val info = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
            val newPage = document.startPage(info)
            page = newPage
            canvas = newPage.canvas
            newPage.canvas.drawColor(Color.WHITE)
            y = margin
            drawFooter(newPage.canvas, pageNumber)
        }

        private fun finishPage() {
            page?.let { runCatching { document.finishPage(it) } }
            page = null
            canvas = null
        }

        private fun drawFooter(canvas: Canvas, number: Int) {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_MUTED
                textSize = 8f
                typeface = poppinsRegular
            }
            val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_DIVIDER }
            canvas.drawRect(margin, footerTop - 8f, pageWidth - margin, footerTop - 7f, line)
            canvas.drawText("AbhyasMitra AI  ·  AI-generated study material", margin, footerTop + 10f, paint)
            val pageLabel = "Page $number"
            val width = paint.measureText(pageLabel)
            canvas.drawText(pageLabel, pageWidth - margin - width, footerTop + 10f, paint)
        }
    }

    private companion object {
        val COLOR_NAVY = Color.rgb(11, 31, 58)
        val COLOR_TEAL = Color.rgb(15, 157, 140)
        val COLOR_TEAL_DARK = Color.rgb(10, 118, 104)
        val COLOR_TEXT = Color.rgb(19, 34, 56)
        val COLOR_MUTED = Color.rgb(92, 107, 128)
        val COLOR_DIVIDER = Color.rgb(226, 232, 240)
        val COLOR_SUCCESS = Color.rgb(21, 128, 61)
    }
}
