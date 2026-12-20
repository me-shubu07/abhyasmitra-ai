package com.abhyasmitra.ai.ui.screens.documents

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.abhyasmitra.ai.data.repository.DocumentRepository
import com.abhyasmitra.ai.domain.model.ApiResult
import com.abhyasmitra.ai.domain.model.StudyDocument
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class DocumentsViewModel(
    private val repository: DocumentRepository,
) : ViewModel() {

    val query = MutableStateFlow("")
    val isSyncing = MutableStateFlow(false)

    private val messages = Channel<String>(Channel.BUFFERED)
    val events = messages.receiveAsFlow()

    val documents: StateFlow<List<StudyDocument>> = combine(
        repository.observeDocuments(),
        query,
    ) { docs, search ->
        if (search.isBlank()) docs else docs.filter { it.fileName.contains(search, ignoreCase = true) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setQuery(value: String) {
        query.value = value
    }

    fun sync() {
        if (isSyncing.value) return
        viewModelScope.launch {
            isSyncing.value = true
            when (val result = repository.syncHistory()) {
                is ApiResult.Success -> {
                    if (result.data > 0) messages.send("${result.data} document(s) loaded from the server.")
                }
                is ApiResult.Failure -> messages.send(result.error.message)
            }
            isSyncing.value = false
        }
    }

    fun delete(jobId: String) {
        viewModelScope.launch {
            when (val result = repository.deleteDocument(jobId)) {
                is ApiResult.Success -> messages.send("Document removed.")
                is ApiResult.Failure -> messages.send(result.error.message)
            }
        }
    }
}
