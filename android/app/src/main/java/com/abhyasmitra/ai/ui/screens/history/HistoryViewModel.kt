package com.abhyasmitra.ai.ui.screens.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.abhyasmitra.ai.data.repository.DocumentRepository
import com.abhyasmitra.ai.domain.model.ApiResult
import com.abhyasmitra.ai.domain.model.StudyDocument
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HistoryViewModel(
    private val repository: DocumentRepository,
) : ViewModel() {

    val documents: StateFlow<List<StudyDocument>> = repository
        .observeHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val isSyncing = MutableStateFlow(false)
    private val messages = Channel<String>(Channel.BUFFERED)
    val events = messages.receiveAsFlow()

    init {
        sync(announceSuccess = false)
    }

    fun sync(announceSuccess: Boolean = true) {
        if (isSyncing.value) return
        viewModelScope.launch {
            isSyncing.value = true
            when (val result = repository.syncHistory()) {
                is ApiResult.Success -> {
                    if (announceSuccess && result.data > 0) {
                        messages.send("${result.data} record(s) synced from the server.")
                    } else if (announceSuccess) {
                        messages.send("History is up to date.")
                    }
                }
                is ApiResult.Failure -> {
                    if (announceSuccess) {
                        messages.send(result.error.message)
                    }
                }
            }
            isSyncing.value = false
        }
    }

    fun delete(jobId: String) {
        viewModelScope.launch {
            when (val result = repository.deleteDocument(jobId)) {
                is ApiResult.Success -> messages.send("History record deleted.")
                is ApiResult.Failure -> messages.send(result.error.message)
            }
        }
    }
}
