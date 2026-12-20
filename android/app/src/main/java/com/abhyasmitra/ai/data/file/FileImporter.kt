package com.abhyasmitra.ai.data.file

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.abhyasmitra.ai.BuildConfig
import com.abhyasmitra.ai.domain.model.FileValidation
import com.abhyasmitra.ai.domain.model.UploadFile
import com.abhyasmitra.ai.domain.usecase.FileCheck
import com.abhyasmitra.ai.domain.usecase.FileValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Copies a SAF document into app-private cache. Copying gives us a reliable size,
 * a stable filename for Retrofit and works even if the provider revokes access.
 */
class FileImporter(
    private val context: Context,
    private val maxBytes: Long = BuildConfig.MAX_UPLOAD_MB * 1024L * 1024L,
) {
    suspend fun import(uri: Uri): FileValidation = withContext(Dispatchers.IO) {
        try {
            val (name, mime, size) = readMetadata(uri)
            val check = FileValidator.validate(
                displayName = name,
                mimeType = mime,
                sizeBytes = size,
                maxBytes = maxBytes,
            )
            when (check) {
                is FileCheck.Rejected -> FileValidation.Invalid(check.reason)
                is FileCheck.Accepted -> copyToCache(uri, check)
            }
        } catch (_: SecurityException) {
            FileValidation.Invalid("Access to this file was denied. Please pick it again.")
        } catch (io: IOException) {
            FileValidation.Invalid("Could not read the selected file: ${io.message ?: "unknown error"}")
        } catch (_: Throwable) {
            FileValidation.Invalid("Could not open the selected file. Please try another file.")
        }
    }

    private fun readMetadata(uri: Uri): Triple<String?, String?, Long?> {
        val resolver = context.contentResolver
        var name: String? = null
        var size: Long? = null
        resolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0) name = cursor.getString(nameIndex)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if ((sizeIndex >= 0) && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
            }
        }
        return Triple(name, resolver.getType(uri), size)
    }

    private fun copyToCache(uri: Uri, accepted: FileCheck.Accepted): FileValidation {
        val uploadDir = File(context.cacheDir, "uploads").apply { mkdirs() }
        cleanupOldUploads(uploadDir)
        val safeBase = accepted.displayName
            .substringBeforeLast('.', accepted.displayName)
            .replace(Regex("[^A-Za-z0-9._ -]"), "_")
            .take(80)
            .ifBlank { "document" }
        val target = File(uploadDir, "${UUID.randomUUID()}_$safeBase.${accepted.extension}")

        val input = context.contentResolver.openInputStream(uri)
            ?: return FileValidation.Invalid("Could not open the selected file.")
        var total = 0L
        try {
            input.use { source ->
                target.outputStream().use { sink ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = source.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > maxBytes) {
                            sink.close()
                            target.delete()
                            return FileValidation.Invalid(
                                "This file is larger than ${maxBytes / (1024 * 1024)} MB.",
                            )
                        }
                        sink.write(buffer, 0, read)
                    }
                }
            }
        } finally {
            if ((!target.exists()) || (target.length() == 0L)) target.delete()
        }

        if ((!target.exists()) || (target.length() == 0L)) {
            target.delete()
            return FileValidation.Invalid("The selected file appears to be empty.")
        }

        return FileValidation.Valid(
            UploadFile(
                file = target,
                originalName = accepted.displayName,
                mimeType = accepted.mimeType,
                sizeBytes = target.length(),
                extension = accepted.extension,
            ),
        )
    }

    private fun cleanupOldUploads(directory: File) {
        val cutoff = System.currentTimeMillis() - (24L * 60L * 60L * 1000L)
        runCatching {
            directory.listFiles()?.forEach { file ->
                if (file.isFile && (file.lastModified() < cutoff)) file.delete()
            }
        }
    }
}
