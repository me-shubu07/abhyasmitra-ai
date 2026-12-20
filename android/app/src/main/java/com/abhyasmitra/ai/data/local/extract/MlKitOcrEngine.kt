package com.abhyasmitra.ai.data.local.extract

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.abhyasmitra.ai.domain.model.Language
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.tasks.await
import java.io.File

/**
 * Offline OCR backed by bundled Google ML Kit Latin and Devanagari text recognizers.
 */
class MlKitOcrEngine(private val context: Context) {

    private val latinRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val devanagariRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
    }

    suspend fun recognizeImageFile(file: File, preferredLanguage: Language): LocalExtractionResult {
        if (!file.isFile) {
            throw LocalExtractionException("The selected image file could not be found.")
        }
        val inputImage = try {
            InputImage.fromFilePath(context, Uri.fromFile(file))
        } catch (ex: Throwable) {
            throw LocalExtractionException("Could not decode image for OCR: ${ex.message ?: "unknown error"}", ex)
        }
        val text = recognizeInputImage(inputImage, preferredLanguage)
        return LocalExtractionResult(
            text = text,
            pagesProcessed = 1,
            ocrUsed = true,
            charactersExtracted = text.length,
        )
    }

    suspend fun recognizeBitmap(bitmap: Bitmap, preferredLanguage: Language): String {
        val inputImage = InputImage.fromBitmap(bitmap, 0)
        return recognizeInputImage(inputImage, preferredLanguage)
    }

    private suspend fun recognizeInputImage(
        image: InputImage,
        preferredLanguage: Language,
    ): String {
        val primary = when (preferredLanguage) {
            Language.HINDI, Language.MARATHI -> devanagariRecognizer
            Language.ENGLISH -> latinRecognizer
        }
        val primaryText = primary.process(image).await().text.trim()
        if (primaryText.length >= 20 || preferredLanguage != Language.ENGLISH) {
            return primaryText
        }
        // If English was selected but the scan contains Devanagari script, try Devanagari OCR too.
        val fallbackText = devanagariRecognizer.process(image).await().text.trim()
        return if (fallbackText.length > primaryText.length) fallbackText else primaryText
    }
}
