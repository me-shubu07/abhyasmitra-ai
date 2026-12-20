package com.abhyasmitra.ai.ui.screens.result

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.QuestionAnswer
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.abhyasmitra.ai.domain.model.QuestionItem
import com.abhyasmitra.ai.domain.model.StudyResult
import com.abhyasmitra.ai.ui.components.AppCard
import com.abhyasmitra.ai.ui.components.EmptyState
import com.abhyasmitra.ai.ui.components.SecondaryButton
import com.abhyasmitra.ai.util.ShareUtils
import com.abhyasmitra.ai.util.StudyMaterialFormatter

private data class QuestionSection(
    val title: String,
    val hint: String,
    val questions: List<QuestionItem>,
)

@Composable
fun QuestionsTab(result: StudyResult, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val sections = remember(result) {
        listOf(
            QuestionSection("Important Questions", "Most likely exam questions", result.questions.important),
            QuestionSection("2-Mark Questions", "Short answers", result.questions.twoMark),
            QuestionSection("5-Mark Questions", "Detailed answers", result.questions.fiveMark),
        )
    }
    val total = sections.sumOf { it.questions.size }

    if (total == 0) {
        EmptyState(
            icon = Icons.Rounded.QuestionAnswer,
            title = "No questions generated",
            message = "This document was processed without the questions option. Upload it again with " +
                "\"Generate exam questions\" enabled to create important, 2-mark and 5-mark questions.",
        )
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Exam question bank", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "$total questions grounded in your uploaded document",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                    Text(
                        "$total",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        fontWeight = FontWeight.Bold,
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
                            StudyMaterialFormatter.questions(result),
                            "AbhyasMitra questions",
                        )
                        onMessage("Questions copied.")
                    },
                    icon = Icons.Rounded.ContentCopy,
                    modifier = Modifier.weight(1f),
                )
                SecondaryButton(
                    label = "Share all",
                    onClick = {
                        ShareUtils.shareText(
                            context,
                            "AbhyasMitra AI questions",
                            StudyMaterialFormatter.questions(result),
                        )
                    },
                    icon = Icons.Rounded.Share,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        sections.forEach { section ->
            if (section.questions.isNotEmpty()) {
                item(key = "header-${section.title}") {
                    SectionHeading(
                        title = section.title,
                        hint = section.hint,
                        count = section.questions.size,
                    )
                }
                itemsIndexed(
                    items = section.questions,
                    key = { index, question -> "${section.title}-${question.id}-$index" },
                ) { index, question ->
                    QuestionCard(
                        number = index + 1,
                        question = question,
                        result = result,
                        onMessage = onMessage,
                    )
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
                    "Questions are generated from this document only. Use the answers as a starting point and " +
                        "expand them with your own textbook where needed.",
                    modifier = Modifier.padding(14.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String, hint: String, count: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                hint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
            Text(
                "$count",
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun QuestionCard(
    number: Int,
    question: QuestionItem,
    result: StudyResult,
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    val accent = when (question.marks) {
        5 -> MaterialTheme.colorScheme.tertiaryContainer
        2 -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val accentContent = when (question.marks) {
        5 -> MaterialTheme.colorScheme.onTertiaryContainer
        2 -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }

    AppCard(contentPadding = 16.dp) {
        Row(verticalAlignment = Alignment.Top) {
            Surface(shape = CircleShape, color = accent, modifier = Modifier.size(30.dp)) {
                androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                    Text(
                        "$number",
                        style = MaterialTheme.typography.labelLarge,
                        color = accentContent,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    question.question,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (question.marks > 0) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "${question.marks} mark${if (question.marks == 1) "" else "s"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        if (question.answer.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = { expanded = !expanded },
                    contentPadding = PaddingValues(horizontal = 4.dp),
                ) {
                    Text(if (expanded) "Hide answer" else "Show answer")
                    Icon(
                        if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = {
                        ShareUtils.copyToClipboard(
                            context,
                            StudyMaterialFormatter.question(result, question),
                            "AbhyasMitra question",
                        )
                        onMessage("Question copied.")
                    },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        Icons.Rounded.ContentCopy,
                        contentDescription = "Copy question",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = {
                        ShareUtils.shareText(
                            context,
                            "AbhyasMitra AI question",
                            StudyMaterialFormatter.question(result, question),
                        )
                    },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        Icons.Rounded.Share,
                        contentDescription = "Share question",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            AnimatedVisibility(visible = expanded) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(13.dp)) {
                        Text(
                            "ANSWER",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            question.answer,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}
