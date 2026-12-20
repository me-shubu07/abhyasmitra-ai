package com.abhyasmitra.ai.data.repository

import com.abhyasmitra.ai.data.local.DeviceCapabilityChecker
import com.abhyasmitra.ai.data.local.DocumentDao
import com.abhyasmitra.ai.data.local.DocumentEntity
import com.abhyasmitra.ai.data.local.extract.LocalDocumentExtractor
import com.abhyasmitra.ai.data.local.extract.LocalExtractionException
import com.abhyasmitra.ai.data.local.llm.ModelManager
import com.abhyasmitra.ai.data.local.llm.OnDeviceExtractiveStudyGenerator
import com.abhyasmitra.ai.data.local.llm.OnDeviceInferenceException
import com.abhyasmitra.ai.data.local.llm.OnDeviceStudyGenerator
import com.abhyasmitra.ai.data.local.toDomain
import com.abhyasmitra.ai.data.prefs.SettingsRepository
import com.abhyasmitra.ai.data.remote.ApiClient
import com.abhyasmitra.ai.data.remote.NetworkErrorMapper
import com.abhyasmitra.ai.data.remote.dto.AudioRequestDto
import com.abhyasmitra.ai.data.remote.dto.ResultDto
import com.abhyasmitra.ai.data.remote.dto.TranslateRequestDto
import com.abhyasmitra.ai.data.remote.dto.parseIsoMillis
import com.abhyasmitra.ai.data.remote.dto.toDomain
import com.abhyasmitra.ai.data.remote.dto.toDto
import com.abhyasmitra.ai.data.remote.dto.toStudyDocument
import com.abhyasmitra.ai.domain.model.ApiResult
import com.abhyasmitra.ai.domain.model.AppError
import com.abhyasmitra.ai.domain.model.ErrorKind
import com.abhyasmitra.ai.domain.model.HealthInfo
import com.abhyasmitra.ai.domain.model.JobCreated
import com.abhyasmitra.ai.domain.model.JobProgress
import com.abhyasmitra.ai.domain.model.JobStatus
import com.abhyasmitra.ai.domain.model.Language
import com.abhyasmitra.ai.domain.model.OnDeviceModelTier
import com.abhyasmitra.ai.domain.model.ProcessingMode
import com.abhyasmitra.ai.domain.model.StudyDocument
import com.abhyasmitra.ai.domain.model.StudyResult
import com.abhyasmitra.ai.domain.model.SummaryLength
import com.abhyasmitra.ai.domain.model.UploadFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class DefaultDocumentRepository(
    private val dao: DocumentDao,
    private val apiClient: ApiClient,
    private val settings: SettingsRepository,
    private val localExtractor: LocalDocumentExtractor,
    private val studyGenerator: OnDeviceStudyGenerator,
    private val modelManager: ModelManager,
    private val capabilityChecker: DeviceCapabilityChecker,
    private val clientIdProvider: suspend () -> String,
) : DocumentRepository {

    private val localJobScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val localProgressMap = ConcurrentHashMap<String, JobProgress>()
    private val localRunningJobs = ConcurrentHashMap<String, Job>()

    override fun observeHistory(): Flow<List<StudyDocument>> =
        dao.observeAll().map { entities -> entities.map(DocumentEntity::toDomain) }

    override fun observeDocuments(): Flow<List<StudyDocument>> =
        dao.observeCompleted().map { entities -> entities.map(DocumentEntity::toDomain) }

    override fun observeRecentDocuments(limit: Int): Flow<List<StudyDocument>> =
        dao.observeRecentCompleted(limit).map { entities -> entities.map(DocumentEntity::toDomain) }

    override fun observeCompletedCount(): Flow<Int> = dao.observeCompletedCount()

    override suspend fun getDocument(jobId: String): StudyDocument? = withContext(Dispatchers.IO) {
        dao.getById(jobId)?.toDomain()
    }

    override suspend fun createJob(
        file: UploadFile,
        language: Language,
        summaryLength: SummaryLength,
        generateQuestions: Boolean,
        generateMcqs: Boolean,
    ): ApiResult<JobCreated> = withContext(Dispatchers.IO) {
        val currentSettings = settings.currentSettings()
        when (currentSettings.processingMode) {
            ProcessingMode.CLOUD_BACKEND -> createRemoteJob(
                file, language, summaryLength, generateQuestions, generateMcqs
            )
            ProcessingMode.ON_DEVICE -> createLocalJob(
                file, language, summaryLength, generateQuestions, generateMcqs,
                preferredTier = currentSettings.onDeviceModelTier,
            )
            ProcessingMode.AUTO -> {
                val resolvedModel = resolveCompatibleModelFile(currentSettings.onDeviceModelTier)
                if (resolvedModel != null) {
                    createLocalJob(
                        file, language, summaryLength, generateQuestions, generateMcqs,
                        preferredTier = currentSettings.onDeviceModelTier,
                    )
                } else {
                    // Try optional Cloud Gemini backend; if unreachable, process on-device offline.
                    val remote = createRemoteJob(
                        file, language, summaryLength, generateQuestions, generateMcqs
                    )
                    if (remote is ApiResult.Success) {
                        remote
                    } else {
                        createLocalJob(
                            file, language, summaryLength, generateQuestions, generateMcqs,
                            preferredTier = currentSettings.onDeviceModelTier,
                        )
                    }
                }
            }
        }
    }

    private suspend fun createLocalJob(
        file: UploadFile,
        language: Language,
        summaryLength: SummaryLength,
        generateQuestions: Boolean,
        generateMcqs: Boolean,
        preferredTier: OnDeviceModelTier,
    ): ApiResult<JobCreated> {
        val report = capabilityChecker.inspect(modelManager.downloadedTiers())
        val modelPair = resolveCompatibleModelFile(preferredTier)
        val modelFile = modelPair?.second
        val fallbackNote = when {
            modelFile != null -> null
            !report.capabilities.isArm64 || report.recommendedTier == null ->
                "Processed on-device using the built-in Study Analyzer (no server required). " +
                    "On-device LiteRT-LM requires an arm64-v8a device with sufficient RAM/storage."
            else ->
                "Processed on-device using the built-in Study Analyzer (no server required). " +
                    "Download ${preferredTier.displayName} in Settings → On-Device AI for full generative AI."
        }

        val jobId = "$LOCAL_JOB_PREFIX${UUID.randomUUID()}"
        val now = System.currentTimeMillis()
        dao.upsert(
            DocumentEntity(
                jobId = jobId,
                fileName = file.originalName,
                fileType = file.extension,
                sizeBytes = file.sizeBytes,
                languageRequested = language.apiCode,
                languageActual = language.apiCode,
                status = JobStatus.QUEUED.name,
                createdAtMillis = now,
                completedAtMillis = null,
                errorMessage = null,
                resultJson = null,
            )
        )

        val initialProgress = JobProgress(
            jobId = jobId,
            status = JobStatus.QUEUED,
            progress = 2,
            currentStage = "queued (on-device)",
            documentName = file.originalName,
            error = null,
            warnings = emptyList(),
            language = language,
        )
        localProgressMap[jobId] = initialProgress

        val running = localJobScope.launch {
            runLocalPipeline(
                jobId = jobId,
                file = file,
                language = language,
                summaryLength = summaryLength,
                generateQuestions = generateQuestions,
                generateMcqs = generateMcqs,
                modelFile = modelFile,
                fallbackNote = fallbackNote,
            )
        }
        localRunningJobs[jobId] = running

        return ApiResult.Success(
            JobCreated(
                jobId = jobId,
                status = JobStatus.QUEUED,
                progress = 2,
                currentStage = "queued (on-device)",
            )
        )
    }

    private suspend fun runLocalPipeline(
        jobId: String,
        file: UploadFile,
        language: Language,
        summaryLength: SummaryLength,
        generateQuestions: Boolean,
        generateMcqs: Boolean,
        modelFile: File?,
        fallbackNote: String?,
    ) {
        try {
            updateLocalProgress(jobId, file.originalName, language, JobStatus.PROCESSING, 8, "extracting text")
            val extraction = localExtractor.extract(
                file = file.file,
                extension = file.extension,
                preferredLanguage = language,
            ) { done, total, ocrActive ->
                val stage = if (ocrActive) {
                    "on-device OCR ($done/$total)"
                } else {
                    "reading pages ($done/$total)"
                }
                val pct = if (ocrActive) {
                    16 + (done * 12 / total.coerceAtLeast(1))
                } else {
                    8 + (done * 8 / total.coerceAtLeast(1))
                }
                localProgressMap[jobId] = JobProgress(
                    jobId = jobId,
                    status = JobStatus.PROCESSING,
                    progress = pct.coerceIn(8, 29),
                    currentStage = stage,
                    documentName = file.originalName,
                    error = null,
                    warnings = emptyList(),
                    language = language,
                )
            }

            val result = if (modelFile != null) {
                updateLocalProgress(jobId, file.originalName, language, JobStatus.PROCESSING, 30, "loading on-device AI")
                try {
                    studyGenerator.generateStudyPack(
                        jobId = jobId,
                        fileName = file.originalName,
                        fileType = file.extension,
                        sizeBytes = file.sizeBytes,
                        extraction = extraction,
                        language = language,
                        summaryLength = summaryLength,
                        generateQuestions = generateQuestions,
                        generateMcqs = generateMcqs,
                        modelFile = modelFile,
                    ) { pct, stage ->
                        updateLocalProgress(jobId, file.originalName, language, JobStatus.PROCESSING, pct, stage)
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (llmError: Throwable) {
                    OnDeviceExtractiveStudyGenerator.generateStudyPack(
                        jobId = jobId,
                        fileName = file.originalName,
                        fileType = file.extension,
                        sizeBytes = file.sizeBytes,
                        extraction = extraction,
                        language = language,
                        summaryLength = summaryLength,
                        generateQuestions = generateQuestions,
                        generateMcqs = generateMcqs,
                        modeNote = "On-device LLM could not run (${llmError.message ?: "runtime error"}); used built-in Study Analyzer offline.",
                    ) { pct, stage ->
                        updateLocalProgress(jobId, file.originalName, language, JobStatus.PROCESSING, pct, stage)
                    }
                }
            } else {
                updateLocalProgress(jobId, file.originalName, language, JobStatus.PROCESSING, 32, "analyzing on-device")
                OnDeviceExtractiveStudyGenerator.generateStudyPack(
                    jobId = jobId,
                    fileName = file.originalName,
                    fileType = file.extension,
                    sizeBytes = file.sizeBytes,
                    extraction = extraction,
                    language = language,
                    summaryLength = summaryLength,
                    generateQuestions = generateQuestions,
                    generateMcqs = generateMcqs,
                    modeNote = fallbackNote,
                ) { pct, stage ->
                    updateLocalProgress(jobId, file.originalName, language, JobStatus.PROCESSING, pct, stage)
                }
            }

            persistResult(result.toDto())
            localProgressMap[jobId] = JobProgress(
                jobId = jobId,
                status = JobStatus.COMPLETED,
                progress = 100,
                currentStage = "completed",
                documentName = file.originalName,
                error = null,
                warnings = result.document.warnings,
                language = result.document.languageActual,
            )
            // Safe to remove temp cache copy after local processing succeeds.
            runCatching { file.file.delete() }
        } catch (_: CancellationException) {
            markCancelled(jobId)
            localProgressMap[jobId] = JobProgress(
                jobId = jobId,
                status = JobStatus.CANCELLED,
                progress = 0,
                currentStage = "cancelled",
                documentName = file.originalName,
                error = null,
                warnings = emptyList(),
                language = language,
            )
        } catch (ex: LocalExtractionException) {
            val msg = ex.message ?: "Could not extract readable text from this file."
            markFailed(jobId, msg)
            updateLocalFailure(jobId, file.originalName, language, msg)
        } catch (ex: OnDeviceInferenceException) {
            val msg = ex.message ?: "On-device AI processing failed."
            markFailed(jobId, msg)
            updateLocalFailure(jobId, file.originalName, language, msg)
        } catch (ex: Throwable) {
            val msg = ex.message ?: "Unexpected on-device processing error."
            markFailed(jobId, msg)
            updateLocalFailure(jobId, file.originalName, language, msg)
        } finally {
            localRunningJobs.remove(jobId)
        }
    }

    private suspend fun updateLocalProgress(
        jobId: String,
        fileName: String,
        language: Language,
        status: JobStatus,
        progress: Int,
        stage: String,
    ) {
        val next = JobProgress(
            jobId = jobId,
            status = status,
            progress = progress.coerceIn(0, 100),
            currentStage = stage,
            documentName = fileName,
            error = null,
            warnings = emptyList(),
            language = language,
        )
        localProgressMap[jobId] = next
        if (progress <= 10 || status == JobStatus.COMPLETED) {
            updateProgress(next)
        }
    }

    private fun updateLocalFailure(jobId: String, fileName: String, language: Language, message: String) {
        localProgressMap[jobId] = JobProgress(
            jobId = jobId,
            status = JobStatus.FAILED,
            progress = 0,
            currentStage = "failed",
            documentName = fileName,
            error = message,
            warnings = emptyList(),
            language = language,
        )
    }

    private fun resolveCompatibleModelFile(preferred: OnDeviceModelTier): Pair<OnDeviceModelTier, File>? {
        val report = capabilityChecker.inspect(modelManager.downloadedTiers())
        val preferredFile = modelManager.readyModelFile(preferred)
        if (preferredFile != null && report.tierEvaluations[preferred]?.supported == true) {
            return preferred to preferredFile
        }
        val fallbackTier = OnDeviceModelTier.entries.firstOrNull { tier ->
            modelManager.readyModelFile(tier) != null && report.tierEvaluations[tier]?.supported == true
        } ?: return null
        val fallbackFile = modelManager.readyModelFile(fallbackTier) ?: return null
        return fallbackTier to fallbackFile
    }

    private suspend fun createRemoteJob(
        file: UploadFile,
        language: Language,
        summaryLength: SummaryLength,
        generateQuestions: Boolean,
        generateMcqs: Boolean,
    ): ApiResult<JobCreated> {
        val baseUrl = apiClient.currentBaseUrl()
        return try {
            val service = apiClient.serviceFor(baseUrl)
            val mediaType = file.mimeType.toMediaTypeOrNull() ?: "application/octet-stream".toMediaType()
            val safeHeaderName = file.originalName.replace(Regex("[\\r\\n\"]"), "_").ifBlank { "document.${file.extension}" }
            val part = MultipartBody.Part.createFormData(
                "file",
                safeHeaderName,
                file.file.asRequestBody(mediaType),
            )
            val clientId = clientIdProvider()
            val dto = service.createJob(
                file = part,
                language = language.apiCode.toRequestBody(TEXT_PLAIN),
                summaryLength = summaryLength.apiCode.toRequestBody(TEXT_PLAIN),
                generateQuestions = generateQuestions.toString().toRequestBody(TEXT_PLAIN),
                generateMcqs = generateMcqs.toString().toRequestBody(TEXT_PLAIN),
                clientId = clientId.toRequestBody(TEXT_PLAIN),
            )
            val created = dto.toDomain()
            dao.upsert(
                DocumentEntity(
                    jobId = created.jobId,
                    fileName = file.originalName,
                    fileType = file.extension,
                    sizeBytes = file.sizeBytes,
                    languageRequested = language.apiCode,
                    languageActual = language.apiCode,
                    status = created.status.name,
                    createdAtMillis = System.currentTimeMillis(),
                    completedAtMillis = null,
                    errorMessage = null,
                    resultJson = null,
                )
            )
            ApiResult.Success(created)
        } catch (throwable: Throwable) {
            ApiResult.Failure(NetworkErrorMapper.map(throwable, baseUrl))
        }
    }

    override suspend fun getJobStatus(jobId: String, fallbackLanguage: Language): ApiResult<JobProgress> =
        withContext(Dispatchers.IO) {
            if (isLocalJob(jobId)) {
                localProgressMap[jobId]?.let { return@withContext ApiResult.Success(it) }
                val entity = dao.getById(jobId)
                return@withContext if (entity != null) {
                    val domain = entity.toDomain()
                    ApiResult.Success(
                        JobProgress(
                            jobId = domain.jobId,
                            status = domain.status,
                            progress = if (domain.status == JobStatus.COMPLETED) 100 else 0,
                            currentStage = domain.status.name.lowercase(),
                            documentName = domain.fileName,
                            error = domain.errorMessage,
                            warnings = emptyList(),
                            language = domain.languageActual,
                        )
                    )
                } else {
                    ApiResult.Failure(AppError("Local processing job not found.", ErrorKind.NOT_FOUND))
                }
            }

            val baseUrl = apiClient.currentBaseUrl()
            try {
                val progress = apiClient.serviceFor(baseUrl).getJob(jobId).toDomain(fallbackLanguage.apiCode)
                updateProgress(progress)
                ApiResult.Success(progress)
            } catch (throwable: Throwable) {
                ApiResult.Failure(mapJobError(throwable, baseUrl))
            }
        }

    override suspend fun getResult(jobId: String, forceRefresh: Boolean): ApiResult<StudyResult> =
        withContext(Dispatchers.IO) {
            if (!forceRefresh || isLocalJob(jobId)) {
                val cached = dao.getById(jobId)?.resultJson
                if (!cached.isNullOrBlank()) {
                    val dto = apiClient.fromJson(cached, ResultDto::class.java)
                    if (dto != null) return@withContext ApiResult.Success(dto.toDomain())
                }
                if (isLocalJob(jobId)) {
                    return@withContext ApiResult.Failure(
                        AppError("The local study pack is not ready yet.", ErrorKind.NOT_FOUND)
                    )
                }
            }
            val baseUrl = apiClient.currentBaseUrl()
            try {
                val dto = apiClient.serviceFor(baseUrl).getResult(jobId)
                persistResult(dto)
                ApiResult.Success(dto.toDomain())
            } catch (throwable: Throwable) {
                val mapped = if (throwable is HttpException && throwable.code() == 409) {
                    AppError(
                        "The result is not ready yet. The backend is still finishing this document.",
                        ErrorKind.NOT_FOUND,
                    )
                } else {
                    NetworkErrorMapper.map(throwable, baseUrl)
                }
                ApiResult.Failure(mapped)
            }
        }

    override suspend fun translateResult(jobId: String, language: Language): ApiResult<StudyResult> =
        withContext(Dispatchers.IO) {
            val currentSettings = settings.currentSettings()
            if (isLocalJob(jobId) || currentSettings.processingMode == ProcessingMode.ON_DEVICE) {
                val cached = dao.getById(jobId)?.resultJson
                val existing = cached?.let { apiClient.fromJson(it, ResultDto::class.java)?.toDomain() }
                    ?: return@withContext ApiResult.Failure(
                        AppError("Original study pack not found on device.", ErrorKind.NOT_FOUND)
                    )
                val modelPair = resolveCompatibleModelFile(currentSettings.onDeviceModelTier)
                    ?: return@withContext ApiResult.Failure(
                        AppError(
                            "Download an on-device AI model in Settings → On-Device AI to translate study packs offline.",
                            ErrorKind.MODEL_UNAVAILABLE,
                        )
                    )
                return@withContext try {
                    val translated = studyGenerator.translateStudyResult(
                        existing = existing,
                        targetLanguage = language,
                        modelFile = modelPair.second,
                    )
                    persistResult(translated.toDto())
                    ApiResult.Success(translated)
                } catch (ex: Throwable) {
                    ApiResult.Failure(
                        AppError(
                            message = "On-device translation failed: ${ex.message ?: "runtime error"}",
                            kind = ErrorKind.TRANSLATION,
                        )
                    )
                }
            }

            val baseUrl = apiClient.currentBaseUrl()
            try {
                val dto = apiClient.serviceFor(baseUrl).translateResult(
                    jobId,
                    TranslateRequestDto(language.apiCode),
                )
                persistResult(dto)
                ApiResult.Success(dto.toDomain())
            } catch (throwable: Throwable) {
                ApiResult.Failure(NetworkErrorMapper.map(throwable, baseUrl))
            }
        }

    override suspend fun cancelJob(jobId: String): ApiResult<Unit> = withContext(Dispatchers.IO) {
        if (isLocalJob(jobId)) {
            localRunningJobs.remove(jobId)?.cancel()
            markCancelled(jobId)
            localProgressMap[jobId]?.let { prev ->
                localProgressMap[jobId] = prev.copy(status = JobStatus.CANCELLED, currentStage = "cancelled")
            }
            return@withContext ApiResult.Success(Unit)
        }

        val baseUrl = apiClient.currentBaseUrl()
        try {
            apiClient.serviceFor(baseUrl).cancelJob(jobId)
            markCancelled(jobId)
            ApiResult.Success(Unit)
        } catch (throwable: Throwable) {
            ApiResult.Failure(NetworkErrorMapper.map(throwable, baseUrl))
        }
    }

    override suspend fun checkHealth(baseUrl: String?): ApiResult<HealthInfo> =
        withContext(Dispatchers.IO) {
            val target = baseUrl ?: apiClient.currentBaseUrl()
            try {
                ApiResult.Success(apiClient.serviceFor(target).health().toDomain())
            } catch (throwable: Throwable) {
                ApiResult.Failure(NetworkErrorMapper.map(throwable, target))
            }
        }

    override suspend fun syncHistory(): ApiResult<Int> = withContext(Dispatchers.IO) {
        val currentMode = settings.currentSettings().processingMode
        if (currentMode == ProcessingMode.ON_DEVICE) {
            return@withContext ApiResult.Success(0)
        }
        val baseUrl = apiClient.currentBaseUrl()
        try {
            val response = apiClient.serviceFor(baseUrl).getHistory(clientIdProvider())
            var merged = 0
            for (job in response.jobs) {
                val remote = job.toStudyDocument()
                val existing = dao.getById(remote.jobId)
                if (existing == null) {
                    dao.upsert(
                        DocumentEntity(
                            jobId = remote.jobId,
                            fileName = remote.fileName,
                            fileType = remote.fileType,
                            sizeBytes = remote.sizeBytes,
                            languageRequested = remote.languageRequested.apiCode,
                            languageActual = remote.languageActual.apiCode,
                            status = remote.status.name,
                            createdAtMillis = remote.createdAtMillis,
                            completedAtMillis = remote.completedAtMillis,
                            errorMessage = remote.errorMessage,
                            resultJson = null,
                        )
                    )
                    merged++
                } else {
                    dao.upsert(
                        existing.copy(
                            status = remote.status.name,
                            languageActual = remote.languageActual.apiCode,
                            completedAtMillis = remote.completedAtMillis ?: existing.completedAtMillis,
                            errorMessage = remote.errorMessage ?: existing.errorMessage,
                        )
                    )
                }
            }
            ApiResult.Success(merged)
        } catch (throwable: Throwable) {
            ApiResult.Failure(NetworkErrorMapper.map(throwable, baseUrl))
        }
    }

    override suspend fun deleteDocument(jobId: String): ApiResult<Unit> = withContext(Dispatchers.IO) {
        if (isLocalJob(jobId)) {
            localRunningJobs.remove(jobId)?.cancel()
            localProgressMap.remove(jobId)
            dao.deleteById(jobId)
            return@withContext ApiResult.Success(Unit)
        }

        val baseUrl = apiClient.currentBaseUrl()
        var remoteError: AppError? = null
        if (settings.currentSettings().processingMode != ProcessingMode.ON_DEVICE) {
            try {
                apiClient.serviceFor(baseUrl).deleteHistory(jobId, clientIdProvider())
            } catch (throwable: Throwable) {
                val mapped = NetworkErrorMapper.map(throwable, baseUrl)
                if (!(throwable is HttpException && throwable.code() == 404)) {
                    remoteError = mapped
                }
            }
        }
        dao.deleteById(jobId)
        val failure = remoteError
        if (failure == null) {
            ApiResult.Success(Unit)
        } else {
            ApiResult.Failure(
                failure.copy(
                    message = "Removed from this device, but the server copy could not be deleted: ${failure.message}"
                )
            )
        }
    }

    override suspend fun clearLocalHistory() = withContext(Dispatchers.IO) {
        localRunningJobs.values.forEach { it.cancel() }
        localRunningJobs.clear()
        localProgressMap.clear()
        dao.clearAll()
    }

    override suspend fun updateProgress(progress: JobProgress) = withContext(Dispatchers.IO) {
        val existing = dao.getById(progress.jobId)
        val now = System.currentTimeMillis()
        if (existing != null) {
            dao.upsert(
                existing.copy(
                    status = progress.status.name,
                    languageActual = if (progress.status == JobStatus.COMPLETED) {
                        progress.language.apiCode
                    } else {
                        existing.languageActual
                    },
                    completedAtMillis = if (progress.status == JobStatus.COMPLETED) now else existing.completedAtMillis,
                    errorMessage = progress.error,
                )
            )
        } else {
            val fileName = progress.documentName ?: "Document"
            dao.upsert(
                DocumentEntity(
                    jobId = progress.jobId,
                    fileName = fileName,
                    fileType = fileName.substringAfterLast('.', "").lowercase(),
                    sizeBytes = 0,
                    languageRequested = progress.language.apiCode,
                    languageActual = progress.language.apiCode,
                    status = progress.status.name,
                    createdAtMillis = now,
                    completedAtMillis = if (progress.status == JobStatus.COMPLETED) now else null,
                    errorMessage = progress.error,
                    resultJson = null,
                )
            )
        }
    }

    override suspend fun markFailed(jobId: String, message: String) = withContext(Dispatchers.IO) {
        val existing = dao.getById(jobId)
        if (existing != null) {
            dao.upsert(
                existing.copy(
                    status = JobStatus.FAILED.name,
                    errorMessage = message,
                    completedAtMillis = System.currentTimeMillis(),
                )
            )
        } else {
            dao.updateStatus(jobId, JobStatus.FAILED.name, message)
        }
    }

    override suspend fun markCancelled(jobId: String) = withContext(Dispatchers.IO) {
        val existing = dao.getById(jobId)
        if (existing != null) {
            dao.upsert(
                existing.copy(
                    status = JobStatus.CANCELLED.name,
                    completedAtMillis = System.currentTimeMillis(),
                )
            )
        } else {
            dao.updateStatus(jobId, JobStatus.CANCELLED.name, null)
        }
    }

    override suspend fun downloadAudio(jobId: String, language: Language): ApiResult<ByteArray> =
        withContext(Dispatchers.IO) {
            if (isLocalJob(jobId)) {
                return@withContext ApiResult.Failure(
                    AppError(
                        "On-device documents use the Listen button (Android Text-to-Speech) offline. MP3 download requires the optional Cloud Backend.",
                        ErrorKind.NOT_CONFIGURED,
                    )
                )
            }
            val baseUrl = apiClient.currentBaseUrl()
            try {
                val body = apiClient.serviceFor(baseUrl)
                    .generateAudio(AudioRequestDto(jobId = jobId, language = language.apiCode))
                val bytes = body.byteStream().use { it.readBytes() }
                if (bytes.isEmpty()) {
                    ApiResult.Failure(
                        AppError("The backend returned an empty audio file.", ErrorKind.SERVER)
                    )
                } else {
                    ApiResult.Success(bytes)
                }
            } catch (throwable: Throwable) {
                ApiResult.Failure(NetworkErrorMapper.map(throwable, baseUrl))
            }
        }

    override suspend fun currentClientId(): String = clientIdProvider()

    private suspend fun persistResult(dto: ResultDto) {
        val existing = dao.getById(dto.jobId)
        val created = parseIsoMillis(dto.createdAt) ?: existing?.createdAtMillis ?: System.currentTimeMillis()
        val completed = parseIsoMillis(dto.completedAt) ?: System.currentTimeMillis()
        val fileName = dto.document.filename.ifBlank { existing?.fileName ?: "Document" }
        dao.upsert(
            DocumentEntity(
                jobId = dto.jobId,
                fileName = fileName,
                fileType = dto.document.fileType.ifBlank {
                    fileName.substringAfterLast('.', "").lowercase()
                },
                sizeBytes = dto.document.sizeBytes.takeIf { it > 0 } ?: existing?.sizeBytes ?: 0,
                languageRequested = dto.document.languageRequested,
                languageActual = dto.document.languageActual,
                status = JobStatus.COMPLETED.name,
                createdAtMillis = created,
                completedAtMillis = completed,
                errorMessage = null,
                resultJson = apiClient.toJson(dto),
            )
        )
    }

    private fun mapJobError(throwable: Throwable, baseUrl: String): AppError {
        if (throwable is HttpException && throwable.code() == 404) {
            return AppError(
                "This processing job was not found on the backend. It may have expired — please upload again.",
                ErrorKind.NOT_FOUND,
            )
        }
        return NetworkErrorMapper.map(throwable, baseUrl)
    }

    private fun isLocalJob(jobId: String): Boolean = jobId.startsWith(LOCAL_JOB_PREFIX)

    private companion object {
        const val LOCAL_JOB_PREFIX = "local_"
        val TEXT_PLAIN = "text/plain".toMediaType()
    }
}
