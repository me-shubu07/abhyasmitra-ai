package com.abhyasmitra.ai.data.local.llm

import com.abhyasmitra.ai.data.local.extract.LocalExtractionResult
import com.abhyasmitra.ai.domain.model.DocumentInfo
import com.abhyasmitra.ai.domain.model.Language
import com.abhyasmitra.ai.domain.model.McqItem
import com.abhyasmitra.ai.domain.model.QuestionBundle
import com.abhyasmitra.ai.domain.model.StudyResult
import com.abhyasmitra.ai.domain.model.Summary
import com.abhyasmitra.ai.domain.model.SummaryLength
import com.abhyasmitra.ai.domain.usecase.ParsedRevisionPayload
import com.abhyasmitra.ai.domain.usecase.ParsedSummaryPayload
import com.abhyasmitra.ai.domain.usecase.StudyPackJsonParser
import com.abhyasmitra.ai.domain.util.TextProcessing
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.time.Instant

/**
 * Orchestrates multi-pass on-device study material generation via LiteRT-LM over chunked text.
 * Uses strict JSON prompts + defensive parsing and never returns fake placeholder study content.
 */
class OnDeviceStudyGenerator(
    private val llmEngine: OnDeviceLlmEngine,
) {

    suspend fun generateStudyPack(
        jobId: String,
        fileName: String,
        fileType: String,
        sizeBytes: Long,
        extraction: LocalExtractionResult,
        language: Language,
        summaryLength: SummaryLength,
        generateQuestions: Boolean,
        generateMcqs: Boolean,
        modelFile: File,
        onProgress: suspend (progress: Int, stage: String) -> Unit,
    ): StudyResult {
        val warnings = extraction.warnings.toMutableList()
        val chunks = TextProcessing.chunkText(extraction.text, maxChars = CHUNK_CHAR_LIMIT)
        if (chunks.isEmpty()) {
            throw OnDeviceInferenceException("No readable text chunks available to process.")
        }

        val workingChunks = chunks.take(MAX_CHUNKS_ON_DEVICE)
        if (chunks.size > MAX_CHUNKS_ON_DEVICE) {
            warnings.add(
                "Document is long (${chunks.size} sections); summarized the first $MAX_CHUNKS_ON_DEVICE sections for on-device speed."
            )
        }

        return llmEngine.withSession(modelFile) { session ->
            currentCoroutineContext().ensureActive()
            onProgress(35, "summarizing (${session.activeBackend})")

            val digestText = if (workingChunks.size == 1) {
                workingChunks.first()
            } else {
                summarizeMultipleChunks(session, workingChunks, language, onProgress)
            }

            onProgress(50, "summarizing")
            val summaryPayload = generateSummaryPass(session, digestText, language, summaryLength)
                ?: throw OnDeviceInferenceException(
                    "The on-device model could not produce a valid summary for this document."
                )

            val extractiveBackup by lazy {
                OnDeviceExtractiveStudyGenerator.buildRevision(extraction.text)
            }
            val resolvedConcepts = if (summaryPayload.keyConcepts.isNotEmpty()) {
                summaryPayload.keyConcepts
            } else {
                OnDeviceExtractiveStudyGenerator.extractKeywords(extraction.text, limit = 8)
                    .map { phrase -> phrase.split(' ').joinToString(" ") { p -> p.replaceFirstChar { it.uppercase() } } }
            }

            var questions = QuestionBundle(emptyList(), emptyList(), emptyList())
            if (generateQuestions) {
                currentCoroutineContext().ensureActive()
                onProgress(65, "questions")
                questions = generateQuestionsPass(session, digestText, language) ?: run {
                    warnings.add("Used grounded extractive fallback for exam questions due to small-model JSON formatting limits.")
                    runBlockingExtractiveQuestions(extraction, language, summaryLength)
                }
            }

            var mcqs = emptyList<McqItem>()
            if (generateMcqs) {
                currentCoroutineContext().ensureActive()
                onProgress(80, "mcqs")
                mcqs = generateMcqsPass(session, digestText, language)
                if (mcqs.isEmpty()) {
                    mcqs = runBlockingExtractiveMcqs(extraction, jobId, language, summaryLength)
                    if (mcqs.isNotEmpty()) {
                        warnings.add("Used grounded extractive fallback for MCQs due to small-model JSON formatting limits.")
                    } else {
                        warnings.add("On-device model could not format MCQs cleanly for this text.")
                    }
                }
            }

            currentCoroutineContext().ensureActive()
            onProgress(90, "revision")
            val revision = generateRevisionPass(session, digestText, language) ?: run {
                warnings.add("Used grounded extractive fallback for revision notes.")
                extractiveBackup
            }

            val nowIso = Instant.now().toString()
            onProgress(98, "finalizing")

            StudyResult(
                jobId = jobId,
                document = DocumentInfo(
                    id = jobId,
                    fileName = fileName,
                    fileType = fileType,
                    sizeBytes = sizeBytes,
                    pagesProcessed = extraction.pagesProcessed,
                    charactersExtracted = extraction.charactersExtracted,
                    ocrUsed = extraction.ocrUsed,
                    languageRequested = language,
                    languageActual = language,
                    translationStatus = "completed",
                    warnings = warnings.distinct(),
                ),
                summary = Summary(
                    text = summaryPayload.summaryMarkdown,
                    keyConcepts = resolvedConcepts,
                ),
                questions = questions,
                mcqs = mcqs,
                definitions = revision.definitions,
                keyPoints = revision.keyPoints,
                shortNotes = revision.shortNotes,
                quickRevision = revision.quickRevision,
                createdAt = nowIso,
                completedAt = nowIso,
            )
        }
    }

    suspend fun translateStudyResult(
        existing: StudyResult,
        targetLanguage: Language,
        modelFile: File,
    ): StudyResult {
        val warnings = existing.document.warnings.toMutableList()
        if (targetLanguage == Language.MARATHI) {
            warnings.add("On-device Marathi translation via a small quantized model may be less fluent than Cloud Gemini.")
        }

        return llmEngine.withSession(modelFile) { session ->
            val translatedSummary = translateTextBlock(session, existing.summary.text, targetLanguage)
                ?: return@withSession existing.copy(
                    document = existing.document.copy(
                        translationStatus = "failed",
                        warnings = (warnings + "On-device translation failed; kept ${existing.document.languageActual.displayName}.").distinct(),
                    )
                )

            val translatedKeyPoints = if (existing.keyPoints.isEmpty()) {
                emptyList()
            } else {
                translateLines(session, existing.keyPoints, targetLanguage) ?: existing.keyPoints
            }

            val translatedRevision = if (existing.quickRevision.isEmpty()) {
                emptyList()
            } else {
                translateLines(session, existing.quickRevision, targetLanguage) ?: existing.quickRevision
            }

            existing.copy(
                document = existing.document.copy(
                    languageRequested = targetLanguage,
                    languageActual = targetLanguage,
                    translationStatus = "completed",
                    warnings = warnings.distinct(),
                ),
                summary = existing.summary.copy(text = translatedSummary),
                keyPoints = translatedKeyPoints,
                quickRevision = translatedRevision,
            )
        }
    }

    private suspend fun summarizeMultipleChunks(
        session: OnDeviceLlmEngine.LlmSession,
        chunks: List<String>,
        language: Language,
        onProgress: suspend (Int, String) -> Unit,
    ): String {
        val partialNotes = mutableListOf<String>()
        chunks.forEachIndexed { index, chunk ->
            currentCoroutineContext().ensureActive()
            val progress = 35 + ((index + 1) * 12 / chunks.size)
            onProgress(progress, "analyzing section ${index + 1}/${chunks.size}")
            val prompt = """
                Extract the core facts, definitions, and concepts from this study excerpt in ${language.displayName}.
                Keep it factual, concise (5-8 bullet points), and strictly grounded in the text.
                
                TEXT:
                $chunk
            """.trimIndent()
            val note = session.generate(
                systemInstruction = "You are a precise academic study assistant. Only state facts present in the source text.",
                prompt = prompt,
                maxOutputTokens = 320,
                temperature = 0.15,
            )
            partialNotes.add(note)
        }
        return partialNotes.joinToString("\n\n").take(MAX_DIGEST_CHARS)
    }

    private suspend fun generateSummaryPass(
        session: OnDeviceLlmEngine.LlmSession,
        sourceText: String,
        language: Language,
        length: SummaryLength,
    ): ParsedSummaryPayload? {
        val detailInstruction = when (length) {
            SummaryLength.SHORT -> "Keep the summary concise with 1-2 headings and 5-6 short bullet points."
            SummaryLength.MEDIUM -> "Use 2-3 clear ## headings and 8-12 point-wise bullet points."
            SummaryLength.DETAILED -> "Use 3-4 clear ## headings and 12-18 thorough exam-oriented bullet points."
        }
        val prompt = """
            Create a structured point-wise study summary in ${language.displayName} strictly from the text below.
            $detailInstruction
            Use Markdown headings (`## Topic`) and bullets (`- **Concept**: explanation`).
            Return ONLY valid JSON matching this exact schema:
            {"summary":"## Overview\n- **Point**: ...","key_concepts":["concept1","concept2","concept3"]}
            
            TEXT:
            ${sourceText.take(MAX_PROMPT_SOURCE_CHARS)}
        """.trimIndent()

        val raw = session.generate(
            systemInstruction = JSON_SYSTEM_PROMPT,
            prompt = prompt,
            maxOutputTokens = 750,
            temperature = 0.2,
        )
        return StudyPackJsonParser.parseSummary(raw)
    }

    private suspend fun generateQuestionsPass(
        session: OnDeviceLlmEngine.LlmSession,
        sourceText: String,
        language: Language,
    ): QuestionBundle? {
        val prompt = """
            Generate exam questions and accurate answers in ${language.displayName} strictly grounded in the text below.
            Include 2 important questions, 2 short 2-mark questions, and 2 detailed 5-mark questions.
            Return ONLY valid JSON matching this schema:
            {
              "important":[{"question":"...","answer":"...","marks":3,"source":"text"}],
              "two_mark":[{"question":"...","answer":"...","marks":2,"source":"text"}],
              "five_mark":[{"question":"...","answer":"...","marks":5,"source":"text"}]
            }
            
            TEXT:
            ${sourceText.take(MAX_PROMPT_SOURCE_CHARS)}
        """.trimIndent()

        val raw = session.generate(
            systemInstruction = JSON_SYSTEM_PROMPT,
            prompt = prompt,
            maxOutputTokens = 850,
            temperature = 0.2,
        )
        return StudyPackJsonParser.parseQuestions(raw)
    }

    private suspend fun generateMcqsPass(
        session: OnDeviceLlmEngine.LlmSession,
        sourceText: String,
        language: Language,
    ): List<McqItem> {
        val prompt = """
            Generate 4 multiple-choice questions in ${language.displayName} strictly from the text below.
            Each MCQ must have 4 distinct options, a valid 0-based correct_index (0..3), and a brief explanation.
            Return ONLY valid JSON matching this schema:
            {
              "mcqs":[
                {
                  "question":"...",
                  "options":["Option A","Option B","Option C","Option D"],
                  "correct_index":0,
                  "explanation":"..."
                }
              ]
            }
            
            TEXT:
            ${sourceText.take(MAX_PROMPT_SOURCE_CHARS)}
        """.trimIndent()

        val raw = session.generate(
            systemInstruction = JSON_SYSTEM_PROMPT,
            prompt = prompt,
            maxOutputTokens = 800,
            temperature = 0.2,
        )
        return StudyPackJsonParser.parseMcqs(raw)
    }

    private suspend fun generateRevisionPass(
        session: OnDeviceLlmEngine.LlmSession,
        sourceText: String,
        language: Language,
    ): ParsedRevisionPayload? {
        val prompt = """
            Extract revision study material in ${language.displayName} strictly from the text below.
            Include definitions, key points, short notes, and quick revision lines.
            Return ONLY valid JSON matching this schema:
            {
              "definitions":[{"term":"...","definition":"..."}],
              "key_points":["...","..."],
              "short_notes":[{"heading":"...","points":["...","..."]}],
              "quick_revision":["...","..."]
            }
            
            TEXT:
            ${sourceText.take(MAX_PROMPT_SOURCE_CHARS)}
        """.trimIndent()

        val raw = session.generate(
            systemInstruction = JSON_SYSTEM_PROMPT,
            prompt = prompt,
            maxOutputTokens = 800,
            temperature = 0.2,
        )
        return StudyPackJsonParser.parseRevision(raw)
    }

    private suspend fun translateTextBlock(
        session: OnDeviceLlmEngine.LlmSession,
        markdown: String,
        targetLanguage: Language,
    ): String? {
        val prompt = """
            Translate the following Markdown study summary into ${targetLanguage.displayName}.
            Preserve all `##` headings and `- ` bullet formatting. Return only the translated text.
            
            TEXT:
            ${markdown.take(MAX_PROMPT_SOURCE_CHARS)}
        """.trimIndent()
        return runCatching {
            session.generate(
                systemInstruction = "You are an accurate academic translator. Keep Markdown formatting intact.",
                prompt = prompt,
                maxOutputTokens = 750,
                temperature = 0.15,
            )
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private suspend fun translateLines(
        session: OnDeviceLlmEngine.LlmSession,
        lines: List<String>,
        targetLanguage: Language,
    ): List<String>? {
        val joined = lines.take(10).joinToString("\n") { "- $it" }
        val prompt = """
            Translate each bullet point into ${targetLanguage.displayName}. Keep one bullet per line starting with `- `.
            
            $joined
        """.trimIndent()
        val raw = runCatching {
            session.generate(
                systemInstruction = "Translate faithfully. Output only bullet lines.",
                prompt = prompt,
                maxOutputTokens = 550,
                temperature = 0.15,
            )
        }.getOrNull() ?: return null

        val parsed = raw.lines()
            .map { it.trim().removePrefix("- ").removePrefix("* ").trim() }
            .filter { it.isNotBlank() }
        return parsed.takeIf { it.isNotEmpty() }
    }

    private suspend fun runBlockingExtractiveQuestions(
        extraction: LocalExtractionResult,
        language: Language,
        summaryLength: SummaryLength,
    ): QuestionBundle = OnDeviceExtractiveStudyGenerator.generateStudyPack(
        jobId = "fallback",
        fileName = "document",
        fileType = "txt",
        sizeBytes = 0L,
        extraction = extraction,
        language = language,
        summaryLength = summaryLength,
        generateQuestions = true,
        generateMcqs = false,
    ).questions

    private suspend fun runBlockingExtractiveMcqs(
        extraction: LocalExtractionResult,
        jobId: String,
        language: Language,
        summaryLength: SummaryLength,
    ): List<McqItem> = OnDeviceExtractiveStudyGenerator.generateStudyPack(
        jobId = jobId,
        fileName = "document",
        fileType = "txt",
        sizeBytes = 0L,
        extraction = extraction,
        language = language,
        summaryLength = summaryLength,
        generateQuestions = false,
        generateMcqs = true,
    ).mcqs

    companion object {
        private const val CHUNK_CHAR_LIMIT = 2000
        private const val MAX_CHUNKS_ON_DEVICE = 5
        private const val MAX_DIGEST_CHARS = 3500
        private const val MAX_PROMPT_SOURCE_CHARS = 3000

        private const val JSON_SYSTEM_PROMPT =
            "You are AbhyasMitra AI, an accurate academic study assistant. " +
                "Respond with valid JSON only, with no markdown prose before or after the JSON object. " +
                "Never invent facts not present in the provided text."
    }
}
