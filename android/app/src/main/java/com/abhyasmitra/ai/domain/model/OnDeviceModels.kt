package com.abhyasmitra.ai.domain.model

/**
 * Catalog of supported quantized on-device language models in LiteRT-LM (.litertlm) format.
 * Sizes and memory floors reflect quantized runtime footprints on Android arm64-v8a devices.
 */
enum class OnDeviceModelTier(
    val id: String,
    val displayName: String,
    val fileName: String,
    val downloadUrl: String,
    val approximateSizeMb: Long,
    val minimumDeviceRamMb: Long,
    val recommendedDeviceRamMb: Long,
    val storageBufferMb: Long,
    val description: String,
) {
    BALANCED_1_5B(
        id = "qwen2_5_1_5b_q8",
        displayName = "Qwen 2.5 1.5B Instruct (Q8)",
        fileName = "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm",
        downloadUrl = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm",
        approximateSizeMb = 1600L,
        minimumDeviceRamMb = 5500L,
        recommendedDeviceRamMb = 6000L,
        storageBufferMb = 500L,
        description = "Best offline study-pack quality; recommended for 6 GB+ RAM phones.",
    ),
    COMPACT_0_6B(
        id = "qwen3_0_6b_int4",
        displayName = "Qwen 3 0.6B (Compact)",
        fileName = "Qwen3-0.6B.litertlm",
        downloadUrl = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B.litertlm",
        approximateSizeMb = 614L,
        minimumDeviceRamMb = 3500L,
        recommendedDeviceRamMb = 4000L,
        storageBufferMb = 400L,
        description = "Smaller footprint for 4 GB RAM devices or limited storage.",
    );

    val requiredFreeStorageBytes: Long
        get() = (approximateSizeMb + storageBufferMb) * 1024L * 1024L

    companion object {
        fun fromId(id: String?): OnDeviceModelTier =
            entries.firstOrNull { it.id == id } ?: BALANCED_1_5B
    }
}

enum class ProcessingMode(val label: String, val hint: String) {
    ON_DEVICE("On-Device (Offline)", "Process PDFs, DOCX and images locally without internet"),
    AUTO("Auto (On-Device + Cloud)", "Prefer on-device AI; offer Cloud Gemini if needed"),
    CLOUD_BACKEND("Cloud Gemini (Backend)", "Use optional Flask + Gemini server over network");

    companion object {
        fun fromName(name: String?): ProcessingMode =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: ON_DEVICE
    }
}

data class DeviceCapabilities(
    val totalRamMb: Long,
    val availableRamMb: Long,
    val freeStorageMb: Long,
    val supportedAbis: List<String>,
    val isArm64: Boolean,
    val isEmulator: Boolean,
)

data class ModelCompatibility(
    val tier: OnDeviceModelTier,
    val supported: Boolean,
    val hasEnoughRam: Boolean,
    val hasEnoughStorage: Boolean,
    val reason: String?,
)

data class DeviceCapabilityReport(
    val capabilities: DeviceCapabilities,
    val recommendedTier: OnDeviceModelTier?,
    val tierEvaluations: Map<OnDeviceModelTier, ModelCompatibility>,
    val summaryMessage: String,
)
