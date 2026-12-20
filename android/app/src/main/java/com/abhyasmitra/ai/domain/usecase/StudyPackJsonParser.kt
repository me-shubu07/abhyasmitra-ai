package com.abhyasmitra.ai.domain.usecase

import com.abhyasmitra.ai.domain.model.DefinitionItem
import com.abhyasmitra.ai.domain.model.McqItem
import com.abhyasmitra.ai.domain.model.QuestionBundle
import com.abhyasmitra.ai.domain.model.QuestionItem
import com.abhyasmitra.ai.domain.model.ShortNote
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

data class ParsedSummaryPayload(
    val summaryMarkdown: String,
    val keyConcepts: List<String>,
)

data class ParsedRevisionPayload(
    val definitions: List<DefinitionItem>,
    val keyPoints: List<String>,
    val shortNotes: List<ShortNote>,
    val quickRevision: List<String>,
)

/**
 * Defensive parser for JSON responses returned by small quantized on-device models.
 * Strips markdown fences, repairs common trailing text, validates required fields,
 * and never invents placeholder items.
 */
object StudyPackJsonParser {

    private val gson = Gson()

    fun extractJsonObject(raw: String): JsonObject? {
        val cleaned = stripCodeFences(raw)
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val slice = cleaned.substring(start, end + 1)
        return runCatching {
            val parsed = JsonParser.parseString(slice)
            if (parsed.isJsonObject) parsed.asJsonObject else null
        }.getOrNull()
    }

    fun parseSummary(raw: String): ParsedSummaryPayload? {
        val obj = extractJsonObject(raw)
        if (obj != null) {
            val text = obj.stringOrBlank("summary")
                .ifBlank { obj.stringOrBlank("summary_markdown") }
                .ifBlank { obj.stringOrBlank("text") }
            val concepts = obj.stringList("key_concepts")
                .ifEmpty { obj.stringList("concepts") }
                .distinct()
                .take(8)
            if (text.isNotBlank()) {
                return ParsedSummaryPayload(summaryMarkdown = text.trim(), keyConcepts = concepts)
            }
        }
        // Fallback: if the model wrote clean Markdown directly without wrapping JSON
        val plain = stripCodeFences(raw).trim()
        return if (plain.length >= 40 && !plain.startsWith("{")) {
            ParsedSummaryPayload(summaryMarkdown = plain, keyConcepts = emptyList())
        } else {
            null
        }
    }

    fun parseQuestions(raw: String): QuestionBundle? {
        val obj = extractJsonObject(raw) ?: return null
        val important = parseQuestionArray(obj.get("important"), defaultMarks = 3, prefix = "imp")
        val twoMark = parseQuestionArray(obj.get("two_mark"), defaultMarks = 2, prefix = "2m")
        val fiveMark = parseQuestionArray(obj.get("five_mark"), defaultMarks = 5, prefix = "5m")

        val total = important.size + twoMark.size + fiveMark.size
        if (total == 0) return null
        return QuestionBundle(
            important = important,
            twoMark = twoMark,
            fiveMark = fiveMark,
        )
    }

    fun parseMcqs(raw: String): List<McqItem> {
        val obj = extractJsonObject(raw) ?: return emptyList()
        val array = obj.get("mcqs")?.takeIf { it.isJsonArray }?.asJsonArray
            ?: obj.get("questions")?.takeIf { it.isJsonArray }?.asJsonArray
            ?: return emptyList()

        val items = mutableListOf<McqItem>()
        array.forEachIndexed { idx, element ->
            if (!element.isJsonObject) return@forEachIndexed
            val itemObj = element.asJsonObject
            val question = itemObj.stringOrBlank("question")
            val options = itemObj.stringList("options").distinct().take(4)
            if (question.isBlank() || options.size < 2) return@forEachIndexed

            val rawIdx = itemObj.intOrNull("correct_index")
            val answerText = itemObj.stringOrBlank("answer")
            val resolvedIndex = when {
                rawIdx != null && rawIdx in options.indices -> rawIdx
                answerText.isNotBlank() -> options.indexOfFirst {
                    it.equals(answerText, ignoreCase = true)
                }.takeIf { it >= 0 } ?: 0
                else -> 0
            }
            val resolvedAnswer = options[resolvedIndex]
            val explanation = itemObj.stringOrBlank("explanation")
                .ifBlank { "Supported by the document context: $resolvedAnswer." }

            items.add(
                McqItem(
                    id = itemObj.stringOrBlank("id").ifBlank { "mcq_${idx + 1}" },
                    question = question,
                    options = options,
                    correctIndex = resolvedIndex,
                    answer = resolvedAnswer,
                    explanation = explanation,
                )
            )
        }
        return items
    }

