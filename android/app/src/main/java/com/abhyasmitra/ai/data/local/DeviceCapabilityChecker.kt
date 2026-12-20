package com.abhyasmitra.ai.data.local

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
import com.abhyasmitra.ai.domain.model.DeviceCapabilities
import com.abhyasmitra.ai.domain.model.DeviceCapabilityReport
import com.abhyasmitra.ai.domain.model.OnDeviceModelTier
import com.abhyasmitra.ai.domain.usecase.DeviceCapabilityEvaluator

/**
 * Inspects device RAM, CPU ABI, and app-private internal storage before downloading
 * or initializing quantized LiteRT-LM models.
 */
class DeviceCapabilityChecker(private val context: Context) {

    fun inspect(downloadedTiers: Set<OnDeviceModelTier> = emptySet()): DeviceCapabilityReport {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)

        val totalRamMb = memInfo.totalMem / (1024L * 1024L)
        val availRamMb = memInfo.availMem / (1024L * 1024L)

        val statFs = StatFs(context.filesDir.absolutePath)
        val freeStorageMb = statFs.availableBytes / (1024L * 1024L)

        val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        val isArm64 = abis.any { it.equals("arm64-v8a", ignoreCase = true) }

        val capabilities = DeviceCapabilities(
            totalRamMb = totalRamMb,
            availableRamMb = availRamMb,
            freeStorageMb = freeStorageMb,
            supportedAbis = abis,
            isArm64 = isArm64,
            isEmulator = isProbablyEmulator(),
        )
        return DeviceCapabilityEvaluator.evaluate(capabilities, downloadedTiers)
    }

    companion object {
        fun isProbablyEmulator(): Boolean {
            val fp = Build.FINGERPRINT.lowercase()
            val model = Build.MODEL.lowercase()
            val hw = Build.HARDWARE.lowercase()
            val product = Build.PRODUCT.lowercase()
            return fp.startsWith("generic") ||
                fp.startsWith("unknown") ||
                fp.contains("emulator") ||
                model.contains("google_sdk") ||
                model.contains("emulator") ||
                model.contains("android sdk built for") ||
                hw.contains("goldfish") ||
                hw.contains("ranchu") ||
                product.contains("sdk") ||
                product.contains("emulator")
        }
    }
}
