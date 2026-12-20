package com.abhyasmitra.ai.domain.util

import java.text.Normalizer

/**
 * Pure text normalization, sentence splitting (Latin + Devanagari danda), and
 * sentence-aware chunking utilities used by the on-device extraction and AI pipeline.
 */
object TextProcessing {

    private val whitespaceRegex = Regex("[ \\t\\u000C\\u000B]+")
    private val blankLinesRegex = Regex("\\n{3,}")
    private val controlRegex = Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F]")
    private val devanagariBoundaryRegex = Regex("(?<=[।!?])\\s+")
    private val sentenceBoundaryRegex = Regex("(?<=[.!?])\\s+(?=[A-Z0-9\"'(\\[\\u0900-\\u097F])")
    private val devanagariCharRegex = Regex("[\\u0900-\\u097F]")

    fun cleanText(raw: String): String {
        if (raw.isBlank()) return ""
        val normalized = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        val noControl = controlRegex.matcherReplace(normalized, " ")
        val unifiedNewlines = noControl.replace("\r\n", "\n").replace('\r', '\n')
        val lines = unifiedNewlines
            .split('\n')
            .map { whitespaceRegex.replace(it, " ").trim() }
        val joined = lines.joinToString("\n")
        return blankLinesRegex.replace(joined, "\n\n").trim()
    }

    fun normalizeInline(raw: String): String =
        whitespaceRegex.replace(raw.replace('\n', ' '), " ").trim()

    fun splitSentences(raw: String): List<String> {
        val inline = normalizeInline(raw)
        if (inline.isEmpty()) return emptyList()
        val rough = devanagariBoundaryRegex.split(inline)
        val sentences = mutableListOf<String>()
        for (part in rough) {
            sentences.addAll(sentenceBoundaryRegex.split(part))
        }
        return sentences.mapNotNull { candidate ->
            val trimmed = candidate.trim(' ', '\t', '\n', '-', '•', '*')
            if (trimmed.length < 3) {
                null
            } else {
                val last = trimmed.last()
                if (last == '.' || last == '!' || last == '?' || last == '।') {
                    trimmed
                } else {
                    "$trimmed."
                }
            }
        }
    }

    fun chunkText(raw: String, maxChars: Int = 2400): List<String> {
        val cleaned = cleanText(raw)
        if (cleaned.isEmpty()) return emptyList()
        if (cleaned.length <= maxChars) return listOf(cleaned)

        val sentences = splitSentences(cleaned)
        if (sentences.isEmpty()) {
            return cleaned.chunked(maxChars)
        }

        val chunks = mutableListOf<String>()
        val current = StringBuilder()
        for (sentence in sentences) {
            if (sentence.length > maxChars) {
                if (current.isNotEmpty()) {
                    chunks.add(current.toString().trim())
                    current.clear()
                }
                chunks.addAll(sentence.chunked(maxChars))
                continue
            }
            if (current.isNotEmpty() && (current.length + 1 + sentence.length) > maxChars) {
                chunks.add(current.toString().trim())
                current.clear()
            }
            if (current.isNotEmpty()) current.append(' ')
            current.append(sentence)
        }
        if (current.isNotEmpty()) {
            chunks.add(current.toString().trim())
        }
        return chunks
    }

    fun devanagariRatio(raw: String): Double {
        if (raw.isEmpty()) return 0.0
        val count = devanagariCharRegex.findAll(raw).count()
        return count.toDouble() / raw.length.coerceAtLeast(1)
    }

    private fun Regex.matcherReplace(input: String, replacement: String): String =
        this.replace(input, replacement)
}
