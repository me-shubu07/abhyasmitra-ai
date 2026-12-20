package com.abhyasmitra.ai.ui.screens.processing

import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.abhyasmitra.ai.domain.model.JobStatus
import com.abhyasmitra.ai.domain.model.ProcessingStage
import com.abhyasmitra.ai.ui.components.AppCard
import com.abhyasmitra.ai.ui.components.ErrorBanner
import com.abhyasmitra.ai.ui.components.ScreenTopBar

@Composable
fun ProcessingScreen(
    viewModel: ProcessingViewModel,
    onOpenResult: (String) -> Unit,
    onBackToUpload: () -> Unit,
    onExitToHome: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showLeaveDialog by remember { mutableStateOf(false) }
    var showCancelDialog by remember { mutableStateOf(false) }

    val isActive = state.status == JobStatus.PROCESSING || state.status == JobStatus.QUEUED
    val isCompleted = state.status == JobStatus.COMPLETED
    val isLocal = state.jobId.startsWith("local_")

    LaunchedEffect(state.navigateToResult) {
        if (state.navigateToResult) onOpenResult(state.jobId)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
        topBar = {
            ScreenTopBar(
                title = "Processing",
                subtitle = if (state.documentName != null) "AbhyasMitra AI is reading your notes" else "Preparing your study material",
                onBack = {
                    if (isActive) showLeaveDialog = true else onBackToUpload()
                },
                actions = {
                    if (!isActive) {
                        IconButton(onClick = onExitToHome) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close")
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (isActive) {
                Surface(color = MaterialTheme.colorScheme.background, shadowElevation = 12.dp) {
                    Column(
                        Modifier
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                    ) {
                        OutlinedButton(
                            onClick = { showCancelDialog = true },
                            enabled = !state.isCancelling,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            if (state.isCancelling) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Cancelling…")
                            } else {
                                Icon(
                                    Icons.Rounded.Cancel,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.error,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Cancel processing", color = MaterialTheme.colorScheme.error)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (isLocal) "Processing locally on your phone. Keep the app open until finished."
                            else "The job runs on your backend. You may also leave and return from History.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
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
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                AppCard(contentPadding = 14.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(42.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.Description,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(21.dp),
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                state.documentName ?: "Your document",
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                if (isCompleted) "Study material ready" else "Job ID ${state.jobId.take(8)}…",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            when {
                state.status == JobStatus.FAILED -> {
                    item {
                        FailureCard(
                            message = state.error ?: if (isLocal) "On-device processing could not finish this document." else "The backend could not process this document.",
                            onTryAgain = onBackToUpload,
                            onHome = onExitToHome,
                        )
                    }
                }
                state.status == JobStatus.CANCELLED -> {
                    item {
                        CancelledCard(
                            onTryAgain = onBackToUpload,
                            onHome = onExitToHome,
                        )
                    }
                }
                else -> {
                    item {
                        ProgressCard(state)
                    }
                    item {
                        AppCard {
                            Text("Processing timeline", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(14.dp))
                            ProcessingTimeline(state)
                        }
                    }
                    if (state.error != null && state.status == JobStatus.PROCESSING) {
                        item {
                            ErrorBanner(
                                message = state.error!!,
                                onRetry = viewModel::retryPolling,
                            )
                        }
                    }
                    if (state.resultError != null) {
                        item {
                            ErrorBanner(
                                message = state.resultError!!,
                                onRetry = viewModel::retryLoadResult,
                            )
                        }
                    }
                    if (state.isLoadingResult) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    Modifier.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        "Saving your study material…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLeaveDialog) {
        AlertDialog(
            onDismissRequest = { showLeaveDialog = false },
            title = { Text("Leave this screen?") },
            text = {
                Text(
                    if (isLocal) {
                        "On-device processing will keep running while the app stays open. When it finishes, the result will appear in History and Documents."
                    } else {
                        "Processing will continue on the server. When it finishes, the result will appear in History " +
                            "after you sync. You can also cancel the job first."
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLeaveDialog = false
                        onExitToHome()
                    }
                ) { Text("Leave") }
            },
            dismissButton = {
                TextButton(onClick = { showLeaveDialog = false }) { Text("Keep waiting") }
            },
        )
    }

    if (showCancelDialog) {
        AlertDialog(
            onDismissRequest = { showCancelDialog = false },
            title = { Text("Cancel processing?") },
            text = {
                Text(
                    if (isLocal) {
                        "On-device processing will stop immediately. Partial results will not be saved."
                    } else {
                        "The backend will stop at the next safe checkpoint. Partial results will not be saved. " +
                            "You can upload the document again later."
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showCancelDialog = false
                        viewModel.cancelProcessing()
                    }
                ) { Text("Cancel job", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showCancelDialog = false }) { Text("Continue processing") }
            },
        )
    }
}

@Composable
private fun ProgressCard(state: ProcessingUiState) {
    val isLocal = state.jobId.startsWith("local_")
    val stage = ProcessingStage.fromKey(state.currentStage)
    val animatedProgress by animateFloatAsState(
        targetValue = state.progress.coerceIn(0, 100) / 100f,
        label = "jobProgress",
    )
    val title = when {
        state.status == JobStatus.COMPLETED -> "Finalising your study material"
        state.status == JobStatus.QUEUED -> if (isLocal) "Preparing on-device processor" else "Waiting for an AI worker"
        stage != null -> stage.title
        else -> "Working on your notes"
    }
    val description = when {
        state.status == JobStatus.QUEUED -> if (isLocal) {
            "Extracting and preparing your document locally on this device."
        } else {
            "The backend queued this document. Large models load on first use."
        }
        state.status == JobStatus.COMPLETED -> "Saving the generated summary, questions and revision notes."
        stage != null -> stage.description
        else -> "This can take a moment for longer documents."
    }
    AppCard(contentPadding = 20.dp, containerColor = MaterialTheme.colorScheme.primary) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${state.progress}%",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onPrimary,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.weight(1f))
            OrbitalIndicator()
        }
        Spacer(Modifier.height(6.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onPrimary,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.72f),
        )
        Spacer(Modifier.height(16.dp))
        LinearProgressIndicator(
            progress = { animatedProgress },
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp),
            color = MaterialTheme.colorScheme.secondary,
            trackColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.16f),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            if (isLocal) "Running locally on your device — no server connection required."
            else "Progress is reported by the backend — no simulated percentages.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.55f),
        )
    }
}

@Composable
private fun OrbitalIndicator() {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.10f),
        modifier = Modifier.size(46.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                modifier = Modifier.size(26.dp),
                strokeWidth = 2.5.dp,
                color = MaterialTheme.colorScheme.secondary,
            )
        }
    }
}

@Composable
private fun ProcessingTimeline(state: ProcessingUiState) {
    val steps = ProcessingStage.visibleSteps
    val stageIndex = ProcessingStage.fromKey(state.currentStage)?.let { steps.indexOf(it) } ?: -1
    val activeIndex = when {
        state.status == JobStatus.COMPLETED -> steps.size
        stageIndex >= 0 -> stageIndex
        state.progress >= 100 -> steps.size
        else -> -1
    }
    Column {
        steps.forEachIndexed { index, step ->
            val done = index < activeIndex
            val active = index == activeIndex && state.status != JobStatus.COMPLETED
            val dotColor = when {
                done -> MaterialTheme.colorScheme.secondary
                active -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.surfaceVariant
            }
            val contentColor = when {
                done || active -> MaterialTheme.colorScheme.onSurface
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Row {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(shape = CircleShape, color = dotColor, modifier = Modifier.size(26.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            when {
                                done -> Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondary,
                                    modifier = Modifier.size(17.dp),
                                )
                                active -> CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                else -> Box(
                                    Modifier
                                        .size(7.dp)
                                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), CircleShape)
                                )
                            }
                        }
                    }
                    if (index != steps.lastIndex) {
                        Box(
                            Modifier
                                .width(2.dp)
                                .height(28.dp)
                                .background(
                                    if (done) MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                                    else MaterialTheme.colorScheme.outlineVariant
                                )
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.padding(top = 2.dp, bottom = if (index == steps.lastIndex) 0.dp else 6.dp)) {
                    Text(
                        step.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = contentColor,
                    )
                    Text(
                        step.description,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun FailureCard(message: String, onTryAgain: () -> Unit, onHome: () -> Unit) {
    AppCard {
        Row(verticalAlignment = Alignment.Top) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.size(42.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text("Processing failed", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = onTryAgain,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(13.dp),
        ) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Try another upload")
        }
        Spacer(Modifier.height(6.dp))
        TextButton(onClick = onHome, modifier = Modifier.fillMaxWidth()) {
            Text("Back to home")
        }
    }
}

@Composable
private fun CancelledCard(onTryAgain: () -> Unit, onHome: () -> Unit) {
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.size(42.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.HourglassEmpty,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text("Processing cancelled", style = MaterialTheme.typography.titleMedium)
                Text(
                    "The job was stopped. You can upload the document again whenever you are ready.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = onTryAgain,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(13.dp),
        ) {
            Text("Upload again")
        }
        Spacer(Modifier.height(6.dp))
        TextButton(onClick = onHome, modifier = Modifier.fillMaxWidth()) {
            Text("Back to home")
        }
    }
}
