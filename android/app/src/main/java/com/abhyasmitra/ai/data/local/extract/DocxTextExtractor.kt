package com.abhyasmitra.ai.data.local.extract

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node

data class LocalExtractionResult(
    val text: String,
    val pagesProcessed: Int,
    val ocrUsed: Boolean,
    val charactersExtracted: Int,
    val warnings: List<String> = emptyList(),
)

class LocalExtractionException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Pure Kotlin/Java DOCX extractor that reads `word/document.xml` from the ZIP archive
 * without requiring Apache POI.
 */
object DocxTextExtractor {

    private const val DOCUMENT_XML_PATH = "word/document.xml"
    private const val MAX_DOCUMENT_XML_BYTES = 20 * 1024 * 1024 // 20 MB guard against zip bombs

    fun extract(file: File): LocalExtractionResult {
        if (!file.isFile) {
            throw LocalExtractionException("The selected DOCX file could not be found.")
        }
        return file.inputStream().use { extractFromStream(it) }
    }

    fun extractFromStream(input: InputStream): LocalExtractionResult {
        var xmlBytes: ByteArray? = null
        try {
            ZipInputStream(input).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.equals(DOCUMENT_XML_PATH, ignoreCase = true)) {
                        xmlBytes = readBounded(zip, MAX_DOCUMENT_XML_BYTES)
                        break
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        } catch (ex: LocalExtractionException) {
            throw ex
        } catch (ex: Throwable) {
            throw LocalExtractionException("Could not open this DOCX file. Make sure it is a valid .docx archive.", ex)
        }

        val bytes = xmlBytes
            ?: throw LocalExtractionException("This DOCX file has no readable document body ($DOCUMENT_XML_PATH).")

        val extracted = parseDocumentXml(bytes)
        val trimmed = extracted.trim()
        return LocalExtractionResult(
            text = trimmed,
            pagesProcessed = 1,
            ocrUsed = false,
            charactersExtracted = trimmed.length,
        )
    }

    internal fun parseDocumentXml(xmlBytes: ByteArray): String {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(xmlBytes))
        val out = StringBuilder()
        appendNodeText(doc.documentElement, out)
        return out.toString()
    }

    private fun appendNodeText(node: Node, out: StringBuilder) {
        if (node.nodeType == Node.ELEMENT_NODE) {
            val el = node as Element
            val local = el.localName ?: el.nodeName.substringAfter(':')
            when (local) {
                "t" -> {
                    out.append(el.textContent.orEmpty())
                    return
                }
                "tab" -> {
                    out.append('\t')
                    return
                }
                "br", "cr" -> {
                    out.append('\n')
                    return
                }
                "p" -> {
                    val children = el.childNodes
                    for (i in 0 until children.length) {
                        appendNodeText(children.item(i), out)
                    }
                    if (out.isNotEmpty() && out.last() != '\n') {
                        out.append('\n')
                    }
                    return
                }
                "tc" -> {
                    val children = el.childNodes
                    for (i in 0 until children.length) {
                        appendNodeText(children.item(i), out)
                    }
                    if (out.isNotEmpty() && out.last() != '\n' && out.last() != '\t') {
                        out.append(" | ")
                    }
                    return
                }
                "tr" -> {
                    val children = el.childNodes
                    for (i in 0 until children.length) {
                        appendNodeText(children.item(i), out)
                    }
                    if (out.isNotEmpty() && out.last() != '\n') {
                        out.append('\n')
                    }
                    return
                }
            }
        }
        val children = node.childNodes
        for (i in 0 until children.length) {
            appendNodeText(children.item(i), out)
        }
    }

    private fun readBounded(stream: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) {
                throw LocalExtractionException("This DOCX document XML exceeds the $maxBytes-byte safety limit.")
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}
