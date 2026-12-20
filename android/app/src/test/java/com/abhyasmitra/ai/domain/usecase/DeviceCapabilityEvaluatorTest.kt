package com.abhyasmitra.ai.domain.usecase

import com.abhyasmitra.ai.domain.model.DeviceCapabilities
import com.abhyasmitra.ai.domain.model.OnDeviceModelTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceCapabilityEvaluatorTest {

    @Test
    fun `recommends balanced 1_5B model on 8GB arm64 device with sufficient storage`() {
        val caps = DeviceCapabilities(
            totalRamMb = 7680L,
            availableRamMb = 3400L,
            freeStorageMb = 12_000L,
            supportedAbis = listOf("arm64-v8a", "armeabi-v7a"),
            isArm64 = true,
            isEmulator = false,
        )

        val report = DeviceCapabilityEvaluator.evaluate(caps)
        assertEquals(OnDeviceModelTier.BALANCED_1_5B, report.recommendedTier)
        assertTrue(report.tierEvaluations.getValue(OnDeviceModelTier.BALANCED_1_5B).supported)
        assertTrue(report.tierEvaluations.getValue(OnDeviceModelTier.COMPACT_0_6B).supported)
    }

    @Test
    fun `falls back to compact model on 4GB arm64 device`() {
        val caps = DeviceCapabilities(
            totalRamMb = 3900L,
            availableRamMb = 1800L,
            freeStorageMb = 5_000L,
            supportedAbis = listOf("arm64-v8a"),
            isArm64 = true,
            isEmulator = false,
        )

        val report = DeviceCapabilityEvaluator.evaluate(caps)
        assertEquals(OnDeviceModelTier.COMPACT_0_6B, report.recommendedTier)
        assertFalse(report.tierEvaluations.getValue(OnDeviceModelTier.BALANCED_1_5B).supported)
        assertTrue(report.tierEvaluations.getValue(OnDeviceModelTier.COMPACT_0_6B).supported)
    }

    @Test
    fun `rejects all tiers when device is not arm64 or lacks storage`() {
        val x86Caps = DeviceCapabilities(
            totalRamMb = 8192L,
            availableRamMb = 4096L,
            freeStorageMb = 10_000L,
            supportedAbis = listOf("x86_64"),
            isArm64 = false,
            isEmulator = true,
        )
        val x86Report = DeviceCapabilityEvaluator.evaluate(x86Caps)
        assertNull(x86Report.recommendedTier)

        val lowStorageCaps = DeviceCapabilities(
            totalRamMb = 8192L,
            availableRamMb = 4096L,
            freeStorageMb = 500L,
            supportedAbis = listOf("arm64-v8a"),
            isArm64 = true,
            isEmulator = false,
        )
        val storageReport = DeviceCapabilityEvaluator.evaluate(lowStorageCaps)
        assertNull(storageReport.recommendedTier)
        assertFalse(storageReport.tierEvaluations.getValue(OnDeviceModelTier.COMPACT_0_6B).hasEnoughStorage)
    }

    @Test
    fun `requires only safety buffer storage when model is already downloaded`() {
        val caps = DeviceCapabilities(
            totalRamMb = 8192L,
            availableRamMb = 4096L,
            freeStorageMb = 700L,
            supportedAbis = listOf("arm64-v8a"),
            isArm64 = true,
            isEmulator = false,
        )

        val notDownloaded = DeviceCapabilityEvaluator.evaluateTier(
            caps,
            OnDeviceModelTier.BALANCED_1_5B,
            alreadyDownloaded = false,
        )
        val downloaded = DeviceCapabilityEvaluator.evaluateTier(
            caps,
            OnDeviceModelTier.BALANCED_1_5B,
            alreadyDownloaded = true,
        )

        assertFalse(notDownloaded.hasEnoughStorage)
        assertTrue(downloaded.hasEnoughStorage)
        assertTrue(downloaded.supported)
    }
}
