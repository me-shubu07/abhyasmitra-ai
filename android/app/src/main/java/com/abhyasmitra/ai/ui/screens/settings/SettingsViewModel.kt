package com.abhyasmitra.ai.ui.screens.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.abhyasmitra.ai.data.local.DeviceCapabilityChecker
import com.abhyasmitra.ai.data.local.llm.ModelDownloadState
import com.abhyasmitra.ai.data.local.llm.ModelManager
import com.abhyasmitra.ai.data.prefs.SettingsRepository
import com.abhyasmitra.ai.data.remote.ApiClient
import com.abhyasmitra.ai.data.repository.DocumentRepository
import com.abhyasmitra.ai.domain.model.ApiResult
import com.abhyasmitra.ai.domain.model.AppSettings
import com.abhyasmitra.ai.domain.model.DeviceCapabilityReport
import com.abhyasmitra.ai.domain.model.HealthInfo
import com.abhyasmitra.ai.domain.model.Language
import com.abhyasmitra.ai.domain.model.OnDeviceModelTier
import com.abhyasmitra.ai.domain.model.ProcessingMode
import com.abhyasmitra.ai.domain.model.SummaryLength
import com.abhyasmitra.ai.domain.model.ThemeMode
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface HealthUiState {
    data object Idle : HealthUiState
    data object Loading : HealthUiState
    data class Success(val info: HealthInfo, val checkedUrl: String) : HealthUiState
    data class Failure(val message: String) : HealthUiState
}

data class SettingsUiState(
    val urlText: String = "",
    val urlError: String? = null,
    val health: HealthUiState = HealthUiState.Idle,
    val isSaving: Boolean = false,
)

class SettingsViewModel(
    private val repository: DocumentRepository,
    private val settings: SettingsRepository,
    private val modelManager: ModelManager,
    private val capabilityChecker: DeviceCapabilityChecker,
) : ViewModel() {

    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    val appSettings: StateFlow<AppSettings> = settings.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings.DEFAULT)

    val modelStates: StateFlow<Map<OnDeviceModelTier, ModelDownloadState>> = modelManager.states

    private val _capabilityReport = MutableStateFlow(
        capabilityChecker.inspect(modelManager.downloadedTiers())
    )
    val capabilityReport: StateFlow<DeviceCapabilityReport> = _capabilityReport.asStateFlow()

    private val messages = Channel<String>(Channel.BUFFERED)
    val events = messages.receiveAsFlow()

    init {
        viewModelScope.launch {
            _state.update { it.copy(urlText = settings.currentSettings().baseUrl) }
        }
        viewModelScope.launch {
            modelManager.states.collect {
                _capabilityReport.value = capabilityChecker.inspect(modelManager.downloadedTiers())
            }
        }
    }

    fun setProcessingMode(mode: ProcessingMode) {
        viewModelScope.launch {
            settings.setProcessingMode(mode)
            messages.send("Processing mode set to ${mode.label}.")
        }
    }

    fun selectModelTier(tier: OnDeviceModelTier) {
        viewModelScope.launch {
            settings.setOnDeviceModelTier(tier)
        }
    }

    fun downloadModel(tier: OnDeviceModelTier) {
        viewModelScope.launch { settings.setOnDeviceModelTier(tier) }
        modelManager.startDownload(tier)
    }

    fun cancelModelDownload() {
        modelManager.cancelDownload()
    }

    fun deleteModel(tier: OnDeviceModelTier) {
        viewModelScope.launch {
            modelManager.deleteModel(tier)
            messages.send("Deleted ${tier.displayName} from device storage.")
        }
    }

    fun importLocalModel(uri: Uri, tier: OnDeviceModelTier) {
        viewModelScope.launch {
            settings.setOnDeviceModelTier(tier)
            val outcome = modelManager.importLocalModel(uri, tier)
            if (outcome.isSuccess) {
                messages.send("${tier.displayName} imported for offline AI.")
            } else {
                messages.send(outcome.exceptionOrNull()?.message ?: "Could not import model file.")
            }
        }
    }

    fun refreshCapabilities() {
        modelManager.refreshStates()
        _capabilityReport.value = capabilityChecker.inspect(modelManager.downloadedTiers())
    }

    fun onUrlChanged(value: String) {
        _state.update { it.copy(urlText = value, urlError = null) }
    }

    fun saveAndTestConnection() {
        val raw = _state.value.urlText.trim()
        val candidate = if (raw.isNotEmpty() && !raw.contains("://")) "http://$raw" else raw
        val validationError = ApiClient.validateBaseUrl(candidate)
        if (validationError != null) {
            _state.update { it.copy(urlError = validationError) }
            return
        }
        val normalized = ApiClient.normalizeBaseUrl(candidate)
        viewModelScope.launch {
            _state.update {
                it.copy(
                    isSaving = true,
                    urlError = null,
                    health = HealthUiState.Loading,
                    urlText = normalized,
                )
            }
            settings.setBaseUrl(normalized)
            when (val result = repository.checkHealth(normalized)) {
                is ApiResult.Success -> {
                    _state.update {
                        it.copy(
                            isSaving = false,
                            health = HealthUiState.Success(result.data, normalized),
                        )
                    }
                    val suffix = if (result.data.modelsLoaded) {
                        " AI models are loaded."
                    } else {
                        " Gemini/cloud backend ready."
                    }
                    messages.send("Connected to the backend.$suffix")
                }
                is ApiResult.Failure -> {
                    _state.update {
                        it.copy(
                            isSaving = false,
                            health = HealthUiState.Failure(result.error.message),
                        )
                    }
                    messages.send(result.error.message)
                }
            }
        }
    }

    fun setLanguage(language: Language) {
        viewModelScope.launch { settings.setLanguage(language) }
    }

    fun setTheme(mode: ThemeMode) {
        viewModelScope.launch { settings.setThemeMode(mode) }
    }

    fun setSummaryLength(length: SummaryLength) {
        viewModelScope.launch { settings.setSummaryLength(length) }
    }

    fun clearLocalHistory() {
        viewModelScope.launch {
            repository.clearLocalHistory()
            messages.send("Local history cleared. Server/Firebase records were not changed.")
        }
    }
}
