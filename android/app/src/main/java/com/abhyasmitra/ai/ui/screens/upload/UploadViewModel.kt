package com.abhyasmitra.ai.ui.screens.upload

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.abhyasmitra.ai.data.file.FileImporter
import com.abhyasmitra.ai.data.local.DeviceCapabilityChecker
import com.abhyasmitra.ai.data.local.llm.ModelManager
import com.abhyasmitra.ai.data.prefs.SettingsRepository
import com.abhyasmitra.ai.data.repository.DocumentRepository
import com.abhyasmitra.ai.domain.model.ApiResult
import com.abhyasmitra.ai.domain.model.FileValidation
import com.abhyasmitra.ai.domain.model.Language
import com.abhyasmitra.ai.domain.model.OnDeviceModelTier
import com.abhyasmitra.ai.domain.model.ProcessingMode
import com.abhyasmitra.ai.domain.model.SummaryLength
import com.abhyasmitra.ai.domain.model.UploadFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UploadUiState(
    val selectedFile: UploadFile? = null,
    val language: Language = Language.ENGLISH,
    val summaryLength: SummaryLength = SummaryLength.MEDIUM,
    val generateQuestions: Boolean = true,
    val generateMcqs: Boolean = true,
    val isImporting: Boolean = false,
    val isUploading: Boolean = false,
    val error: String? = null,
    val importedFilePath: String? = null,
    val processingMode: ProcessingMode = ProcessingMode.ON_DEVICE,
    val onDeviceModelTier: OnDeviceModelTier = OnDeviceModelTier.BALANCED_1_5B,
    val onDeviceModelReady: Boolean = false,
    val deviceSupportsOnDeviceAi: Boolean = true,
)

class UploadViewModel(
    private val repository: DocumentRepository,
    private val settings: SettingsRepository,
    private val fileImporter: FileImporter,
    private val modelManager: ModelManager,
    private val capabilityChecker: DeviceCapabilityChecker,
) : ViewModel() {

    private val _state = MutableStateFlow(UploadUiState())
    val state: StateFlow<UploadUiState> = _state.asStateFlow()

    private val _navigateToJob = MutableStateFlow<String?>(null)
    val navigateToJob: StateFlow<String?> = _navigateToJob.asStateFlow()

    init {
        viewModelScope.launch {
            settings.settings.collect { current ->
                val downloaded = modelManager.downloadedTiers()
                val report = capabilityChecker.inspect(downloaded)
                val ready = downloaded.any { report.tierEvaluations[it]?.supported == true }
                _state.update {
                    it.copy(
                        language = current.language,
                        summaryLength = current.summaryLength,
                        processingMode = current.processingMode,
                        onDeviceModelTier = current.onDeviceModelTier,
                        onDeviceModelReady = ready,
                        deviceSupportsOnDeviceAi = report.recommendedTier != null,
                    )
                }
            }
        }
        viewModelScope.launch {
            modelManager.states.collect {
                val downloaded = modelManager.downloadedTiers()
                val report = capabilityChecker.inspect(downloaded)
                val ready = downloaded.any { report.tierEvaluations[it]?.supported == true }
                _state.update {
                    it.copy(
                        onDeviceModelReady = ready,
                        deviceSupportsOnDeviceAi = report.recommendedTier != null,
                    )
                }
            }
        }
    }

    fun onFilePicked(uri: android.net.Uri) {
        viewModelScope.launch {
            _state.update { it.copy(isImporting = true, error = null) }
            when (val result = fileImporter.import(uri)) {
                is FileValidation.Valid -> _state.update {
                    it.copy(selectedFile = result.file, isImporting = false, error = null)
                }
                is FileValidation.Invalid -> _state.update {
                    it.copy(isImporting = false, error = result.reason)
                }
            }
        }
    }

    fun removeFile() {
        _state.update { it.copy(selectedFile = null) }
    }

    fun setLanguage(language: Language) {
        _state.update { it.copy(language = language) }
        viewModelScope.launch { settings.setLanguage(language) }
    }

    fun setSummaryLength(length: SummaryLength) {
        _state.update { it.copy(summaryLength = length) }
        viewModelScope.launch { settings.setSummaryLength(length) }
    }

    fun setGenerateQuestions(value: Boolean) {
        _state.update { it.copy(generateQuestions = value) }
    }

    fun setGenerateMcqs(value: Boolean) {
        _state.update { it.copy(generateMcqs = value) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    fun startProcessing() {
        val current = _state.value
        val file = current.selectedFile
        if (file == null) {
            _state.update { it.copy(error = "Choose a document before starting.") }
            return
        }
        if (!file.file.exists() || file.file.length() == 0L) {
            _state.update {
                it.copy(error = "The selected file is no longer available. Please pick it again.")
            }
            return
        }
        if (current.isUploading) return

        viewModelScope.launch {
            _state.update { it.copy(isUploading = true, error = null) }
            when (
                val result = repository.createJob(
                    file = file,
                    language = current.language,
                    summaryLength = current.summaryLength,
                    generateQuestions = current.generateQuestions,
                    generateMcqs = current.generateMcqs,
                )
            ) {
                is ApiResult.Success -> {
                    _state.update { it.copy(isUploading = false, error = null) }
                    _navigateToJob.value = result.data.jobId
                }
                is ApiResult.Failure -> {
                    _state.update { it.copy(isUploading = false, error = result.error.message) }
                }
            }
        }
    }

    fun onNavigationHandled() {
        _navigateToJob.value = null
    }

    override fun onCleared() {
        super.onCleared()
        _state.value.selectedFile?.let { selected ->
            // Cache copy is safe to remove once the job has started; keep it on failure
            // so the student can retry without picking the file again.
            if (_state.value.isUploading.not() && _navigateToJob.value != null) {
                selected.file.delete()
            }
        }
    }
}
