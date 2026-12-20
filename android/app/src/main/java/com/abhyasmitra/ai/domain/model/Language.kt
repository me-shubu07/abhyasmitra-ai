package com.abhyasmitra.ai.domain.model

import java.util.Locale

/**
 * Languages the study material can be generated in. The API code is the
 * single source of truth used by the Flask backend.
 */
enum class Language(val apiCode: String, val displayName: String, val nativeName: String) {
    ENGLISH("en", "English", "English"),
    HINDI("hi", "Hindi", "हिन्दी"),
    MARATHI("mr", "Marathi", "मराठी");

    val locale: Locale
        get() = when (this) {
            ENGLISH -> Locale("en", "IN")
            HINDI -> Locale("hi", "IN")
            MARATHI -> Locale("mr", "IN")
        }

    val ttsLanguageTag: String
        get() = when (this) {
            ENGLISH -> "en-IN"
            HINDI -> "hi-IN"
            MARATHI -> "mr-IN"
        }

    companion object {
        fun fromCode(code: String?): Language =
            entries.firstOrNull { it.apiCode.equals(code, ignoreCase = true) } ?: ENGLISH
    }
}

enum class ThemeMode {
    SYSTEM, LIGHT, DARK;

    companion object {
        fun fromName(name: String?): ThemeMode =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: SYSTEM
    }
}

enum class SummaryLength(val apiCode: String, val label: String, val hint: String) {
    SHORT("short", "Short", "Quick overview"),
    MEDIUM("medium", "Medium", "Balanced detail"),
    DETAILED("detailed", "Detailed", "Exam preparation");

    companion object {
        fun fromCode(code: String?): SummaryLength =
            entries.firstOrNull { it.apiCode.equals(code, ignoreCase = true) } ?: MEDIUM
    }
}
