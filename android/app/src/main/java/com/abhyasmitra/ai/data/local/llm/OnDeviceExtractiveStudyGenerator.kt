package com.abhyasmitra.ai.data.local.llm

import com.abhyasmitra.ai.data.local.extract.LocalExtractionResult
import com.abhyasmitra.ai.domain.model.DefinitionItem
import com.abhyasmitra.ai.domain.model.DocumentInfo
import com.abhyasmitra.ai.domain.model.Language
import com.abhyasmitra.ai.domain.model.McqItem
import com.abhyasmitra.ai.domain.model.QuestionBundle
import com.abhyasmitra.ai.domain.model.QuestionItem
import com.abhyasmitra.ai.domain.model.ShortNote
import com.abhyasmitra.ai.domain.model.StudyResult
import com.abhyasmitra.ai.domain.model.Summary
import com.abhyasmitra.ai.domain.model.SummaryLength
import com.abhyasmitra.ai.domain.usecase.ParsedRevisionPayload
import com.abhyasmitra.ai.domain.util.TextProcessing
import java.time.Instant
import java.util.Locale
import kotlin.math.abs
import kotlin.random.Random

/**
 * Deterministic, zero-network on-device study material generator.
 *
 * Uses keyword/bigram TF scoring, sentence ranking, definition pattern extraction,
 * and answer-span cloze/comprehension construction strictly grounded in the extracted
 * document text. Allows 100% offline processing on any Android device even before
 * downloading a .litertlm model or on devices that do not support LiteRT-LM.
 */
object OnDeviceExtractiveStudyGenerator {

    private val wordRegex = Regex("[A-Za-z][A-Za-z'\\-]{2,}|[\\u0900-\\u097F]{2,}")
    private val capitalizedPhraseRegex = Regex("\\b([A-Z][A-Za-z0-9'\\-]+(?:\\s+[A-Z][A-Za-z0-9'\\-]+){0,2})\\b")
    private val concreteWordRegex = Regex("[A-Za-z\\u0900-\\u097F][A-Za-z\\u0900-\\u097F'\\-]{3,}")
    private val definitionRegex = Regex(
        "^(?<term>[A-Z\\u0900-\\u097F][A-Za-z0-9\\u0900-\\u097F'\\-]*(?:\\s+[A-Za-z0-9\\u0900-\\u097F'\\-]+){0,5})\\s+" +
            "(?:is|are|was|were|refers to|refer to|means|is defined as|are defined as|" +
            "is known as|are known as|can be defined as)\\s+" +
            "(?<definition>.{15,320}?)[.!?।](?:\\s|$)"
    )

    private val stopwords = setOf(
        "the", "and", "for", "are", "but", "not", "you", "all", "any", "can", "had",
        "her", "was", "one", "our", "out", "day", "get", "has", "him", "his", "how",
        "its", "may", "new", "now", "old", "see", "two", "way", "who", "boy", "did",
        "she", "use", "this", "that", "with", "from", "they", "will", "would",
        "there", "their", "what", "about", "which", "when", "make", "like", "time",
        "just", "know", "take", "into", "your", "some", "them", "than", "then",
        "only", "come", "made", "over", "also", "back", "after", "work", "first",
        "well", "even", "want", "because", "these", "give", "most", "been", "have",
        "were", "said", "each", "much", "more", "very", "such", "here", "where",
        "while", "should", "could", "other", "many", "does", "being", "under",
        "between", "through", "during", "before", "above", "below", "again",
        "further", "once", "both", "few", "own", "same", "too", "using", "used",
        "based", "chapter", "page", "figure", "table", "section", "example",
        "following", "however", "therefore", "thus", "hence", "might", "must",
        "shall", "upon", "within", "without", "among", "across", "along", "around",
        "called", "known", "various", "different", "important", "main", "part",
        "form", "type", "types", "kind", "including", "include", "includes", "etc",
        "throughout", "upward", "downward", "toward", "towards", "inside", "outside",
        "together", "ahead", "behind", "onto", "amongst",
        "है", "हैं", "का", "की", "के", "को", "में", "से", "और", "यह", "वह",
        "एक", "पर", "हो", "था", "थी", "थे", "कर", "लिए", "साथ", "जो", "कि",
        "आहे", "आहेत", "आणि", "या", "ते", "ती", "ला", "मध्ये", "पासून",
    )

