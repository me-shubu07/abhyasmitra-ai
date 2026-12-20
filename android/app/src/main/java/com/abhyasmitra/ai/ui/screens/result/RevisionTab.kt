package com.abhyasmitra.ai.ui.screens.result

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.abhyasmitra.ai.domain.model.StudyResult
import com.abhyasmitra.ai.ui.components.AppCard
import com.abhyasmitra.ai.ui.components.EmptyState
import com.abhyasmitra.ai.ui.components.SecondaryButton
import com.abhyasmitra.ai.util.ShareUtils
import com.abhyasmitra.ai.util.StudyMaterialFormatter

@Composable
fun RevisionTab(result: StudyResult, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val hasContent = result.definitions.isNotEmpty() ||
        result.keyPoints.isNotEmpty() ||
        result.shortNotes.isNotEmpty() ||
        result.quickRevision.isNotEmpty()

    if (!hasContent) {
        EmptyState(
            icon = Icons.Rounded.MenuBook,
            title = "No revision material",
            message = "Definitions, key points and quick revision notes will appear here when generated for a document.",
        )
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Revision kit", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Everything you need for a last-minute review",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                    Text(
                        result.document.languageActual.nativeName,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(
                    label = "Copy all",
                    onClick = {
                        ShareUtils.copyToClipboard(
                            context,
                            StudyMaterialFormatter.revision(result),
                            "AbhyasMitra revision",
                        )
                        onMessage("Revision material copied.")
                    },
                    icon = Icons.Rounded.ContentCopy,
                    modifier = Modifier.weight(1f),
                )
                SecondaryButton(
                    label = "Share",
                    onClick = {
                        ShareUtils.shareText(
                            context,
                            "AbhyasMitra AI revision material",
                            StudyMaterialFormatter.revision(result),
                        )
                    },
                    icon = Icons.Rounded.Share,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (result.definitions.isNotEmpty()) {
            item {
                AppCard {
                    RevisionSectionHeader(
                        icon = Icons.Rounded.MenuBook,
                        title = "Important definitions",
                        count = result.definitions.size,
                    )
                    Spacer(Modifier.height(8.dp))
                    result.definitions.forEachIndexed { index, definition ->
                        if (index > 0) {
                            Spacer(Modifier.height(10.dp))
                            androidx.compose.material3.HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                            Spacer(Modifier.height(10.dp))
                        }
                        Text(
                            definition.term,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            definition.definition,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        if (result.keyPoints.isNotEmpty()) {
            item {
                AppCard {
                    RevisionSectionHeader(
                        icon = Icons.Rounded.Lightbulb,
                        title = "Key points",
                        count = result.keyPoints.size,
                    )
                    Spacer(Modifier.height(10.dp))
                    result.keyPoints.forEach { point ->
                        BulletRow(text = point)
                    }
                }
            }
        }

        if (result.shortNotes.isNotEmpty()) {
            item {
                AppCard {
                    RevisionSectionHeader(
                        icon = Icons.Rounded.FormatListBulleted,
                        title = "Short notes",
                        count = result.shortNotes.size,
                    )
                    Spacer(Modifier.height(4.dp))
                    result.shortNotes.forEachIndexed { index, note ->
                        Spacer(Modifier.height(10.dp))
                        Text(
                            note.heading.ifBlank { "Topic ${index + 1}" },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(5.dp))
                        note.points.forEach { point -> BulletRow(text = point) }
                    }
                }
            }
        }

        if (result.quickRevision.isNotEmpty()) {
            item {
                AppCard {
                    RevisionSectionHeader(
                        icon = Icons.Rounded.Bolt,
                        title = "Quick revision",
                        count = result.quickRevision.size,
                    )
                    Spacer(Modifier.height(10.dp))
                    result.quickRevision.forEachIndexed { index, line ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 5.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        "${index + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                            Spacer(Modifier.width(9.dp))
                            Text(
                                line,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "Revision notes are extracted and generated from your uploaded document. " +
                        "Cross-check definitions with your prescribed textbook before writing them in an exam.",
                    modifier = Modifier.padding(14.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun RevisionSectionHeader(icon: ImageVector, title: String, count: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(34.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f),
        )
        Text(
            "$count",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun BulletRow(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .padding(top = 7.dp)
                .size(5.dp)
                .background(MaterialTheme.colorScheme.secondary, CircleShape)
        )
        Spacer(Modifier.width(9.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
    }
}
