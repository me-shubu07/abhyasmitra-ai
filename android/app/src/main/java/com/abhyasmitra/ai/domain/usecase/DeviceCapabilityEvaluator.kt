package com.abhyasmitra.ai.domain.usecase

import com.abhyasmitra.ai.domain.model.DeviceCapabilities
import com.abhyasmitra.ai.domain.model.DeviceCapabilityReport
import com.abhyasmitra.ai.domain.model.ModelCompatibility
import com.abhyasmitra.ai.domain.model.OnDeviceModelTier

/**
 * Pure capability evaluator so device RAM, ABI, and storage guardrails can be unit-tested
 * without Android framework classes.
 */
object DeviceCapabilityEvaluator {

    fun evaluate(
        capabilities: DeviceCapabilities,
        downloadedTiers: Set<OnDeviceModelTier> = emptySet(),
    ): DeviceCapabilityReport {
        val evaluations = OnDeviceModelTier.entries.associateWith { tier ->
            evaluateTier(capabilities, tier, alreadyDownloaded = tier in downloadedTiers)
        }

        val recommended = when {
            evaluations[OnDeviceModelTier.BALANCED_1_5B]?.supported == true -> OnDeviceModelTier.BALANCED_1_5B
            evaluations[OnDeviceModelTier.COMPACT_0_6B]?.supported == true -> OnDeviceModelTier.COMPACT_0_6B
            else -> null
        }

        val summary = buildString {
            append("${capabilities.totalRamMb / 1024.0}".take(4))
            append(" GB RAM · ${capabilities.freeStorageMb} MB free")
            if (!capabilities.isArm64) {
                append(" · Non-ARM64 ABI (${capabilities.supportedAbis.firstOrNull() ?: "unknown"})")
            } else if (recommended != null) {
                append(" · Recommended: ${recommended.displayName}")
            } else {
                append(" · Insufficient RAM or storage for on-device LLM; use Cloud Gemini fallback")
            }
        }

        return DeviceCapabilityReport(
            capabilities = capabilities,
            recommendedTier = recommended,
            tierEvaluations = evaluations,
            summaryMessage = summary,
        )
    }

    fun evaluateTier(
        capabilities: DeviceCapabilities,
        tier: OnDeviceModelTier,
        alreadyDownloaded: Boolean = false,
    ): ModelCompatibility {
        val hasEnoughRam = capabilities.totalRamMb >= tier.minimumDeviceRamMb
        val requiredMb = if (alreadyDownloaded) {
            tier.storageBufferMb
        } else {
            tier.approximateSizeMb + tier.storageBufferMb
        }
        val hasEnoughStorage = capabilities.freeStorageMb >= requiredMb

        val reason = when {
            !capabilities.isArm64 ->
                "On-device LiteRT-LM requires a 64-bit ARM (arm64-v8a) device."
            !hasEnoughRam ->
                "${tier.displayName} needs at least ${tier.minimumDeviceRamMb / 1000.0} GB RAM " +
                    "(this device reports ${capabilities.totalRamMb} MB)."
            !hasEnoughStorage ->
                "${tier.displayName} requires ~$requiredMb MB free internal storage " +
                    "(${capabilities.freeStorageMb} MB available)."
            else -> null
        }

        return ModelCompatibility(
            tier = tier,
            supported = capabilities.isArm64 && hasEnoughRam && hasEnoughStorage,
            hasEnoughRam = hasEnoughRam,
            hasEnoughStorage = hasEnoughStorage,
            reason = reason,
        )
    }
}