    private val sentenceStartBad = setOf(
        "this", "that", "these", "those", "it", "they", "he", "she", "we", "i",
        "there", "here", "such", "some", "many", "most", "each", "another", "the",
        "a", "an", "in", "on", "for", "with", "by", "as", "at", "from", "of",
    )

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
        modeNote: String? = null,
        onProgress: suspend (progress: Int, stage: String) -> Unit = { _, _ -> },
    ): StudyResult {
        val text = extraction.text
        val warnings = extraction.warnings.toMutableList()
        if (!modeNote.isNullOrBlank()) {
            warnings.add(modeNote)
        }

        val devanagari = TextProcessing.devanagariRatio(text)
        val sourceIsDevanagari = devanagari > 0.15
        val actualLanguage: Language
        val translationStatus: String
        if (language != Language.ENGLISH && !sourceIsDevanagari) {
            actualLanguage = Language.ENGLISH
            translationStatus = "failed"
            warnings.add(
                "Built-in on-device analyzer outputs in the document's language (English). " +
                    "Download an on-device AI model in Settings → On-Device AI to translate into ${language.displayName}."
            )
        } else {
            actualLanguage = language
            translationStatus = "not_requested"
        }

        onProgress(40, "summarizing")
        val keywordList = extractKeywords(text, limit = 24)
        val concepts = buildKeyConcepts(keywordList, limit = 8)
        val sentences = TextProcessing.splitSentences(text)
        val sentenceBudget = when (summaryLength) {
            SummaryLength.SHORT -> 5
            SummaryLength.MEDIUM -> 9
            SummaryLength.DETAILED -> 14
        }
        val rankedSummarySentences = rankSentences(sentences, keywordList, limit = sentenceBudget)
        val summaryMarkdown = buildSummaryMarkdown(rankedSummarySentences, concepts, sentences)

        onProgress(60, "questions")
        val drafts = buildQuestionDrafts(sentences, keywordList, limit = 14)
        val questions = if (generateQuestions) {
            splitQuestions(drafts)
        } else {
            QuestionBundle(emptyList(), emptyList(), emptyList())
        }

        onProgress(76, "mcqs")
        val mcqs = if (generateMcqs) {
            buildMcqs(drafts, keywordList, seed = jobId, limit = 8)
        } else {
            emptyList()
        }
        if (generateMcqs && mcqs.isEmpty()) {
            warnings.add("Not enough distinct key terms were found to build multiple-choice options.")
        }

        onProgress(90, "revision")
        val revision = buildRevision(text, sentences, keywordList)
        val nowIso = Instant.now().toString()
        onProgress(98, "finalizing")

        return StudyResult(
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
                languageActual = actualLanguage,
                translationStatus = translationStatus,
                warnings = warnings.distinct(),
            ),
            summary = Summary(
                text = summaryMarkdown,
                keyConcepts = concepts,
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

    fun buildRevision(
        text: String,
        sentences: List<String> = TextProcessing.splitSentences(text),
        keywordList: List<String> = extractKeywords(text, limit = 24),
    ): ParsedRevisionPayload {
        val definitions = extractDefinitions(sentences, limit = 10)
        val keyPoints = rankSentences(sentences, keywordList, limit = 12)
            .map { truncate(it, 260) }
            .distinct()
        val shortNotes = buildShortNotes(sentences, keywordList, keyPoints, limit = 6)
        val quickRevision = keyPoints
            .map { truncate(it, 170) }
            .filter { it.isNotBlank() }
            .distinct()
            .take(8)
        return ParsedRevisionPayload(
            definitions = definitions,
            keyPoints = keyPoints,
            shortNotes = shortNotes,
            quickRevision = quickRevision,
        )
    }

    internal fun extractKeywords(text: String, limit: Int = 18): List<String> {
        val tokens = tokenize(text)
        if (tokens.isEmpty()) return emptyList()

        val counts = HashMap<String, Int>()
        for (token in tokens) {
            if (token in stopwords || token.length < 3 || token.all { it.isDigit() }) continue
            counts[token] = (counts[token] ?: 0) + 1
        }

        val bigrams = HashMap<String, Int>()
        for (i in 0 until tokens.size - 1) {
            val first = tokens[i]
            val second = tokens[i + 1]
            if (first in stopwords || second in stopwords) continue
            if (first.length < 3 || second.length < 3) continue
            val pair = "$first $second"
            bigrams[pair] = (bigrams[pair] ?: 0) + 1
        }

        val scored = mutableListOf<Pair<Double, String>>()
        for ((word, count) in counts) {
            scored.add(count * (1.0 + minOf(word.length, 12) / 24.0) to word)
        }
        for ((bigram, count) in bigrams) {
            if (count >= 2) {
                scored.add(count * 1.8 to bigram)
            }
        }
        scored.sortWith(compareByDescending<Pair<Double, String>> { it.first }.thenBy { it.second })

        val result = mutableListOf<String>()
        val seen = HashSet<String>()
        for ((_, phrase) in scored) {
            val key = phrase.lowercase(Locale.US)
            if (key in seen) continue
            result.removeAll { other ->
                val parts = other.split(' ')
                key != other && key in parts
            }
            seen.add(key)
            result.add(phrase)
            if (result.size >= limit) break
        }
        return result
    }

    private fun buildKeyConcepts(keywordList: List<String>, limit: Int): List<String> =
        keywordList
            .map { phrase ->
                phrase.split(' ').joinToString(" ") { part ->
                    part.replaceFirstChar { ch ->
                        if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
                    }
                }
            }
            .distinctBy { it.lowercase(Locale.US) }
            .take(limit)

    private fun rankSentences(
        sentences: List<String>,
        keywordList: List<String>,
        limit: Int,
    ): List<String> {
        if (sentences.isEmpty()) return emptyList()
        val weights = keywordList.mapIndexed { idx, word ->
            word.lowercase(Locale.US) to (1.0 + idx * 0.03)
        }.toMap()
        val total = sentences.size.coerceAtLeast(1)
        val seenFingerprints = HashSet<String>()
        val scored = mutableListOf<Triple<Double, Int, String>>()

        sentences.forEachIndexed { index, sentence ->
            if (sentence.length !in 40..520) return@forEachIndexed
            val fp = fingerprint(sentence)
            if (!seenFingerprints.add(fp)) return@forEachIndexed
            val tokens = tokenize(sentence)
            if (tokens.isEmpty()) return@forEachIndexed

            var score = 0.0
            for (token in tokens) {
                weights[token]?.let { score += it }
            }
            val uniqueRatio = tokens.toSet().size.toDouble() / tokens.size.toDouble()
            score *= (0.6 + uniqueRatio)
            score += (1.0 - index.toDouble() / total.toDouble()).coerceAtLeast(0.0) * 1.2
            if (sentence.length in 90..320) score += 0.8
            scored.add(Triple(score, index, sentence))
        }

        if (scored.isEmpty()) {
            return sentences.take(limit)
        }
        val top = scored
            .sortedWith(compareByDescending<Triple<Double, Int, String>> { it.first }.thenBy { it.second })
            .take(limit)
            .sortedBy { it.second } // Keep reading order for coherent summary
        return top.map { it.third }
    }

    private fun buildSummaryMarkdown(
        rankedSentences: List<String>,
        concepts: List<String>,
        fallbackSentences: List<String>,
    ): String {
        val chosen = rankedSentences.ifEmpty { fallbackSentences.take(5) }
        if (chosen.isEmpty()) return ""

        val out = StringBuilder()
        val overviewCount = minOf(3, chosen.size)
        out.append("## Overview\n")
        for (i in 0 until overviewCount) {
            out.append("- ").append(chosen[i]).append('\n')
        }

        val rest = chosen.drop(overviewCount)
        if (rest.isNotEmpty()) {
            out.append("\n## Key Points\n")
            rest.forEachIndexed { idx, sentence ->
                val tag = concepts.firstOrNull { concept ->
                    sentence.contains(concept, ignoreCase = true)
                }
                if (tag != null && idx < 6) {
                    out.append("- **").append(tag).append("**: ").append(sentence).append('\n')
                } else {
                    out.append("- ").append(sentence).append('\n')
                }
            }
        }
        return out.toString().trim()
    }

    private fun extractDefinitions(sentences: List<String>, limit: Int): List<DefinitionItem> {
        val out = mutableListOf<DefinitionItem>()
        val seenTerms = HashSet<String>()
        for (sentence in sentences) {
            val match = definitionRegex.find(sentence.trim()) ?: continue
            val term = TextProcessing.normalizeInline(match.groups["term"]?.value.orEmpty())
                .trim(' ', ',', ';', ':', '-')
            var def = TextProcessing.normalizeInline(match.groups["definition"]?.value.orEmpty())
                .trim(' ', ',', ';', ':', '-')
            if (term.isEmpty() || def.isEmpty()) continue
            val lowered = term.lowercase(Locale.US)
            if (lowered in seenTerms || lowered in stopwords) continue
            val termWords = term.split(' ')
            if (termWords.size > 6) continue
            if (termWords.size == 1 && lowered in sentenceStartBad) continue
            def = def.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
            seenTerms.add(lowered)
            out.add(DefinitionItem(term = term, definition = "$def."))
            if (out.size >= limit) break
        }
        return out
    }

    private fun buildShortNotes(
        sentences: List<String>,
        keywordList: List<String>,
        keyPoints: List<String>,
        limit: Int,
    ): List<ShortNote> {
        val notes = mutableListOf<ShortNote>()
        val used = HashSet<String>()
        for (kw in keywordList) {
            if (notes.size >= limit) break
            val lowered = kw.lowercase(Locale.US)
            if (!used.add(lowered)) continue
            val related = sentences.filter {
                it.length in 45..360 && it.contains(lowered, ignoreCase = true)
            }.sortedBy { abs(it.length - 150) }
            if (related.isEmpty()) continue
            val heading = kw.split(' ').joinToString(" ") { part ->
                part.replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString() }
            }
            notes.add(ShortNote(heading = heading, points = related.take(3).map { truncate(it, 230) }))
        }
        if (notes.isEmpty() && keyPoints.isNotEmpty()) {
            notes.add(ShortNote(heading = "Key Takeaways", points = keyPoints.take(4).map { truncate(it, 230) }))
        }
        return notes
    }

    private data class Draft(
        val question: String,
        val answerSpan: String,
        val answerSentence: String,
        val marks: Int,
        val score: Double,
    )

    private fun buildQuestionDrafts(
        sentences: List<String>,
        keywordList: List<String>,
        limit: Int,
    ): List<Draft> {
        val ranked = rankSentences(sentences, keywordList, limit = limit * 2)
        val drafts = mutableListOf<Draft>()
        val usedSpans = HashSet<String>()

        ranked.forEachIndexed { idx, sentence ->
            if (drafts.size >= limit) return@forEachIndexed
            val span = pickAnswerSpan(sentence, keywordList)
            if (span.isBlank()) return@forEachIndexed
            val spanKey = span.lowercase(Locale.US)
            if (!usedSpans.add(spanKey)) return@forEachIndexed

            val defMatch = definitionRegex.find(sentence.trim())
            val questionText = if (defMatch != null) {
                val term = defMatch.groups["term"]?.value?.trim().orEmpty()
                if (term.isNotEmpty()) "Explain $term." else "What does the document state about $span?"
            } else {
                "What does the document explain about $span?"
            }

            val matchedCount = keywordList.count { sentence.contains(it, ignoreCase = true) }
            val marks = if (matchedCount >= 3 || sentence.length >= 210 || idx < 2) 5 else 2
            drafts.add(
                Draft(
                    question = questionText,
                    answerSpan = span,
                    answerSentence = sentence,
                    marks = marks,
                    score = (1.0 - idx * 0.04).coerceAtLeast(0.2),
                )
            )
        }
        return drafts
    }

    private fun splitQuestions(drafts: List<Draft>): QuestionBundle {
        if (drafts.isEmpty()) return QuestionBundle(emptyList(), emptyList(), emptyList())
        val sorted = drafts.sortedWith(compareByDescending<Draft> { it.score }.thenBy { it.question })
        val important = sorted.take(3).mapIndexed { i, d ->
            QuestionItem(id = "local_imp_${i + 1}", question = d.question, answer = d.answerSentence, marks = 3, source = truncate(d.answerSentence, 260))
        }
        val remaining = sorted.drop(3)
        var twoMark = remaining.filter { it.marks == 2 }
        var fiveMark = remaining.filter { it.marks == 5 }
        if (twoMark.isEmpty() && fiveMark.size > 1) {
            val splitAt = (fiveMark.size / 2).coerceAtLeast(1)
            twoMark = fiveMark.take(splitAt)
            fiveMark = fiveMark.drop(splitAt)
        }
        return QuestionBundle(
            important = important,
            twoMark = twoMark.mapIndexed { i, d ->
                QuestionItem(id = "local_2m_${i + 1}", question = d.question, answer = d.answerSentence, marks = 2, source = truncate(d.answerSentence, 260))
            },
            fiveMark = fiveMark.mapIndexed { i, d ->
                QuestionItem(id = "local_5m_${i + 1}", question = d.question, answer = d.answerSentence, marks = 5, source = truncate(d.answerSentence, 260))
            },
        )
    }

    private fun buildMcqs(
        drafts: List<Draft>,
        keywordList: List<String>,
        seed: String,
        limit: Int,
    ): List<McqItem> {
        val rng = Random(seed.hashCode())
        val pool = mutableListOf<String>()
        drafts.forEach { d ->
            if (d.answerSpan.length in 2..65) pool.add(d.answerSpan)
        }
        keywordList.forEach { kw ->
            val titled = kw.split(' ').joinToString(" ") { p ->
                p.replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString() }
            }
            if (titled.length in 2..60) pool.add(titled)
        }
        val uniquePool = pool.distinctBy { it.lowercase(Locale.US) }
        val mcqs = mutableListOf<McqItem>()

        for (draft in drafts) {
            if (mcqs.size >= limit) break
            val correct = draft.answerSpan.trim()
            if (correct.length !in 2..65) continue

            val spanRegex = Regex("(?<!\\w)${Regex.escape(correct)}(?!\\w)", RegexOption.IGNORE_CASE)
            if (!spanRegex.containsMatchIn(draft.answerSentence)) continue

            val distractors = uniquePool.filter { opt ->
                val lOpt = opt.lowercase(Locale.US)
                val lCor = correct.lowercase(Locale.US)
                lOpt != lCor && !lOpt.startsWith(lCor) && !lCor.startsWith(lOpt)
            }.shuffled(rng).take(3)
            if (distractors.size < 3) continue

            val options = (listOf(correct) + distractors).shuffled(rng)
            val correctIdx = options.indexOf(correct).coerceAtLeast(0)
            val blanked = spanRegex.replaceFirst(draft.answerSentence, "______")
            val question = "Fill in the blank based on the study material:\n\"${truncate(blanked, 220)}\""
            val explanation = "The correct term is \"$correct\". Source: \"${truncate(draft.answerSentence, 220)}\""

            mcqs.add(
                McqItem(
                    id = "local_mcq_${mcqs.size + 1}",
                    question = question,
                    options = options,
                    correctIndex = correctIdx,
                    answer = correct,
                    explanation = explanation,
                )
            )
        }
        return mcqs
    }

    private fun pickAnswerSpan(sentence: String, keywordList: List<String>): String {
        if (sentence.split(' ').size < 5) return ""

        // 1. Multi-word keyword in sentence
        for (kw in keywordList) {
            if (' ' !in kw || kw.length < 5) continue
            val rx = Regex("(?<!\\w)${Regex.escape(kw)}(?!\\w)", RegexOption.IGNORE_CASE)
            val m = rx.find(sentence)
            if (m != null && m.range.first > 0) return m.value
        }

        // 2. Capitalized phrase not at index 0
        for (m in capitalizedPhraseRegex.findAll(sentence)) {
            val span = m.groupValues[1].trim()
            if (m.range.first <= 1 || span.length < 4) continue
            if (span.lowercase(Locale.US) in stopwords) continue
            if (span.split(' ').size > 3) continue
            return span
        }

        // 3. Single concrete keyword
        val singleCandidates = keywordList
            .filter { ' ' !in it && it.length >= 4 && it !in stopwords }
            .sortedWith(compareByDescending<String> { it.length }.thenBy { keywordList.indexOf(it) })
        for (kw in singleCandidates) {
            val rx = Regex("(?<!\\w)${Regex.escape(kw)}(?!\\w)", RegexOption.IGNORE_CASE)
            val m = rx.find(sentence) ?: continue
            val word = m.value
            val low = word.lowercase(Locale.US)
            if (low.endsWith("ing") || low.endsWith("ed") || low.endsWith("ly")) continue
            return word
        }

        // 4. Concrete word fallback
        for (m in concreteWordRegex.findAll(sentence)) {
            val candidate = m.value
            if (candidate.lowercase(Locale.US) !in stopwords) return candidate
        }
        return ""
    }

    private fun tokenize(text: String): List<String> =
        wordRegex.findAll(text).map { it.value.lowercase(Locale.US) }.toList()

    private fun fingerprint(text: String): String =
        tokenize(text).filter { it !in stopwords }.take(12).joinToString(" ")

    private fun truncate(text: String, maxChars: Int): String {
        val trimmed = TextProcessing.normalizeInline(text)
        if (trimmed.length <= maxChars) return trimmed
        val slice = trimmed.substring(0, (maxChars - 1).coerceAtLeast(1))
        val lastSpace = slice.lastIndexOf(' ')
        return (if (lastSpace > maxChars / 2) slice.substring(0, lastSpace) else slice).trimEnd() + "…"
    }
}
