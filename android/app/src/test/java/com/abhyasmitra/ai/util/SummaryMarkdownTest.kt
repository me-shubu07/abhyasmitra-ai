package com.abhyasmitra.ai.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SummaryMarkdownTest {

    private val markdown = """
        ## 1. Photosynthesis
        Intro line about the topic.

        ## 2. Key Points
        1. **Sunlight:** source of energy.
        2. **Water:** raw material.

        ## 3. Important Definitions
        - **Photosynthesis:** process of making food.

        ## 4. Important Terms
        - **Chlorophyll** – green pigment

        ## 5. Quick Revision
        - Plants need sunlight.
    """.trimIndent()

    @Test
    fun `parses headings paragraphs numbered and bullet points`() {
        val blocks = SummaryMarkdown.parse(markdown)

        assertEquals(5, blocks.filterIsInstance<SummaryBlock.Heading>().size)
        assertEquals(1, blocks.filterIsInstance<SummaryBlock.Paragraph>().size)
        assertEquals(2, blocks.filterIsInstance<SummaryBlock.Numbered>().size)
        assertEquals(3, blocks.filterIsInstance<SummaryBlock.Bullet>().size)

        val firstNumbered = blocks.filterIsInstance<SummaryBlock.Numbered>().first()
        assertEquals("1", firstNumbered.number)
        assertTrue(firstNumbered.text.startsWith("**Sunlight:**"))
    }

    @Test
    fun `plain removes inline bold markers`() {
        assertEquals(
            "Sunlight: source of energy.",
            SummaryMarkdown.plain("**Sunlight:** source of energy."),
        )
    }

    @Test
    fun `plain text keeps section headings and list markers on separate lines`() {
        val plain = SummaryMarkdown.toPlainText(markdown)

        assertTrue(plain.contains("1. Photosynthesis"))
        assertTrue(plain.contains("\n\n2. Key Points"))
        assertTrue(plain.contains("1. Sunlight: source of energy."))
        assertTrue(plain.contains("• Photosynthesis: process of making food."))
        assertFalse(plain.contains("#"))
        assertFalse(plain.contains("**"))
    }

    @Test
    fun `speech text has no markdown markers`() {
        val speech = SummaryMarkdown.toSpeechText(markdown)

        assertTrue(speech.contains("1. Photosynthesis"))
        assertTrue(speech.contains("Sunlight: source of energy."))
        assertFalse(speech.contains("#"))
        assertFalse(speech.contains("**"))
        assertFalse(speech.contains("•"))
    }

    @Test
    fun `plain paragraph is not split into fake bullets`() {
        val blocks = SummaryMarkdown.parse(
            "Photosynthesis is a long paragraph written as one continuous line."
        )
        assertEquals(1, blocks.size)
        assertTrue(blocks.single() is SummaryBlock.Paragraph)
    }
}
