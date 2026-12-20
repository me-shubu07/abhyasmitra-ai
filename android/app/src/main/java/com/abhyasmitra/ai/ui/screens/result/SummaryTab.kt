package com.abhyasmitra.ai.ui.screens.result

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abhyasmitra.ai.data.remote.dto.parseIsoMillis
import com.abhyasmitra.ai.domain.model.StudyResult
import com.abhyasmitra.ai.ui.components.AppCard
import com.abhyasmitra.ai.ui.components.InfoBanner
import com.abhyasmitra.ai.ui.components.PrimaryButton
import com.abhyasmitra.ai.ui.components.SecondaryButton
import com.abhyasmitra.ai.ui.theme.Teal
import com.abhyasmitra.ai.util.DateFormatter
import com.abhyasmitra.ai.util.PdfExporter
import com.abhyasmitra.ai.util.ShareUtils
import com.abhyasmitra.ai.util.StudyMaterialFormatter
import com.abhyasmitra.ai.util.TtsState
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SummaryTab(
    result: StudyResult,
    ttsState: TtsState,
    isTranslating: Boolean,
    isDownloadingAudio: Boolean,
    onListen: () -> Unit,
    onStop: () -> Unit,
    onChangeLanguage: () -> Unit,
    onDownloadAudio: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val exporter = remember { PdfExporter(context.applicationContext) }
    var pendingPdf by remember { mutableStateOf<File?>(null) }
    var isPreparingPdf by remember { mutableStateOf(false) }

    val savePdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val file = pendingPdf
        pendingPdf = null
        if (uri == null || file == null) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = exporter.writeToUri(file, uri)
            onMessage(if (saved) "PDF saved successfully." else "Could not save the PDF to that location.")
        }
    }

    fun preparePdf(share: Boolean) {
        if (isPreparingPdf) return
        scope.launch {
            isPreparingPdf = true
            runCatching { exporter.export(result) }
                .onSuccess { file ->
                    if (share) {
                        runCatching {
                            ShareUtils.shareFile(context, file, "application/pdf", "AbhyasMitra AI study material")
                        }.onFailure { onMessage("Could not open the share sheet for the PDF.") }
                    } else {
                        pendingPdf = file
                        savePdfLauncher.launch(exporter.suggestedFileName(result))
                    }
                }
                .onFailure { throwable ->
                    onMessage(throwable.message ?: "PDF generation failed.")
                }
            isPreparingPdf = false
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            AppCard(contentPadding = 20.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "AI SUMMARY",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                    )
                    Spacer(Modifier.weight(1f))
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            result.document.languageActual.displayName,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                StructuredSummary(result.summary.text)
                if (result.summary.keyConcepts.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "IMPORTANT CONCEPTS",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        result.summary.keyConcepts.forEach { concept ->
                            Surface(
                                shape = RoundedCornerShape(9.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Text(
                                    concept,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            AppCard {
                val isSpeaking = ttsState is TtsState.Speaking
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { if (isSpeaking) onStop() else onListen() },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        shape = RoundedCornerShape(13.dp),
                    ) {
                        Icon(
                            if (isSpeaking) Icons.Rounded.StopCircle else Icons.Rounded.VolumeUp,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(if (isSpeaking) "Stop" else "Listen")
                    }
                    SecondaryButton(
                        label = "Language",
                        onClick = onChangeLanguage,
                        icon = Icons.Rounded.Translate,
                        enabled = !isTranslating,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (isTranslating) {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton(
                        label = "Copy",
                        onClick = {
                            ShareUtils.copyToClipboard(
                                context,
                                StudyMaterialFormatter.summary(result),
                                "AbhyasMitra summary",
                            )
                            onMessage("Summary copied.")
                        },
                        icon = Icons.Rounded.ContentCopy,
                        modifier = Modifier.weight(1f),
                    )
                    SecondaryButton(
                        label = "Share",
                        onClick = {
                            ShareUtils.shareText(
                                context,
                                "AbhyasMitra AI summary",
                                StudyMaterialFormatter.summary(result),
                            )
                        },
                        icon = Icons.Rounded.Share,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton(
                        label = if (isPreparingPdf) "Preparing…" else "Save PDF",
                        onClick = { preparePdf(share = false) },
                        icon = Icons.Rounded.PictureAsPdf,
                        enabled = !isPreparingPdf,
                        modifier = Modifier.weight(1f),
                    )
                    SecondaryButton(
                        label = "Share PDF",
                        onClick = { preparePdf(share = true) },
                        icon = Icons.Rounded.Share,
                        enabled = !isPreparingPdf,
                        modifier = Modifier.weight(1f),
                    )
                }
                val isLocal = result.jobId.startsWith("local_")
                if (!isLocal) {
                    Spacer(Modifier.height(8.dp))
                    TextButton(
                        onClick = onDownloadAudio,
                        enabled = !isDownloadingAudio,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (isDownloadingAudio) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(7.dp))
                            Text("Preparing audio…")
                        } else {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Download audio summary (MP3)")
                        }
                    }
                } else {
                    Spacer(Modifier.height(8.dp))
                }
                Text(
                    if (isLocal) {
                        "Listen uses your device's ${result.document.languageActual.displayName} text-to-speech voice completely offline."
                    } else {
                        "Listen uses your device's ${result.document.languageActual.displayName} voice. " +
                            "The MP3 is generated by the backend with gTTS and requires internet."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                when (ttsState) {
                    is TtsState.Unavailable -> {
                        Spacer(Modifier.height(10.dp))
                        InfoBanner(title = "Voice unavailable", message = ttsState.message, warning = true)
                    }
                    is TtsState.Error -> {
                        Spacer(Modifier.height(10.dp))
                        InfoBanner(title = "Audio problem", message = ttsState.message, warning = true)
                    }
                    else -> Unit
                }
            }
        }

        item {
            AppCard {
                Text("Document details", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(10.dp))
                DetailRow("Original file", result.document.fileName)
                DetailRow("Type", result.document.fileType.uppercase())
                DetailRow("Pages processed", result.document.pagesProcessed.toString())
                DetailRow("Characters read", String.format("%,d", result.document.charactersExtracted))
                DetailRow("OCR used", if (result.document.ocrUsed) "Yes (scanned pages)" else "No")
                DetailRow("Output language", result.document.languageActual.displayName)
                DetailRow(
                    "Completed",
                    parseIsoMillis(result.completedAt)?.let(DateFormatter::full) ?: "Just now",
                )
                DetailRow("Job ID", result.jobId.take(12) + "…")
            }
        }

        item {
            InfoBanner(
                title = "Study smart",
                message = "AI summaries are a revision aid, not a replacement for your textbook. " +
                    "Verify facts, formulas and definitions before an exam.",
            )
        }

        if (result.document.warnings.isNotEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.Bolt,
                                contentDescription = null,
                                tint = Teal,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Processing notes", style = MaterialTheme.typography.labelLarge)
                        }
                        Spacer(Modifier.height(4.dp))
                        result.document.warnings.forEach { warning ->
                            Text(
                                "• $warning",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(122.dp),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
    }
}
