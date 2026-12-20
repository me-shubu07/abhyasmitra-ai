package com.abhyasmitra.ai.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.abhyasmitra.ai.data.prefs.SettingsRepository
import com.abhyasmitra.ai.data.repository.DocumentRepository
import com.abhyasmitra.ai.domain.model.Language
import com.abhyasmitra.ai.domain.model.StudyDocument
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HomeViewModel(
    private val repository: DocumentRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    val recentDocuments: StateFlow<List<StudyDocument>> = repository
        .observeRecentDocuments(3)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val completedCount: StateFlow<Int> = repository
        .observeCompletedCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    init {
        // Best-effort recovery of history saved by the backend (Firebase/local).
        viewModelScope.launch { runCatching { repository.syncHistory() } }
    }

    fun setLanguage(language: Language) {
        viewModelScope.launch { settings.setLanguage(language) }
    }
}
