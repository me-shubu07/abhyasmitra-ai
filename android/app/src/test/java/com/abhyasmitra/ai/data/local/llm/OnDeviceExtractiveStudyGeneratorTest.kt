package com.abhyasmitra.ai.data.local.llm

import com.abhyasmitra.ai.data.local.extract.LocalExtractionResult
import com.abhyasmitra.ai.domain.model.Language
import com.abhyasmitra.ai.domain.model.SummaryLength
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OnDeviceExtractiveStudyGeneratorTest {

    private val sampleBiologyText = """
        Photosynthesis is the biochemical process by which green plants convert sunlight into chemical energy.
        Chlorophyll is a green pigment located inside chloroplasts that absorbs light energy for photosynthesis.
        Carbon dioxide enters plant leaves through microscopic pores known as stomata during daylight hours.
        Water is absorbed by root hairs from the soil and transported upward through specialized xylem vessels.
        Cellular respiration is the metabolic process in which mitochondria break down glucose to release adenosine triphosphate.
        Stomata also regulate transpiration so plants balance gas exchange and water conservation in warm climates.
        Glucose produced during the Calvin cycle serves as the primary energy source and structural building block for cellulose.
    """.trimIndent()

    @Test
    fun `generates complete grounded study pack offline for English text`() = runTest {
        val extraction = LocalExtractionResult(
            text = sampleBiologyText,
            pagesProcessed = 2,
            ocrUsed = false,
            charactersExtracted = sampleBiologyText.length,
        )

        val result = OnDeviceExtractiveStudyGenerator.generateStudyPack(
            jobId = "local_test_1",
            fileName = "biology.pdf",
            fileType = "pdf",
            sizeBytes = 4096L,
            extraction = extraction,
            language = Language.ENGLISH,
            summaryLength = SummaryLength.MEDIUM,
            generateQuestions = true,
            generateMcqs = true,
        )

        assertEquals("local_test_1", result.jobId)
        assertEquals(Language.ENGLISH, result.document.languageActual)
        assertTrue(result.summary.text.contains("## Overview"))
        assertTrue(result.summary.keyConcepts.isNotEmpty())
        assertTrue(result.questions.totalCount > 0)
        assertTrue(result.mcqs.isNotEmpty())
        result.mcqs.forEach { mcq ->
            assertEquals(4, mcq.options.size)
            assertTrue(mcq.correctIndex in 0..3)
            assertEquals(mcq.options[mcq.correctIndex], mcq.answer)
        }
        assertTrue(result.definitions.isNotEmpty())
        assertTrue(result.keyPoints.isNotEmpty())
        assertTrue(result.shortNotes.isNotEmpty())
        assertTrue(result.quickRevision.isNotEmpty())
    }

    @Test
    fun `respects disabled question and mcq toggles`() = runTest {
        val extraction = LocalExtractionResult(
            text = sampleBiologyText,
            pagesProcessed = 1,
            ocrUsed = false,
            charactersExtracted = sampleBiologyText.length,
        )

        val result = OnDeviceExtractiveStudyGenerator.generateStudyPack(
            jobId = "local_test_2",
            fileName = "notes.docx",
            fileType = "docx",
            sizeBytes = 2048L,
            extraction = extraction,
            language = Language.ENGLISH,
            summaryLength = SummaryLength.SHORT,
            generateQuestions = false,
            generateMcqs = false,
        )

        assertEquals(0, result.questions.totalCount)
        assertTrue(result.mcqs.isEmpty())
        assertTrue(result.summary.text.isNotBlank())
    }

    @Test
    fun `marks translation fallback when Hindi requested on English text without LLM`() = runTest {
        val extraction = LocalExtractionResult(
            text = sampleBiologyText,
            pagesProcessed = 1,
            ocrUsed = false,
            charactersExtracted = sampleBiologyText.length,
        )

        val result = OnDeviceExtractiveStudyGenerator.generateStudyPack(
            jobId = "local_test_3",
            fileName = "notes.pdf",
            fileType = "pdf",
            sizeBytes = 1024L,
            extraction = extraction,
            language = Language.HINDI,
            summaryLength = SummaryLength.MEDIUM,
            generateQuestions = true,
            generateMcqs = true,
        )

        assertEquals(Language.ENGLISH, result.document.languageActual)
        assertEquals("failed", result.document.translationStatus)
        assertTrue(result.document.translationFallback)
        assertTrue(result.document.warnings.any { it.contains("Hindi", ignoreCase = true) })
    }

    @Test
    fun `processes Devanagari text directly when Hindi is requested`() = runTest {
        val hindiText = """
            प्रकाश संश्लेषण वह प्रक्रिया है जिसके द्वारा हरे पौधे सूर्य के प्रकाश की उपस्थिति में अपना भोजन तैयार करते हैं।
            क्लोरोफिल पत्तियों के हरितलवक में पाया जाने वाला हरा वर्णक है जो सौर ऊर्जा को अवशोषित करता है।
            कार्बन डाइऑक्साइड पत्तियों में मौजूद सूक्ष्म रंध्रों के माध्यम से अंदर प्रवेश करती है।
            जड़ों द्वारा अवशोषित जल जाइलम ऊतक की सहायता से पत्तियों तक पहुँचाया जाता है।
            कोशिकीय श्वसन में माइटोकॉन्ड्रिया ग्लूकोज का विघटन करके ऊर्जा मुक्त करते हैं।
        """.trimIndent()
        val extraction = LocalExtractionResult(
            text = hindiText,
            pagesProcessed = 1,
            ocrUsed = true,
            charactersExtracted = hindiText.length,
        )

        val result = OnDeviceExtractiveStudyGenerator.generateStudyPack(
            jobId = "local_test_4",
            fileName = "vigyan.png",
            fileType = "png",
            sizeBytes = 5000L,
            extraction = extraction,
            language = Language.HINDI,
            summaryLength = SummaryLength.MEDIUM,
            generateQuestions = true,
            generateMcqs = true,
        )

        assertEquals(Language.HINDI, result.document.languageActual)
        assertTrue(result.summary.text.isNotBlank())
        assertTrue(result.keyPoints.isNotEmpty())
    }
}
