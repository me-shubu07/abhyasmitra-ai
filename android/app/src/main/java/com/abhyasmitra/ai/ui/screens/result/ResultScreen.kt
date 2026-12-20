package com.abhyasmitra.ai.ui.screens.result

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.QuestionAnswer
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.abhyasmitra.ai.domain.model.Language
import com.abhyasmitra.ai.domain.model.StudyResult
import com.abhyasmitra.ai.ui.components.EmptyState
import com.abhyasmitra.ai.ui.components.ErrorBanner
import com.abhyasmitra.ai.ui.components.InfoBanner
import com.abhyasmitra.ai.ui.components.LanguageSelector
import com.abhyasmitra.ai.ui.components.LoadingPane
import com.abhyasmitra.ai.ui.components.ScreenTopBar
import com.abhyasmitra.ai.util.ShareUtils
import com.abhyasmitra.ai.util.TtsManager
import com.abhyasmitra.ai.util.TtsState
import kotlinx.coroutines.launch

private enum class ResultTab(val label: String, val icon: ImageVector) {
    SUMMARY("Summary", Icons.Rounded.Article),
    QUESTIONS("Questions", Icons.Rounded.QuestionAnswer),
    MCQS("MCQs", Icons.Rounded.Quiz),
    REVISION("Revision", Icons.Rounded.MenuBook),
}

@Composable
fun ResultScreen(
    viewModel: ResultViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    val saveableStateHolder = rememberSaveableStateHolder()
    val context = LocalContext.current

    var ttsState by remember { mutableStateOf<TtsState>(TtsState.Idle) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val ttsManager = remember {
        TtsManager(context.applicationContext) { newState ->
            mainHandler.post { ttsState = newState }
        }
    }
    DisposableEffect(Unit) {
        onDispose { ttsManager.shutdown() }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { message -> snackbar.showSnackbar(message) }
    }

    LaunchedEffect(state.audioFile) {
        val file = state.audioFile
        if (file != null) {
            runCatching {
                ShareUtils.shareFile(context, file, "audio/mpeg", "AbhyasMitra AI audio summary")
            }.onFailure {
                snackbar.showSnackbar("Could not open the share sheet for the audio file.")
            }
            viewModel.clearAudioFile()
        }
    }

    val result = state.result
    val resultTabs = ResultTab.entries

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            ScreenTopBar(
                title = result?.document?.fileName ?: "Study material",
                subtitle = result?.let {
                    "${it.document.languageActual.displayName} · ${it.document.fileType.uppercase()} · " +
                        "${it.document.pagesProcessed} page(s)"
                } ?: "AbhyasMitra AI",
                onBack = onBack,
                actions = {
                    if (result != null) {
                        IconButton(onClick = { showLanguageDialog = true }) {
                            Icon(Icons.Rounded.Translate, contentDescription = "Change language")
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            if (result != null) {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    if (result.document.translationFallback) {
                        InfoBanner(
                            title = "Showing ${result.document.languageActual.displayName} content",
                            message = result.document.warnings.firstOrNull()
                                ?: "Translation to ${result.document.languageRequested.displayName} was not available. " +
                                "The original content is shown instead.",
                            warning = true,
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                    if (state.translationError != null) {
                        ErrorBanner(
                            message = state.translationError!!,
                            onDismiss = viewModel::clearTranslationError,
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                    if (state.isTranslating) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "Translating the entire study material…",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }
            when {
                state.isLoading && result == null -> {
                    LoadingPane("Loading your study material…")
                }
                result == null -> {
                    EmptyState(
                        icon = Icons.Rounded.CloudOff,
                        title = "Could not load this result",
                        message = state.loadError ?: "The result may still be processing on the server.",
                        actionLabel = "Try again",
                        onAction = { viewModel.load(forceRefresh = true) },
                    )
                }
                else -> {
                    ResultTabBar(
                        selected = resultTabs[selectedTab],
                        onSelect = { selectedTab = resultTabs.indexOf(it) },
                    )
                    Box(Modifier.weight(1f)) {
                        saveableStateHolder.SaveableStateProvider(resultTabs[selectedTab].name) {
                            when (resultTabs[selectedTab]) {
                                ResultTab.SUMMARY -> SummaryTab(
                                    result = result,
                                    ttsState = ttsState,
                                    isTranslating = state.isTranslating,
                                    isDownloadingAudio = state.isDownloadingAudio,
                                    onListen = {
                                        ttsManager.speak(
                                            com.abhyasmitra.ai.util.StudyMaterialFormatter.ttsText(result),
                                            result.document.languageActual,
                                        )
                                    },
                                    onStop = ttsManager::stop,
                                    onChangeLanguage = { showLanguageDialog = true },
                                    onDownloadAudio = { viewModel.downloadAudio(context.cacheDir.absolutePath) },
                                    onMessage = { message ->
                                        scope.launch { snackbar.showSnackbar(message) }
                                    },
                                )
                                ResultTab.QUESTIONS -> QuestionsTab(
                                    result = result,
                                    onMessage = { message ->
                                        scope.launch { snackbar.showSnackbar(message) }
                                    },
                                )
                                ResultTab.MCQS -> McqTab(
                                    result = result,
                                    onMessage = { message ->
                                        scope.launch { snackbar.showSnackbar(message) }
                                    },
                                )
                                ResultTab.REVISION -> RevisionTab(
                                    result = result,
                                    onMessage = { message ->
                                        scope.launch { snackbar.showSnackbar(message) }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLanguageDialog && result != null) {
        var selectedLanguage by remember(result.document.languageActual) {
            mutableStateOf(result.document.languageActual)
        }
        AlertDialog(
            onDismissRequest = { if (!state.isTranslating) showLanguageDialog = false },
            title = { Text("Change output language") },
            text = {
                Column {
                    Text(
                        if (result.jobId.startsWith("local_")) {
                            "Translates this study pack on-device using your downloaded LiteRT-LM model (Settings → On-Device AI)."
                        } else {
                            "The backend re-translates the summary, questions, MCQs and revision material. " +
                                "This needs the original job to still be available on the server."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(14.dp))
                    LanguageSelector(
                        selected = selectedLanguage,
                        enabled = !state.isTranslating,
                        onSelect = { selectedLanguage = it },
                    )
                    if (state.translationError != null) {
                        Spacer(Modifier.height(12.dp))
                        ErrorBanner(
                            message = state.translationError!!,
                            onDismiss = viewModel::clearTranslationError,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.translate(selectedLanguage)
                        showLanguageDialog = false
                    },
                    enabled = !state.isTranslating,
                ) {
                    if (state.isTranslating) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Text("Translate")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showLanguageDialog = false },
                    enabled = !state.isTranslating,
                ) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun ResultTabBar(selected: ResultTab, onSelect: (ResultTab) -> Unit) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ResultTab.entries.forEach { tab ->
                val active = tab == selected
                Surface(
                    onClick = { onSelect(tab) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    color = if (active) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            tab.icon,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp),
                            tint = if (active) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            tab.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}
