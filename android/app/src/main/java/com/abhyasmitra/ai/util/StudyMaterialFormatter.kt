package com.abhyasmitra.ai.util

import com.abhyasmitra.ai.domain.model.QuestionItem
import com.abhyasmitra.ai.domain.model.StudyResult

/** Builds copy/share-friendly plain text from a generated result. */
object StudyMaterialFormatter {

    fun summary(result: StudyResult): String = buildString {
        appendLine("AbhyasMitra AI — Summary")
        appendLine(result.document.fileName)
        appendLine("Language: ${result.document.languageActual.displayName}")
        appendLine()
        appendLine(SummaryMarkdown.toPlainText(result.summary.text))
        if (result.summary.keyConcepts.isNotEmpty()) {
            appendLine()
            appendLine("Key concepts:")
            result.summary.keyConcepts.forEach { appendLine("• $it") }
        }
        appendLine()
        append("Generated with AbhyasMitra AI")
    }

    fun ttsText(result: StudyResult): String = buildString {
        append(SummaryMarkdown.toSpeechText(result.summary.text))
        if (result.summary.keyConcepts.isNotEmpty()) {
            append(". Important concepts: ")
            append(result.summary.keyConcepts.joinToString(", "))
        }
    }

    fun question(result: StudyResult, question: QuestionItem): String = buildString {
        appendLine(question.question)
        appendLine()
        if (question.answer.isNotBlank()) appendLine("Answer: ${question.answer}")
        appendLine()
        append("From ${result.document.fileName} · Generated with AbhyasMitra AI")
    }

    fun questions(result: StudyResult): String = buildString {
        appendLine("AbhyasMitra AI — Exam Questions")
        appendLine(result.document.fileName)
        appendLine("Language: ${result.document.languageActual.displayName}")
        appendLine()
        appendQuestions("Important Questions", result.questions.important)
        appendQuestions("2-Mark Questions", result.questions.twoMark)
        appendQuestions("5-Mark Questions", result.questions.fiveMark)
        append("Generated with AbhyasMitra AI")
    }

    private fun StringBuilder.appendQuestions(title: String, questions: List<QuestionItem>) {
        if (questions.isEmpty()) return
        appendLine(title.uppercase())
        questions.forEachIndexed { index, question ->
            appendLine("Q${index + 1}. ${question.question}")
            if (question.answer.isNotBlank()) appendLine("Answer: ${question.answer}")
            appendLine()
        }
    }

    fun revision(result: StudyResult): String = buildString {
        appendLine("AbhyasMitra AI — Revision Material")
        appendLine(result.document.fileName)
        appendLine("Language: ${result.document.languageActual.displayName}")
        appendLine()
        if (result.definitions.isNotEmpty()) {
            appendLine("IMPORTANT DEFINITIONS")
            result.definitions.forEach { appendLine("${it.term}: ${it.definition}") }
            appendLine()
        }
        if (result.keyPoints.isNotEmpty()) {
            appendLine("KEY POINTS")
            result.keyPoints.forEach { appendLine("• $it") }
            appendLine()
        }
        if (result.shortNotes.isNotEmpty()) {
            appendLine("SHORT NOTES")
            result.shortNotes.forEach { note ->
                appendLine(note.heading)
                note.points.forEach { appendLine("• $it") }
                appendLine()
            }
        }
        if (result.quickRevision.isNotEmpty()) {
            appendLine("QUICK REVISION")
            result.quickRevision.forEachIndexed { index, line -> appendLine("${index + 1}. $line") }
        }
        append("Generated with AbhyasMitra AI")
    }

    fun mcqResults(result: StudyResult, answers: IntArray): String = buildString {
        appendLine("AbhyasMitra AI — MCQ Results")
        appendLine(result.document.fileName)
        val correct = result.mcqs.indices.count { i ->
            answers.getOrNull(i) == result.mcqs[i].correctIndex
        }
        appendLine("Score: $correct / ${result.mcqs.size}")
        appendLine()
        result.mcqs.forEachIndexed { index, mcq ->
            val selected = answers.getOrNull(index) ?: -1
            appendLine("Q${index + 1}. ${mcq.question}")
            appendLine("Your answer: ${mcq.options.getOrNull(selected) ?: "Not answered"}")
            appendLine("Correct answer: ${mcq.answer}")
            if (mcq.explanation.isNotBlank()) appendLine("Explanation: ${mcq.explanation}")
            appendLine()
        }
        append("Generated with AbhyasMitra AI")
    }
}
