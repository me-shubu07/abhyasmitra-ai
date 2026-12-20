package com.abhyasmitra.ai.ui.screens.processing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.abhyasmitra.ai.data.prefs.SettingsRepository
import com.abhyasmitra.ai.data.repository.DocumentRepository
import com.abhyasmitra.ai.domain.model.ApiResult
import com.abhyasmitra.ai.domain.model.JobStatus
import com.abhyasmitra.ai.domain.model.Language
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class ProcessingUiState(
    val jobId: String,
    val status: JobStatus = JobStatus.QUEUED,
    val progress: Int = 0,
    val currentStage: String? = null,
    val documentName: String? = null,
    val error: String? = null,
    val resultError: String? = null,
    val isCancelling: Boolean = false,
    val isLoadingResult: Boolean = false,
    val navigateToResult: Boolean = false,
)

class ProcessingViewModel(
    private val jobId: String,
    private val repository: DocumentRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(ProcessingUiState(jobId = jobId))
    val state: StateFlow<ProcessingUiState> = _state.asStateFlow()

    private var pollJob: Job? = null
    private var language: Language = Language.ENGLISH
    private var consecutiveFailures = 0

    init {
        viewModelScope.launch {
            language = runCatching {
                repository.getDocument(jobId)?.languageRequested ?: settings.currentSettings().language
            }.getOrDefault(settings.settings.first().language)
            _state.update { it.copy(documentName = repository.getDocument(jobId)?.fileName) }
            startPolling()
        }
    }

    fun retryPolling() {
        _state.update { it.copy(error = null) }
        startPolling()
    }

    fun retryLoadResult() {
        _state.update { it.copy(resultError = null) }
        loadResult()
    }

    fun cancelProcessing() {
        if (_state.value.isCancelling) return
        pollJob?.cancel()
        pollJob = null
        viewModelScope.launch {
            _state.update { it.copy(isCancelling = true, error = null) }
            when (val result = repository.cancelJob(jobId)) {
                is ApiResult.Success -> {
                    _state.update {
                        it.copy(
                            isCancelling = false,
                            status = JobStatus.CANCELLED,
                            error = null,
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _state.update {
                        it.copy(
                            isCancelling = false,
                            error = "${result.error.message} The job may still be running on the server.",
                        )
                    }
                    startPolling()
                }
            }
        }
    }

    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = viewModelScope.launch {
            consecutiveFailures = 0
            while (isActive) {
                when (val result = repository.getJobStatus(jobId, language)) {
                    is ApiResult.Success -> {
                        consecutiveFailures = 0
                        val progress = result.data
                        _state.update {
                            it.copy(
                                status = progress.status,
                                progress = progress.progress,
                                currentStage = progress.currentStage,
                                documentName = progress.documentName ?: it.documentName,
                                error = null,
                            )
                        }
                        when (progress.status) {
                            JobStatus.COMPLETED -> {
                                loadResult()
                                return@launch
                            }
                            JobStatus.FAILED -> {
                                _state.update {
                                    it.copy(error = progress.error ?: "Processing failed on the backend.")
                                }
                                return@launch
                            }
                            JobStatus.CANCELLED -> return@launch
                            else -> Unit
                        }
                    }
                    is ApiResult.Failure -> {
                        consecutiveFailures++
                        _state.update { it.copy(error = result.error.message) }
                        if (consecutiveFailures >= 3) return@launch
                    }
                }
                delay(1_500)
            }
        }
    }

    private fun loadResult() {
        if (_state.value.isLoadingResult) return
        viewModelScope.launch {
            _state.update { it.copy(isLoadingResult = true, resultError = null) }
            when (val result = repository.getResult(jobId)) {
                is ApiResult.Success -> {
                    _state.update {
                        it.copy(
                            isLoadingResult = false,
                            navigateToResult = true,
                            progress = 100,
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _state.update {
                        it.copy(
                            isLoadingResult = false,
                            resultError = result.error.message,
                        )
                    }
                }
            }
        }
    }

    override fun onCleared() {
        pollJob?.cancel()
        super.onCleared()
    }
}
