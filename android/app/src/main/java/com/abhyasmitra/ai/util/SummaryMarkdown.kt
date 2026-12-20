package com.abhyasmitra.ai.util

/** A small, dependency-free parser for the summary format returned by the backend. */
sealed interface SummaryBlock {
    val text: String

    data class Heading(override val text: String) : SummaryBlock
    data class Paragraph(override val text: String) : SummaryBlock
    data class Bullet(override val text: String) : SummaryBlock
    data class Numbered(val number: String, override val text: String) : SummaryBlock
}

object SummaryMarkdown {

    private val headingRegex = Regex("^#{1,6}\\s+(.+)$")
    private val boldHeadingRegex = Regex("^\\*\\*(\\d+\\.\\s+.+?)\\*\\*$")
    private val bulletRegex = Regex("^[-*•]\\s+(.+)$")
    private val numberedRegex = Regex("^(\\d+)[.)]\\s+(.+)$")
    private val inlineBoldRegex = Regex("\\*\\*(.+?)\\*\\*")
    private val inlineBoldUnderscoreRegex = Regex("__(.+?)__")

    fun parse(markdown: String): List<SummaryBlock> {
        val blocks = mutableListOf<SummaryBlock>()
        val paragraph = StringBuilder()

        fun flushParagraph() {
            val text = paragraph.toString().trim()
            if (text.isNotEmpty()) blocks += SummaryBlock.Paragraph(text)
            paragraph.clear()
        }

        markdown.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) {
                flushParagraph()
                return@forEach
            }

            boldHeadingRegex.matchEntire(line)?.let { match ->
                flushParagraph()
                blocks += SummaryBlock.Heading(match.groupValues[1].trim())
                return@forEach
            }

            headingRegex.matchEntire(line)?.let { match ->
                flushParagraph()
                blocks += SummaryBlock.Heading(match.groupValues[1].trim().trim('*').trim())
                return@forEach
            }

            bulletRegex.matchEntire(line)?.let { match ->
                flushParagraph()
                blocks += SummaryBlock.Bullet(match.groupValues[1].trim())
                return@forEach
            }

            numberedRegex.matchEntire(line)?.let { match ->
                flushParagraph()
                blocks += SummaryBlock.Numbered(
                    number = match.groupValues[1],
                    text = match.groupValues[2].trim(),
                )
                return@forEach
            }

            if (paragraph.isNotEmpty()) paragraph.append(' ')
            paragraph.append(line)
        }
        flushParagraph()
        return blocks
    }

    /** Remove inline Markdown markers for copy, TTS and the exported PDF. */
    fun plain(text: String): String = text
        .replace(inlineBoldRegex, "$1")
        .replace(inlineBoldUnderscoreRegex, "$1")
        .replace("`", "")
        .trim()

    fun toPlainText(markdown: String): String = buildString {
        parse(markdown).forEachIndexed { index, block ->
            if (index > 0 && block is SummaryBlock.Heading) appendLine()
            when (block) {
                is SummaryBlock.Heading -> appendLine(plain(block.text))
                is SummaryBlock.Paragraph -> appendLine(plain(block.text))
                is SummaryBlock.Bullet -> appendLine("• ${plain(block.text)}")
                is SummaryBlock.Numbered -> appendLine("${block.number}. ${plain(block.text)}")
            }
        }
    }.trim()

    fun toSpeechText(markdown: String): String {
        val parts = parse(markdown)
            .map { plain(it.text) }
            .filter { it.isNotBlank() }
        return parts.joinToString(". ")
            .replace(Regex("\\.\\s*\\."), ".")
            .trim()
    }
}
