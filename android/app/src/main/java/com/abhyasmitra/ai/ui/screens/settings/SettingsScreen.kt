package com.abhyasmitra.ai.ui.screens.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.abhyasmitra.ai.BuildConfig
import com.abhyasmitra.ai.data.local.llm.ModelDownloadState
import com.abhyasmitra.ai.domain.model.DeviceCapabilityReport
import com.abhyasmitra.ai.domain.model.Language
import com.abhyasmitra.ai.domain.model.ModelCompatibility
import com.abhyasmitra.ai.domain.model.OnDeviceModelTier
import com.abhyasmitra.ai.domain.model.ProcessingMode
import com.abhyasmitra.ai.domain.model.SummaryLength
import com.abhyasmitra.ai.domain.model.ThemeMode
import com.abhyasmitra.ai.ui.components.AppCard
import com.abhyasmitra.ai.ui.components.DividerLine
import com.abhyasmitra.ai.ui.components.ErrorBanner
import com.abhyasmitra.ai.ui.components.InfoBanner
import com.abhyasmitra.ai.ui.components.LanguageSelector
import com.abhyasmitra.ai.ui.components.ScreenTopBar
import com.abhyasmitra.ai.ui.theme.Success
import java.util.Locale

@Composable
fun SettingsScreen(viewModel: SettingsViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.appSettings.collectAsStateWithLifecycle()
    val modelStates by viewModel.modelStates.collectAsStateWithLifecycle()
    val capabilityReport by viewModel.capabilityReport.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var showClearDialog by remember { mutableStateOf(false) }
    var pendingImportTier by remember { mutableStateOf<OnDeviceModelTier?>(null) }

    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val tier = pendingImportTier
        pendingImportTier = null
        if (uri != null && tier != null) {
            viewModel.importLocalModel(uri, tier)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { snackbar.showSnackbar(it) }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { ScreenTopBar(title = "Settings", subtitle = "On-device AI, language and optional server") },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                SettingsSectionHeader(icon = Icons.Rounded.Tune, title = "Processing mode")
                Spacer(Modifier.height(8.dp))
                AppCard {
                    Text("Where documents are processed", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "On-Device mode runs PDF/DOCX extraction, ML Kit OCR and study generation right on your phone — no server needed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProcessingMode.entries.forEach { mode ->
                            val selected = settings.processingMode == mode
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.setProcessingMode(mode) },
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant,
                                ),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            mode.label,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                            else MaterialTheme.colorScheme.onSurface,
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            mode.hint,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (selected) {
                                        Spacer(Modifier.width(8.dp))
                                        Icon(
                                            Icons.Rounded.CheckCircle,
                                            contentDescription = "Selected",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                SettingsSectionHeader(icon = Icons.Rounded.Memory, title = "On-Device AI")
                Spacer(Modifier.height(8.dp))
                AppCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Device hardware check", style = MaterialTheme.typography.titleSmall)
                            Text(
                                capabilityReport.summaryMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = viewModel::refreshCapabilities) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh device capabilities")
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    InfoBanner(
                        title = "Works offline even without downloading a model",
                        message = "PDF, DOCX and OCR extraction plus the built-in On-Device Study Analyzer always run locally with zero server. " +
                            "Download an optional LiteRT-LM model below on 64-bit ARM phones for richer generative AI offline.",
                    )
                    Spacer(Modifier.height(12.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OnDeviceModelTier.entries.forEach { tier ->
                            val downloadState = modelStates[tier] ?: ModelDownloadState.NotDownloaded(tier)
                            val compat = capabilityReport.tierEvaluations[tier]
                            ModelTierCard(
                                tier = tier,
                                isSelected = settings.onDeviceModelTier == tier,
                                isRecommended = capabilityReport.recommendedTier == tier,
                                downloadState = downloadState,
                                compatibility = compat,
                                onSelect = { viewModel.selectModelTier(tier) },
                                onDownload = { viewModel.downloadModel(tier) },
                                onCancel = viewModel::cancelModelDownload,
                                onDelete = { viewModel.deleteModel(tier) },
                                onImport = {
                                    pendingImportTier = tier
                                    runCatching { modelPicker.launch(arrayOf("*/*")) }
                                },
                            )
                        }
                    }
                }
            }

            item {
                SettingsSectionHeader(icon = Icons.Rounded.Wifi, title = "Optional cloud backend")
                Spacer(Modifier.height(8.dp))
                AppCard {
                    Text(
                        "Server address (optional)",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        if (settings.processingMode == ProcessingMode.ON_DEVICE) {
                            "Not needed in On-Device (Offline) mode. Only configure this if you switch to Cloud Gemini or Auto fallback."
                        } else {
                            "Use 127.0.0.1 for a USB phone (with adb reverse), 10.0.2.2 for the Emulator, or your laptop's Wi-Fi IP."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = state.urlText,
                        onValueChange = viewModel::onUrlChanged,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Flask backend URL") },
                        placeholder = { Text("http://10.0.2.2:5000/") },
                        singleLine = true,
                        isError = state.urlError != null,
                        supportingText = {
                            if (state.urlError != null) {
                                Text(state.urlError!!, color = MaterialTheme.colorScheme.error)
                            } else {
                                Text("HTTP is allowed only in debug builds. Use HTTPS in production.")
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.material3.Button(
                            onClick = viewModel::saveAndTestConnection,
                            enabled = !state.isSaving,
                            modifier = Modifier.height(46.dp),
                            shape = RoundedCornerShape(13.dp),
                        ) {
                            if (state.isSaving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(if (state.isSaving) "Testing…" else "Save & test")
                        }
                        TextButton(
                            onClick = { viewModel.onUrlChanged(com.abhyasmitra.ai.data.prefs.SettingsRepository.USB_PHONE_DEFAULT_URL) },
                            enabled = !state.isSaving,
                        ) {
                            Text("USB phone")
                        }
                        TextButton(
                            onClick = { viewModel.onUrlChanged(BuildConfig.DEFAULT_BASE_URL) },
                            enabled = !state.isSaving,
                        ) {
                            Text("Emulator")
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    ConnectionStatus(state, onRetry = viewModel::saveAndTestConnection)
                }
            }

            item {
                SettingsSectionHeader(icon = Icons.Rounded.Language, title = "Study preferences")
                Spacer(Modifier.height(8.dp))
                AppCard {
                    Text("Output language", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Summaries, questions and revision notes are generated or translated into this language.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    LanguageSelector(
                        selected = settings.language,
                        onSelect = viewModel::setLanguage,
                    )
                    Spacer(Modifier.height(18.dp))
                    Text("Default summary length", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SummaryLength.entries.forEach { length ->
                            val selected = settings.summaryLength == length
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { viewModel.setSummaryLength(length) },
                                shape = RoundedCornerShape(13.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant,
                                ),
                            ) {
                                Column(Modifier.padding(vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        length.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                        else MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        length.hint,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                SettingsSectionHeader(icon = Icons.Rounded.DarkMode, title = "Appearance")
                Spacer(Modifier.height(8.dp))
                AppCard {
                    Text("Theme", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            val selected = settings.themeMode == mode
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { viewModel.setTheme(mode) },
                                shape = RoundedCornerShape(13.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Text(
                                    when (mode) {
                                        ThemeMode.SYSTEM -> "System"
                                        ThemeMode.LIGHT -> "Light"
                                        ThemeMode.DARK -> "Dark"
                                    },
                                    modifier = Modifier.padding(vertical = 11.dp),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            item {
                SettingsSectionHeader(icon = Icons.Rounded.PrivacyTip, title = "Data and privacy")
                Spacer(Modifier.height(8.dp))
                AppCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Clear local history", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Deletes saved results on this phone only.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { showClearDialog = true }) {
                            Text("Clear", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    DividerLine()
                    Spacer(Modifier.height(12.dp))
                    Text(
                        if (settings.processingMode == ProcessingMode.ON_DEVICE) {
                            "In On-Device (Offline) mode, your documents and generated study material stay entirely on your phone. " +
                                "AbhyasMitra AI does not create an account or collect analytics. " +
                                "AI output can contain mistakes — always verify with your textbook."
                        } else {
                            "When using Cloud Gemini (Backend), your document is sent to the server you configure. " +
                                "In On-Device mode, documents stay strictly on your phone. AbhyasMitra AI does not create an " +
                                "account or collect analytics. AI output can contain mistakes — always verify with your textbook."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                SettingsSectionHeader(icon = Icons.Rounded.Info, title = "About")
                Spacer(Modifier.height(8.dp))
                AppCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(44.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.School,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("AbhyasMitra AI", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "AI Document Summarizer · Project B-08",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    AboutRow("Version", BuildConfig.VERSION_NAME)
                    AboutRow("Package", BuildConfig.APPLICATION_ID)
                    AboutRow("Processing", settings.processingMode.label)
                    AboutRow("Cloud URL", settings.baseUrl)
                    AboutRow("Local storage", "Room database on this device")
                }
            }

            item {
                Text(
                    "AbhyasMitra AI · Made for students · English, हिन्दी and मराठी",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear local history?") },
            text = {
                Text(
                    "All saved results on this device will be deleted. Server history and Firebase records " +
                        "are not affected. This cannot be undone."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearLocalHistory()
                        showClearDialog = false
                    }
                ) {
                    Text("Clear", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun SettingsSectionHeader(icon: ImageVector, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            title.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
        )
    }
}

@Composable
private fun ConnectionStatus(state: SettingsUiState, onRetry: () -> Unit) {
    when (val health = state.health) {
        is HealthUiState.Idle -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.CloudOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "Connection not tested yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        is HealthUiState.Loading -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Contacting the backend…", style = MaterialTheme.typography.bodySmall)
            }
        }
        is HealthUiState.Failure -> {
            ErrorBanner(
                message = health.message,
                onRetry = onRetry,
            )
        }
        is HealthUiState.Success -> {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = Success,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Backend connected · v${health.info.version}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    StatusLine(
                        "Storage",
                        if (health.info.firebaseConfigured) "Firebase (${health.info.storageMode})"
                        else "Local mode · Firebase not configured",
                    )
                    StatusLine(
                        "Summarisation model",
                        "${health.info.summarizationModel.ifBlank { "Not configured" }}" +
                            if (health.info.modelsLoaded) " · loaded" else " · loads on first job",
                    )
                    StatusLine(
                        "Question model",
                        health.info.questionModel.ifBlank { "Not configured" },
                    )
                    StatusLine("OCR", if (health.info.ocrAvailable) "Available" else "Tesseract not installed")
                    StatusLine("Translation", if (health.info.translationConfigured) "Configured" else "Disabled")
                    if (health.info.warnings.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        health.info.warnings.forEach { warning ->
                            Text(
                                "• $warning",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Small label/value pair used inside the connection card. */
@Composable
private fun StatusLine(label: String, value: String) {
    Row(Modifier.padding(vertical = 2.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f),
            modifier = Modifier.width(128.dp),
        )
        Text(
            value,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ModelTierCard(
    tier: OnDeviceModelTier,
    isSelected: Boolean,
    isRecommended: Boolean,
    downloadState: ModelDownloadState,
    compatibility: ModelCompatibility?,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onImport: () -> Unit,
) {
    val supported = compatibility?.supported ?: true
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelect() },
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(
            1.dp,
            if (isSelected) MaterialTheme.colorScheme.secondary
            else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            tier.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (isRecommended) {
                            Spacer(Modifier.width(6.dp))
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Text(
                                    "Recommended",
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "~${tier.approximateSizeMb} MB · ${tier.minimumDeviceRamMb / 1000.0} GB+ RAM",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (isSelected) {
                    Icon(
                        Icons.Rounded.CheckCircle,
                        contentDescription = "Selected model",
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                tier.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (compatibility != null && !compatibility.supported && compatibility.reason != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    compatibility.reason,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(10.dp))
            when (downloadState) {
                is ModelDownloadState.Ready -> {
                    val sizeMb = downloadState.sizeBytes / (1024L * 1024L)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = Success,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Downloaded ($sizeMb MB) · Ready offline",
                            style = MaterialTheme.typography.labelSmall,
                            color = Success,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDelete) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.error,
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Delete", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                is ModelDownloadState.Downloading -> {
                    val downloadedMb = downloadState.bytesDownloaded / (1024L * 1024L)
                    val totalMb = (downloadState.totalBytes / (1024L * 1024L)).coerceAtLeast(1L)
                    if (downloadState.totalBytes > 0L) {
                        LinearProgressIndicator(
                            progress = { downloadState.progress },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                String.format(Locale.US, "Downloading %d / %d MB (%.0f%%)", downloadedMb, totalMb, downloadState.progress * 100f),
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onCancel) { Text("Cancel") }
                        }
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Importing ($downloadedMb MB)…",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onCancel) { Text("Cancel") }
                        }
                    }
                }
                is ModelDownloadState.Error -> {
                    Text(
                        downloadState.message,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onDownload,
                            enabled = compatibility?.hasEnoughStorage != false,
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Retry")
                        }
                        OutlinedButton(
                            onClick = onImport,
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Import .litertlm")
                        }
                    }
                }
                is ModelDownloadState.NotDownloaded -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onDownload,
                            enabled = supported,
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Download")
                        }
                        OutlinedButton(
                            onClick = onImport,
                            enabled = supported,
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Import file")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AboutRow(label: String, value: String) {
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(112.dp),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
    }
}
