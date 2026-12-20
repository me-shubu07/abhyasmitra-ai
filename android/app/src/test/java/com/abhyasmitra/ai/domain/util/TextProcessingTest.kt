package com.abhyasmitra.ai.domain.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextProcessingTest {

    @Test
    fun `cleanText normalizes whitespace and blank lines`() {
        val raw = "Hello\t\tWorld\r\n\r\n\r\n   Second   Line  \u0007"
        val cleaned = TextProcessing.cleanText(raw)
        assertEquals("Hello World\n\nSecond Line", cleaned)
    }

    @Test
    fun `splitSentences handles English and Devanagari danda`() {
        val text = "Photosynthesis converts light energy. प्रकाश संश्लेषण महत्वपूर्ण है। It produces glucose!"
        val sentences = TextProcessing.splitSentences(text)
        assertEquals(3, sentences.size)
        assertEquals("Photosynthesis converts light energy.", sentences[0])
        assertEquals("प्रकाश संश्लेषण महत्वपूर्ण है।", sentences[1])
        assertEquals("It produces glucose!", sentences[2])
    }

    @Test
    fun `chunkText keeps chunks under maxChars on sentence boundaries`() {
        val text = (1..12).joinToString(" ") { "Sentence number $it explains an important physics concept." }
        val chunks = TextProcessing.chunkText(text, maxChars = 140)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 140 })
    }

    @Test
    fun `devanagariRatio detects Hindi script proportion`() {
        val dev = TextProcessing.devanagariRatio("यह एक परीक्षण दस्तावेज़ है")
        val eng = TextProcessing.devanagariRatio("This is an English document")
        assertTrue(dev > 0.5)
        assertEquals(0.0, eng, 0.0001)
    }
}
