package com.abhyasmitra.ai.data.remote.dto

import com.abhyasmitra.ai.domain.model.JobStatus
import com.abhyasmitra.ai.domain.model.Language
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DtoMapperTest {

    private val gson = Gson()

    private val sampleResultJson = """
        {
          "job_id": "job-123",
          "status": "completed",
          "document": {
            "id": "doc-1",
            "filename": "biology.pdf",
            "file_type": "pdf",
            "size_bytes": 4096,
            "pages_processed": 3,
            "characters_extracted": 9000,
            "ocr_used": true,
            "language_requested": "hi",
            "language_actual": "en",
            "translation_status": "failed",
            "warnings": ["Translation unavailable"]
          },
          "summary": {"text": "Short summary", "key_concepts": ["Cell", "Nucleus"]},
          "questions": {
            "important": [{"id": "q1", "question": "What is a cell?", "answer": "Unit of life", "marks": 2, "source": "text"}],
            "two_mark": [],
            "five_mark": [{"id": "q2", "question": "Explain mitosis.", "answer": "Cell division", "marks": 5, "source": "text"}]
          },
          "mcqs": [{"id": "m1", "question": "Powerhouse?", "options": ["Nucleus", "Mitochondria"], "correct_index": 1, "answer": "Mitochondria", "explanation": "It makes ATP."}],
          "definitions": [{"term": "Cell", "definition": "Basic unit"}],
          "key_points": ["Point A", "Point B"],
          "short_notes": [{"heading": "Mitosis", "points": ["Prophase", "Metaphase"]}],
          "quick_revision": ["Revise organelles"],
          "language": "hi",
          "warnings": ["Model fell back"],
          "created_at": "2026-01-10T10:00:00Z",
          "completed_at": "2026-01-10T10:02:30Z"
        }
    """.trimIndent()

    @Test
    fun `parses snake case fields and maps to domain`() {
        val dto = gson.fromJson(sampleResultJson, ResultDto::class.java)
        val result = dto.toDomain()

        assertEquals("job-123", result.jobId)
        assertEquals("biology.pdf", result.document.fileName)
        assertEquals(3, result.document.pagesProcessed)
        assertTrue(result.document.ocrUsed)
        assertEquals(Language.HINDI, result.document.languageRequested)
        assertEquals(Language.ENGLISH, result.document.languageActual)
        assertTrue(result.document.translationFallback)
        assertEquals(listOf("Cell", "Nucleus"), result.summary.keyConcepts)
        assertEquals(1, result.questions.important.size)
        assertEquals(5, result.questions.fiveMark.first().marks)
        assertEquals(1, result.mcqs.first().correctIndex)
        assertEquals("Mitochondria", result.mcqs.first().answer)
        assertEquals(2, result.shortNotes.first().points.size)
        assertEquals(listOf("Point A", "Point B"), result.keyPoints)
        assertEquals(listOf("Translation unavailable", "Model fell back"), result.document.warnings)
    }

    @Test
    fun `maps job status casing defensively`() {
        val dto = gson.fromJson(
            """{"job_id":"j1","status":"PROCESSING","progress":140,"current_stage":"summarizing"}""",
            JobStatusDto::class.java,
        )
        val progress = dto.toDomain()
        assertEquals(JobStatus.PROCESSING, progress.status)
        assertEquals(100, progress.progress)
        assertEquals("summarizing", progress.currentStage)
    }

    @Test
    fun `maps health response`() {
        val dto = gson.fromJson(
            """
            {
              "status": "ok",
              "version": "1.0.0",
              "storage_mode": "local",
              "firebase_configured": false,
              "models": {"summarization_model": "bart", "question_model": "t5", "summarization_loaded": true, "question_model_loaded": false, "transformers_available": true},
              "ocr": {"available": true, "languages": ["eng"], "message": null},
              "translation": {"provider": "deep-translator", "enabled": true, "message": null},
              "active_jobs": 2,
              "warnings": ["T5 not loaded yet"]
            }
            """.trimIndent(),
            HealthDto::class.java,
        )
        val health = dto.toDomain()
        assertTrue(health.isHealthy)
        assertTrue(health.modelsLoaded)
        assertTrue(health.ocrAvailable)
        assertTrue(health.translationConfigured)
        assertEquals(2, health.activeJobs)
        assertEquals("bart", health.summarizationModel)
    }

    @Test
    fun `parses ISO timestamps and ignores invalid ones`() {
        assertEquals(1768039200000L, parseIsoMillis("2026-01-10T10:00:00Z"))
        assertEquals(1768039200000L, parseIsoMillis("2026-01-10T15:30:00+05:30"))
        assertNull(parseIsoMillis("not-a-date"))
        assertNull(parseIsoMillis(null))
    }

    @Test
    fun `study document history entry gets sensible defaults`() {
        val dto = gson.fromJson(
            """{"job_id":"j9","status":"queued","document_name":"maths.docx","language":"mr"}""",
            JobStatusDto::class.java,
        )
        val doc = dto.toStudyDocument()
        assertEquals("maths.docx", doc.fileName)
        assertEquals("docx", doc.fileType)
        assertEquals(Language.MARATHI, doc.languageRequested)
        assertFalse(doc.hasResult)
    }
}
