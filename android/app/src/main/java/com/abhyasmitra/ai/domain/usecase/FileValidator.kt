package com.abhyasmitra.ai.domain.usecase

import java.util.Locale

sealed interface FileCheck {
    data class Accepted(
        val displayName: String,
        val extension: String,
        val mimeType: String,
        val declaredSize: Long,
    ) : FileCheck

    data class Rejected(val reason: String) : FileCheck
}

/**
 * Pure validation logic for picked study material so it can be unit-tested
 * without Android framework classes.
 */
object FileValidator {

    val ALLOWED_EXTENSIONS = setOf("pdf", "docx", "jpg", "jpeg", "png")

    private val extensionMimeTypes = mapOf(
        "pdf" to "application/pdf",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "png" to "image/png",
    )

    private val mimeExtensions = mapOf(
        "application/pdf" to "pdf",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "docx",
        "image/jpeg" to "jpg",
        "image/jpg" to "jpg",
        "image/png" to "png",
    )

    fun validate(
        displayName: String?,
        mimeType: String?,
        sizeBytes: Long?,
        maxBytes: Long,
    ): FileCheck {
        val rawName = displayName?.trim().orEmpty()
        if (rawName.isBlank() && mimeType.isNullOrBlank()) {
            return FileCheck.Rejected("The selected file does not have a readable name or type.")
        }

        var extension = rawName.substringAfterLast('.', "").lowercase(Locale.US)
        val normalizedMime = mimeType?.lowercase(Locale.US)?.substringBefore(';')?.trim()

        if (extension !in ALLOWED_EXTENSIONS) {
            val inferred = normalizedMime?.let { mimeExtensions[it] }
                ?: return FileCheck.Rejected(
                    "Unsupported file type. Please choose a PDF, DOCX, JPG, JPEG or PNG file."
                )
            extension = inferred
        } else if (normalizedMime != null && normalizedMime in extensionMimeTypes.values) {
            // An explicit supported MIME type should agree with the extension.
            val expectedForMime = mimeExtensions[normalizedMime]
            if (expectedForMime != null && expectedForMime != extension &&
                !(expectedForMime == "jpg" && extension == "jpeg")
            ) {
                return FileCheck.Rejected(
                    "This file's name and type do not match. Please pick the original document again."
                )
            }
        }

        val declared = sizeBytes ?: -1L
        if (declared == 0L) {
            return FileCheck.Rejected("The selected file is empty.")
        }
        if (declared > maxBytes) {
            return FileCheck.Rejected(
                "This file is too large. The limit is ${maxBytes / (1024 * 1024)} MB."
            )
        }

        val baseName = rawName.ifBlank { "document.$extension" }
        val safeName = if (baseName.length > 180) {
            baseName.take(170) + "." + extension
        } else {
            baseName
        }

        return FileCheck.Accepted(
            displayName = safeName,
            extension = extension,
            mimeType = extensionMimeTypes.getValue(extension),
            declaredSize = declared,
        )
    }
}
