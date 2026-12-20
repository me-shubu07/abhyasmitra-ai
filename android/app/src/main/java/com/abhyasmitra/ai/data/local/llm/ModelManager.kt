package com.abhyasmitra.ai.data.local.llm

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.abhyasmitra.ai.data.local.DeviceCapabilityChecker
import com.abhyasmitra.ai.domain.model.OnDeviceModelTier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed interface ModelDownloadState {
    data class NotDownloaded(val tier: OnDeviceModelTier) : ModelDownloadState
    data class Downloading(
        val tier: OnDeviceModelTier,
        val bytesDownloaded: Long,
        val totalBytes: Long,
    ) : ModelDownloadState {
        val progress: Float
            get() = if (totalBytes > 0L) {
                (bytesDownloaded.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
            } else {
                0f
            }
    }

    data class Ready(
        val tier: OnDeviceModelTier,
        val file: File,
        val sizeBytes: Long,
    ) : ModelDownloadState

    data class Error(
        val tier: OnDeviceModelTier,
        val message: String,
    ) : ModelDownloadState
}

/**
 * Downloads, validates, imports, and stores a quantized .litertlm model under app-private
 * filesDir/models/ so on-device AI works completely offline after one download.
 */
class ModelManager(
    context: Context,
    private val capabilityChecker: DeviceCapabilityChecker,
) {
    private val appContext = context.applicationContext
    private val modelsDir = File(appContext.filesDir, "models").apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val downloadClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _states = MutableStateFlow<Map<OnDeviceModelTier, ModelDownloadState>>(emptyMap())
    val states: StateFlow<Map<OnDeviceModelTier, ModelDownloadState>> = _states.asStateFlow()

    private var activeJob: Job? = null
    private var activeTier: OnDeviceModelTier? = null

    init {
        refreshStates()
    }

    fun refreshStates() {
        val current = _states.value
        val updated = OnDeviceModelTier.entries.associateWith { tier ->
            val existing = current[tier]
            if (existing is ModelDownloadState.Downloading && activeJob?.isActive == true && activeTier == tier) {
                existing
            } else {
                val readyFile = readyModelFile(tier)
                if (readyFile != null) {
                    ModelDownloadState.Ready(tier, readyFile, readyFile.length())
                } else {
                    ModelDownloadState.NotDownloaded(tier)
                }
            }
        }
        _states.value = updated
    }

    fun downloadedTiers(): Set<OnDeviceModelTier> =
        OnDeviceModelTier.entries.filter { readyModelFile(it) != null }.toSet()

    fun readyModelFile(tier: OnDeviceModelTier): File? {
        val file = File(modelsDir, tier.fileName)
        return if (file.isFile && file.length() >= MIN_VALID_MODEL_BYTES) file else null
    }

    fun startDownload(tier: OnDeviceModelTier) {
        if (readyModelFile(tier) != null) {
            refreshStates()
            return
        }
        if (activeJob?.isActive == true) {
            if (activeTier == tier) return
            activeJob?.cancel()
        }

        val report = capabilityChecker.inspect(downloadedTiers())
        val eval = report.tierEvaluations.getValue(tier)
        if (!eval.hasEnoughStorage) {
            setState(tier, ModelDownloadState.Error(tier, eval.reason ?: "Not enough free storage."))
            return
        }

        activeTier = tier
        activeJob = scope.launch {
            downloadInternal(tier)
        }
    }

    fun cancelDownload() {
        val tier = activeTier
        activeJob?.cancel()
        activeJob = null
        activeTier = null
        if (tier != null) {
            refreshStates()
        }
    }

    suspend fun deleteModel(tier: OnDeviceModelTier) = withContext(Dispatchers.IO) {
        if (activeTier == tier) {
            activeJob?.cancel()
            activeJob = null
            activeTier = null
        }
        File(modelsDir, tier.fileName).delete()
        File(modelsDir, "${tier.fileName}.part").delete()
        refreshStates()
    }

    /**
     * Allows importing a pre-downloaded .litertlm model file via SAF (e.g., transferred over USB).
     */
    suspend fun importLocalModel(uri: Uri, tier: OnDeviceModelTier): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val displayName = readDisplayName(uri).orEmpty()
                if (displayName.isNotBlank() && !displayName.endsWith(".litertlm", ignoreCase = true)) {
                    throw IOException("Please select a .litertlm model file.")
                }

                val partFile = File(modelsDir, "${tier.fileName}.import.part")
                val targetFile = File(modelsDir, tier.fileName)
                partFile.delete()

                val input = appContext.contentResolver.openInputStream(uri)
                    ?: throw IOException("Could not open the selected model file.")
                var copied = 0L
                setState(tier, ModelDownloadState.Downloading(tier, 0L, 0L))
                input.use { source ->
                    FileOutputStream(partFile).use { sink ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            ensureActive()
                            val read = source.read(buffer)
                            if (read < 0) break
                            sink.write(buffer, 0, read)
                            copied += read
                            if (copied % (8L * 1024L * 1024L) < read) {
                                setState(tier, ModelDownloadState.Downloading(tier, copied, 0L))
                            }
                        }
                    }
                }
                if (copied < MIN_VALID_MODEL_BYTES) {
                    partFile.delete()
                    throw IOException("The selected file is too small to be a valid .litertlm model.")
                }
                targetFile.delete()
                if (!partFile.renameTo(targetFile)) {
                    partFile.copyTo(targetFile, overwrite = true)
                    partFile.delete()
                }
                refreshStates()
                targetFile
            }.onFailure { err ->
                setState(
                    tier,
                    ModelDownloadState.Error(
                        tier,
                        err.message ?: "Could not import model file.",
                    ),
                )
            }
        }

    private suspend fun downloadInternal(tier: OnDeviceModelTier) = withContext(Dispatchers.IO) {
        val partFile = File(modelsDir, "${tier.fileName}.part")
        val targetFile = File(modelsDir, tier.fileName)
        try {
            val existingBytes = if (partFile.isFile) partFile.length() else 0L
            val requestBuilder = Request.Builder().url(tier.downloadUrl)
            if (existingBytes > 0L) {
                requestBuilder.header("Range", "bytes=$existingBytes-")
            }
            setState(
                tier,
                ModelDownloadState.Downloading(
                    tier = tier,
                    bytesDownloaded = existingBytes,
                    totalBytes = tier.approximateSizeMb * 1024L * 1024L,
                ),
            )

            downloadClient.newCall(requestBuilder.build()).execute().use { response ->
                if (response.code == 416 && existingBytes > 0L) {
                    // Range invalid (stale .part file); restart cleanly from 0.
                    partFile.delete()
                    return@use retryFreshDownload(tier, partFile, targetFile)
                }
                if (!response.isSuccessful) {
                    val hint = if (response.code == 401 || response.code == 403) {
                        "Model host returned HTTP ${response.code}. Use the 'Import .litertlm' option or check network access."
                    } else {
                        "Download failed (HTTP ${response.code}). Check your internet connection and retry."
                    }
                    setState(tier, ModelDownloadState.Error(tier, hint))
                    return@withContext
                }

                val body = response.body ?: throw IOException("Empty response body from model host.")
                val append = response.code == 206 && existingBytes > 0L
                val startOffset = if (append) existingBytes else 0L
                val contentLength = body.contentLength()
                val totalBytes = when {
                    contentLength > 0L -> startOffset + contentLength
                    else -> tier.approximateSizeMb * 1024L * 1024L
                }

                streamResponseBody(
                    tier = tier,
                    body = body,
                    partFile = partFile,
                    append = append,
                    startOffset = startOffset,
                    totalBytes = totalBytes,
                )
                finalizeDownload(tier, partFile, targetFile)
            }
        } catch (_: CancellationException) {
            refreshStates()
        } catch (ex: Throwable) {
            setState(
                tier,
                ModelDownloadState.Error(
                    tier,
                    "Model download failed: ${ex.message ?: "network error"}. Tap Download to resume.",
                ),
            )
        } finally {
            if (activeTier == tier) {
                activeTier = null
                activeJob = null
            }
        }
    }

    private suspend fun retryFreshDownload(
        tier: OnDeviceModelTier,
        partFile: File,
        targetFile: File,
    ) {
        val freshReq = Request.Builder().url(tier.downloadUrl).build()
        downloadClient.newCall(freshReq).execute().use { response ->
            if (!response.isSuccessful) {
                setState(tier, ModelDownloadState.Error(tier, "Download failed (HTTP ${response.code})."))
                return
            }
            val body = response.body ?: throw IOException("Empty response body.")
            val total = if (body.contentLength() > 0L) body.contentLength() else tier.approximateSizeMb * 1024L * 1024L
            streamResponseBody(tier, body, partFile, append = false, startOffset = 0L, totalBytes = total)
            finalizeDownload(tier, partFile, targetFile)
        }
    }

    private suspend fun streamResponseBody(
        tier: OnDeviceModelTier,
        body: okhttp3.ResponseBody,
        partFile: File,
        append: Boolean,
        startOffset: Long,
        totalBytes: Long,
    ) = withContext(Dispatchers.IO) {
        var downloaded = startOffset
        var lastEmitBytes = startOffset
        body.byteStream().use { input ->
            FileOutputStream(partFile, append).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    downloaded += read
                    if (downloaded - lastEmitBytes >= PROGRESS_STEP_BYTES) {
                        lastEmitBytes = downloaded
                        setState(tier, ModelDownloadState.Downloading(tier, downloaded, totalBytes))
                    }
                }
            }
        }
        setState(tier, ModelDownloadState.Downloading(tier, downloaded, totalBytes))
    }

    private fun finalizeDownload(tier: OnDeviceModelTier, partFile: File, targetFile: File) {
        if (!partFile.isFile || partFile.length() < MIN_VALID_MODEL_BYTES) {
            partFile.delete()
            throw IOException("Downloaded model file is incomplete.")
        }
        targetFile.delete()
        if (!partFile.renameTo(targetFile)) {
            partFile.copyTo(targetFile, overwrite = true)
            partFile.delete()
        }
        refreshStates()
    }

    private fun readDisplayName(uri: Uri): String? =
        appContext.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else {
                null
            }
        }

    private fun setState(tier: OnDeviceModelTier, state: ModelDownloadState) {
        _states.value = _states.value.toMutableMap().apply { put(tier, state) }
    }

    companion object {
        private const val MIN_VALID_MODEL_BYTES = 20L * 1024L * 1024L // 20 MB sanity floor
        private const val PROGRESS_STEP_BYTES = 1024L * 1024L // Emit UI updates every 1 MB
    }
}
