package com.abhyasmitra.ai.data.local.extract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocxTextExtractorTest {

    @Test
    fun `extracts paragraphs and tables from docx zip stream`() {
        val documentXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p>
                  <w:r><w:t>Operating Systems Notes</w:t></w:r>
                </w:p>
                <w:p>
                  <w:r><w:t>CPU scheduling allocates processor time.</w:t></w:r>
                </w:p>
                <w:tbl>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>FCFS</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>Non-preemptive</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>
              </w:body>
            </w:document>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            zip.putNextEntry(ZipEntry("word/document.xml"))
            zip.write(documentXml)
            zip.closeEntry()
        }

        val result = DocxTextExtractor.extractFromStream(ByteArrayInputStream(baos.toByteArray()))
        assertTrue(result.text.contains("Operating Systems Notes"))
        assertTrue(result.text.contains("CPU scheduling allocates processor time."))
        assertTrue(result.text.contains("FCFS"))
        assertTrue(result.text.contains("Non-preemptive"))
        assertEquals(false, result.ocrUsed)
    }

    @Test(expected = LocalExtractionException::class)
    fun `throws LocalExtractionException when document xml is missing`() {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            zip.putNextEntry(ZipEntry("readme.txt"))
            zip.write("not a docx".toByteArray())
            zip.closeEntry()
        }
        DocxTextExtractor.extractFromStream(ByteArrayInputStream(baos.toByteArray()))
    }
}
