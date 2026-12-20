package com.abhyasmitra.ai.domain.model

data class AppSettings(
    val baseUrl: String,
    val language: Language,
    val themeMode: ThemeMode,
    val summaryLength: SummaryLength,
    val clientId: String,
    val processingMode: ProcessingMode = ProcessingMode.ON_DEVICE,
    val onDeviceModelTier: OnDeviceModelTier = OnDeviceModelTier.BALANCED_1_5B,
) {
    companion object {
        val DEFAULT = AppSettings(
            baseUrl = "http://10.0.2.2:5000/",
            language = Language.ENGLISH,
            themeMode = ThemeMode.SYSTEM,
            summaryLength = SummaryLength.MEDIUM,
            clientId = "",
            processingMode = ProcessingMode.ON_DEVICE,
            onDeviceModelTier = OnDeviceModelTier.BALANCED_1_5B,
        )
    }
}
