package com.abhyasmitra.ai.ui.screens.result

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.abhyasmitra.ai.data.repository.DocumentRepository
import com.abhyasmitra.ai.domain.model.ApiResult
import com.abhyasmitra.ai.domain.model.Language
import com.abhyasmitra.ai.domain.model.StudyResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class ResultUiState(
    val isLoading: Boolean = true,
    val result: StudyResult? = null,
    val loadError: String? = null,
    val isTranslating: Boolean = false,
    val translationError: String? = null,
    val isDownloadingAudio: Boolean = false,
    val audioFile: File? = null,
)

class ResultViewModel(
    private val jobId: String,
    private val repository: DocumentRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(ResultUiState())
    val state: StateFlow<ResultUiState> = _state.asStateFlow()

    private val messages = Channel<String>(Channel.BUFFERED)
    val events = messages.receiveAsFlow()

    init {
        load(forceRefresh = false)
    }

    fun load(forceRefresh: Boolean = false) {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, loadError = null) }
            when (val result = repository.getResult(jobId, forceRefresh)) {
                is ApiResult.Success -> {
                    _state.update { it.copy(isLoading = false, result = result.data, loadError = null) }
                }
                is ApiResult.Failure -> {
                    _state.update { it.copy(isLoading = false, loadError = result.error.message) }
                }
            }
        }
    }

    fun translate(language: Language) {
        val current = _state.value.result ?: return
        if (_state.value.isTranslating) return
        if (current.document.languageActual == language &&
            current.document.translationStatus != "failed"
        ) {
            viewModelScope.launch {
                messages.send("This material is already in ${language.displayName}.")
            }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isTranslating = true, translationError = null) }
            when (val result = repository.translateResult(jobId, language)) {
                is ApiResult.Success -> {
                    _state.update {
                        it.copy(isLoading = false, result = result.data, isTranslating = false)
                    }
                    val note = if (result.data.document.languageActual != language) {
                        "Translation could not be completed. Showing ${result.data.document.languageActual.displayName} content."
                    } else {
                        "Translated to ${language.displayName}."
                    }
                    messages.send(note)
                }
                is ApiResult.Failure -> {
                    _state.update {
                        it.copy(isTranslating = false, translationError = result.error.message)
                    }
                }
            }
        }
    }

    fun clearTranslationError() {
        _state.update { it.copy(translationError = null) }
    }

    /** Downloads the backend gTTS audio into the app cache; the UI offers a share/save sheet. */
    fun downloadAudio(cacheDirPath: String) {
        val result = _state.value.result ?: return
        if (_state.value.isDownloadingAudio) return
        viewModelScope.launch {
            _state.update { it.copy(isDownloadingAudio = true) }
            when (val response = repository.downloadAudio(jobId, result.document.languageActual)) {
                is ApiResult.Success -> {
                    val file = withContext(Dispatchers.IO) {
                        runCatching {
                            val directory = File(cacheDirPath, "exports").apply { mkdirs() }
                            File(directory, "AbhyasMitra_Audio_${System.currentTimeMillis()}.mp3")
                                .also { it.writeBytes(response.data) }
                        }.getOrNull()
                    }
                    if (file == null) {
                        _state.update { it.copy(isDownloadingAudio = false) }
                        messages.send("The audio was downloaded but could not be saved to the cache.")
                    } else {
                        _state.update { it.copy(isDownloadingAudio = false, audioFile = file) }
                        messages.send("Audio ready. Choose where to save it.")
                    }
                }
                is ApiResult.Failure -> {
                    _state.update { it.copy(isDownloadingAudio = false) }
                    messages.send(response.error.message)
                }
            }
        }
    }

    fun clearAudioFile() {
        _state.update { it.copy(audioFile = null) }
    }
}
