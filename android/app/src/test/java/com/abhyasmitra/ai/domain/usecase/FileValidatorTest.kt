package com.abhyasmitra.ai.domain.usecase

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FileValidatorTest {

    private val maxBytes = 25L * 1024 * 1024

    @Test
    fun `accepts a normal PDF`() {
        val result = FileValidator.validate(
            displayName = "chapter-3.pdf",
            mimeType = "application/pdf",
            sizeBytes = 1024L,
            maxBytes = maxBytes,
        )
        assertTrue(result is FileCheck.Accepted)
        val accepted = result as FileCheck.Accepted
        assertEquals("pdf", accepted.extension)
        assertEquals("application/pdf", accepted.mimeType)
    }

    @Test
    fun `accepts DOCX with the long mime type`() {
        val result = FileValidator.validate(
            displayName = "notes.docx",
            mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            sizeBytes = 2048L,
            maxBytes = maxBytes,
        )
        assertTrue(result is FileCheck.Accepted)
        assertEquals("docx", (result as FileCheck.Accepted).extension)
    }

    @Test
    fun `infers extension when the provider gives no file name`() {
        val result = FileValidator.validate(
            displayName = null,
            mimeType = "image/jpeg",
            sizeBytes = 512L,
            maxBytes = maxBytes,
        )
        assertTrue(result is FileCheck.Accepted)
        val accepted = result as FileCheck.Accepted
        assertEquals("jpg", accepted.extension)
        assertEquals("document.jpg", accepted.displayName)
    }

    @Test
    fun `rejects unsupported extension`() {
        val result = FileValidator.validate(
            displayName = "notes.txt",
            mimeType = "text/plain",
            sizeBytes = 10L,
            maxBytes = maxBytes,
        )
        assertTrue(result is FileCheck.Rejected)
    }

    @Test
    fun `rejects mismatched name and mime type`() {
        val result = FileValidator.validate(
            displayName = "photo.png",
            mimeType = "application/pdf",
            sizeBytes = 10L,
            maxBytes = maxBytes,
        )
        assertTrue(result is FileCheck.Rejected)
    }

    @Test
    fun `rejects empty files`() {
        val result = FileValidator.validate(
            displayName = "empty.pdf",
            mimeType = "application/pdf",
            sizeBytes = 0L,
            maxBytes = maxBytes,
        )
        assertTrue(result is FileCheck.Rejected)
        assertTrue((result as FileCheck.Rejected).reason.contains("empty"))
    }

    @Test
    fun `rejects files larger than the limit`() {
        val result = FileValidator.validate(
            displayName = "big.pdf",
            mimeType = "application/pdf",
            sizeBytes = maxBytes + 1,
            maxBytes = maxBytes,
        )
        assertTrue(result is FileCheck.Rejected)
        assertTrue((result as FileCheck.Rejected).reason.contains("25 MB"))
    }

    @Test
    fun `rejects blank name with unknown mime type`() {
        val result = FileValidator.validate(
            displayName = " ",
            mimeType = null,
            sizeBytes = 10L,
            maxBytes = maxBytes,
        )
        assertTrue(result is FileCheck.Rejected)
    }
}
