package com.abhyasmitra.ai.ui.screens.upload

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.abhyasmitra.ai.domain.model.Language
import com.abhyasmitra.ai.domain.model.ProcessingMode
import com.abhyasmitra.ai.domain.model.SummaryLength
import com.abhyasmitra.ai.domain.model.UploadFile
import com.abhyasmitra.ai.ui.components.AppCard
import com.abhyasmitra.ai.ui.components.ErrorBanner
import com.abhyasmitra.ai.ui.components.InfoBanner
import com.abhyasmitra.ai.ui.components.LanguageSelector
import com.abhyasmitra.ai.ui.components.ScreenTopBar
import com.abhyasmitra.ai.ui.components.SecondaryButton

@Composable
fun UploadScreen(
    viewModel: UploadViewModel,
    initialMode: String,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onProcessingStarted: (String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val navigateToJob by viewModel.navigateToJob.collectAsStateWithLifecycle()
    var autoOpenedPicker by rememberSaveable { mutableStateOf(false) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.onFilePicked(uri)
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.onFilePicked(uri)
    }

    fun openSystemPicker() {
        val mimeTypes = when (initialMode) {
            "pdf" -> arrayOf(
                "application/pdf",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            )
            "image" -> arrayOf("image/*")
            else -> arrayOf(
                "application/pdf",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "image/*",
            )
        }
        runCatching { filePicker.launch(mimeTypes) }
    }

    fun openPhotoPicker() {
        runCatching {
            imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }

    LaunchedEffect(initialMode) {
        if (initialMode == "image" && !autoOpenedPicker && state.selectedFile == null) {
            autoOpenedPicker = true
            openPhotoPicker()
        }
    }

    LaunchedEffect(navigateToJob) {
        val jobId = navigateToJob
        if (jobId != null) {
            viewModel.onNavigationHandled()
            onProcessingStarted(jobId)
        }
    }

    BackHandler(enabled = state.isUploading) {
        // An upload is in flight; keep the student on this screen until it completes.
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
        topBar = {
            ScreenTopBar(
                title = "Upload study material",
                subtitle = when (initialMode) {
                    "pdf" -> "PDF or DOCX"
                    "image" -> "Scan or photo of your notes"
                    else -> "PDF, DOCX or image · max 25 MB"
                },
                onBack = { if (!state.isUploading) onBack() },
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.background, shadowElevation = 12.dp) {
                Column(
                    Modifier
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    if (state.isUploading) {
                        val isCloud = state.processingMode == ProcessingMode.CLOUD_BACKEND
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (isCloud) "Uploading your document… keep the app open."
                            else "Starting on-device processing…",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    Button(
                        onClick = viewModel::startProcessing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                        enabled = state.selectedFile != null && !state.isImporting && !state.isUploading,
                        shape = RoundedCornerShape(15.dp),
                    ) {
                        if (state.isUploading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(19.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.width(9.dp))
                            Text(
                                if (state.processingMode == ProcessingMode.CLOUD_BACKEND) "Uploading document…"
                                else "Preparing on-device…"
                            )
                        } else {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(19.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (state.processingMode == ProcessingMode.ON_DEVICE) "Process On Device"
                                else "Start AI Processing"
                            )
                        }
                    }
                    if (state.selectedFile == null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Select a document to continue",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (initialMode == "image") {
                item {
                    InfoBanner(
                        title = "Best results for photos",
                        message = "Place the page flat, use good lighting and avoid shadows. Handwriting recognition works, but quality depends on clarity.",
                    )
                }
            }

            item {
                if (state.selectedFile == null) {
                    FileDropCard(
                        isImporting = state.isImporting,
                        onChooseFile = ::openSystemPicker,
                        onPhotoLibrary = ::openPhotoPicker,
                    )
                } else {
                    SelectedFileCard(
                        file = state.selectedFile!!,
                        isOnDevice = state.processingMode != ProcessingMode.CLOUD_BACKEND,
                        onChangeFile = ::openSystemPicker,
                        onRemove = viewModel::removeFile,
                    )
                }
            }

            if (state.isImporting) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Copying file for processing…", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            state.error?.let { message ->
                item {
                    ErrorBanner(
                        message = message,
                        onDismiss = viewModel::clearError,
                    )
                }
            }

            item {
                AppCard {
                    Text("Output language", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Summary, questions and revision notes will be prepared in this language.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    LanguageSelector(
                        selected = state.language,
                        enabled = !state.isUploading,
                        onSelect = viewModel::setLanguage,
                    )
                }
            }

            item {
                AppCard {
                    Text("Summary length", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(10.dp))
                    SummaryLengthPicker(
                        selected = state.summaryLength,
                        enabled = !state.isUploading,
                        onSelect = viewModel::setSummaryLength,
                    )
                    Spacer(Modifier.height(16.dp))
                    androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(Modifier.height(10.dp))
                    ToggleRow(
                        title = "Generate exam questions",
                        subtitle = "Important, 2-mark and 5-mark questions with answers",
                        checked = state.generateQuestions,
                        enabled = !state.isUploading,
                        onCheckedChange = viewModel::setGenerateQuestions,
                    )
                    Spacer(Modifier.height(4.dp))
                    ToggleRow(
                        title = "Generate MCQs",
                        subtitle = "Practice quiz with answers and explanations",
                        checked = state.generateMcqs,
                        enabled = !state.isUploading,
                        onCheckedChange = viewModel::setGenerateMcqs,
                    )
                }
            }

            if (state.selectedFile != null || state.processingMode != ProcessingMode.CLOUD_BACKEND) {
                item {
                    when {
                        state.processingMode == ProcessingMode.CLOUD_BACKEND -> {
                            InfoBanner(
                                title = "Cloud Backend mode",
                                message = "AI processing runs on your Flask backend. Keep the app open during upload — processing continues on the server.",
                                warning = true,
                            )
                        }
                        state.onDeviceModelReady -> {
                            InfoBanner(
                                title = "On-Device AI ready (Offline)",
                                message = "Your document will be extracted and summarized privately on this phone using ${state.onDeviceModelTier.displayName}. No server or internet needed.",
                            )
                        }
                        state.deviceSupportsOnDeviceAi -> {
                            AppCard(contentPadding = 14.dp) {
                                Text(
                                    "Offline ready · Built-in Study Analyzer",
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "No server is required. Your document will be processed offline using the built-in analyzer. " +
                                        "For richer generative AI offline, download ${state.onDeviceModelTier.displayName} in Settings.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(6.dp))
                                TextButton(onClick = onOpenSettings, contentPadding = PaddingValues(horizontal = 4.dp)) {
                                    Text("Open On-Device AI Settings")
                                }
                            }
                        }
                        else -> {
                            InfoBanner(
                                title = "Offline ready · Built-in Study Analyzer",
                                message = "This device does not support LiteRT-LM models, so AbhyasMitra AI will process your document locally using the built-in Study Analyzer with no server needed.",
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FileDropCard(
    isImporting: Boolean,
    onChooseFile: () -> Unit,
    onPhotoLibrary: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(
            modifier = Modifier.padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(68.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.UploadFile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(30.dp),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("Add your study material", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "PDF, DOCX, JPG, JPEG or PNG\nMaximum 25 MB per document",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = onChooseFile,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                enabled = !isImporting,
                shape = RoundedCornerShape(14.dp),
            ) {
                if (isImporting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Choose file")
                }
            }
            Spacer(Modifier.height(8.dp))
            SecondaryButton(
                label = "Pick from photos",
                onClick = onPhotoLibrary,
                enabled = !isImporting,
                icon = Icons.Rounded.PhotoLibrary,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun SelectedFileCard(
    file: UploadFile,
    isOnDevice: Boolean,
    onChangeFile: () -> Unit,
    onRemove: () -> Unit,
) {
    val icon = if (file.extension in setOf("jpg", "jpeg", "png")) Icons.Rounded.Image else Icons.Rounded.Description
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                shape = RoundedCornerShape(13.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.size(48.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    file.originalName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    "${file.extension.uppercase()} · ${file.readableSize} · ${if (isOnDevice) "Ready on device" else "Ready to upload"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onRemove) {
                Icon(Icons.Rounded.Close, contentDescription = "Remove selected file")
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onChangeFile) { Text("Choose a different file") }
            TextButton(onClick = onRemove) {
                Text("Remove", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun SummaryLengthPicker(
    selected: SummaryLength,
    enabled: Boolean,
    onSelect: (SummaryLength) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SummaryLength.entries.forEach { length ->
            val isSelected = selected == length
            Surface(
                onClick = { onSelect(length) },
                enabled = enabled,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(13.dp),
                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    1.dp,
                    if (isSelected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant,
                ),
            ) {
                Column(
                    Modifier.padding(vertical = 9.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        length.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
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

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}
