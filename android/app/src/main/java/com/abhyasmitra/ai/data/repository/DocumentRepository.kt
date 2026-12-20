package com.abhyasmitra.ai.data.repository

import com.abhyasmitra.ai.domain.model.ApiResult
import com.abhyasmitra.ai.domain.model.HealthInfo
import com.abhyasmitra.ai.domain.model.JobCreated
import com.abhyasmitra.ai.domain.model.JobProgress
import com.abhyasmitra.ai.domain.model.Language
import com.abhyasmitra.ai.domain.model.StudyDocument
import com.abhyasmitra.ai.domain.model.StudyResult
import com.abhyasmitra.ai.domain.model.SummaryLength
import com.abhyasmitra.ai.domain.model.UploadFile
import kotlinx.coroutines.flow.Flow

interface DocumentRepository {
    fun observeHistory(): Flow<List<StudyDocument>>
    fun observeDocuments(): Flow<List<StudyDocument>>
    fun observeRecentDocuments(limit: Int): Flow<List<StudyDocument>>
    fun observeCompletedCount(): Flow<Int>

    suspend fun getDocument(jobId: String): StudyDocument?

    suspend fun createJob(
        file: UploadFile,
        language: Language,
        summaryLength: SummaryLength,
        generateQuestions: Boolean,
        generateMcqs: Boolean,
    ): ApiResult<JobCreated>

    suspend fun getJobStatus(jobId: String, fallbackLanguage: Language): ApiResult<JobProgress>
    suspend fun getResult(jobId: String, forceRefresh: Boolean = false): ApiResult<StudyResult>
    suspend fun translateResult(jobId: String, language: Language): ApiResult<StudyResult>
    suspend fun cancelJob(jobId: String): ApiResult<Unit>

    suspend fun checkHealth(baseUrl: String? = null): ApiResult<HealthInfo>
    suspend fun syncHistory(): ApiResult<Int>
    suspend fun deleteDocument(jobId: String): ApiResult<Unit>
    suspend fun clearLocalHistory()

    suspend fun updateProgress(progress: JobProgress)
    suspend fun markFailed(jobId: String, message: String)
    suspend fun markCancelled(jobId: String)

    suspend fun downloadAudio(jobId: String, language: Language): ApiResult<ByteArray>
    suspend fun currentClientId(): String
}