    fun parseRevision(raw: String): ParsedRevisionPayload? {
        val obj = extractJsonObject(raw) ?: return null

        val definitions = mutableListOf<DefinitionItem>()
        obj.get("definitions")?.takeIf { it.isJsonArray }?.asJsonArray?.forEach { el ->
            if (el.isJsonObject) {
                val defObj = el.asJsonObject
                val term = defObj.stringOrBlank("term")
                val def = defObj.stringOrBlank("definition")
                if (term.isNotBlank() && def.isNotBlank()) {
                    definitions.add(DefinitionItem(term = term, definition = def))
                }
            }
        }

        val keyPoints = obj.stringList("key_points").distinct()

        val shortNotes = mutableListOf<ShortNote>()
        obj.get("short_notes")?.takeIf { it.isJsonArray }?.asJsonArray?.forEach { el ->
            if (el.isJsonObject) {
                val noteObj = el.asJsonObject
                val heading = noteObj.stringOrBlank("heading")
                val points = noteObj.stringList("points")
                if (heading.isNotBlank() && points.isNotEmpty()) {
                    shortNotes.add(ShortNote(heading = heading, points = points))
                }
            }
        }

        val quickRevision = obj.stringList("quick_revision").distinct()

        if (definitions.isEmpty() && keyPoints.isEmpty() && shortNotes.isEmpty() && quickRevision.isEmpty()) {
            return null
        }

        return ParsedRevisionPayload(
            definitions = definitions,
            keyPoints = keyPoints,
            shortNotes = shortNotes,
            quickRevision = quickRevision,
        )
    }

    private fun parseQuestionArray(
        element: JsonElement?,
        defaultMarks: Int,
        prefix: String,
    ): List<QuestionItem> {
        if (element == null || !element.isJsonArray) return emptyList()
        val list = mutableListOf<QuestionItem>()
        element.asJsonArray.forEachIndexed { idx, item ->
            if (!item.isJsonObject) return@forEachIndexed
            val obj = item.asJsonObject
            val q = obj.stringOrBlank("question")
            val a = obj.stringOrBlank("answer")
            if (q.isNotBlank() && a.isNotBlank()) {
                list.add(
                    QuestionItem(
                        id = obj.stringOrBlank("id").ifBlank { "${prefix}_${idx + 1}" },
                        question = q,
                        answer = a,
                        marks = obj.intOrNull("marks") ?: defaultMarks,
                        source = obj.stringOrBlank("source"),
                    )
                )
            }
        }
        return list
    }

    private fun stripCodeFences(raw: String): String {
        var text = raw.trim()
        if (text.startsWith("```")) {
            val firstNewline = text.indexOf('\n')
            if (firstNewline >= 0) {
                text = text.substring(firstNewline + 1)
            }
            if (text.endsWith("```")) {
                text = text.removeSuffix("```")
            }
        }
        return text.trim()
    }

    private fun JsonObject.stringOrBlank(key: String): String {
        val el = get(key) ?: return ""
        return if (el.isJsonPrimitive) el.asString.trim() else ""
    }

    private fun JsonObject.intOrNull(key: String): Int? {
        val el = get(key) ?: return null
        return runCatching { if (el.isJsonPrimitive) el.asInt else null }.getOrNull()
    }

    private fun JsonObject.stringList(key: String): List<String> {
        val el = get(key) ?: return emptyList()
        if (!el.isJsonArray) return emptyList()
        return el.asJsonArray.mapNotNull { item ->
            if (item.isJsonPrimitive) item.asString.trim().takeIf { it.isNotEmpty() } else null
        }
    }

    fun toJson(value: Any): String = gson.toJson(value)
}
