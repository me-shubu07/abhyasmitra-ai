package com.abhyasmitra.ai.ui.screens.result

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
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.abhyasmitra.ai.domain.model.McqItem
import com.abhyasmitra.ai.domain.model.StudyResult
import com.abhyasmitra.ai.ui.components.AppCard
import com.abhyasmitra.ai.ui.components.EmptyState
import com.abhyasmitra.ai.ui.components.SecondaryButton
import com.abhyasmitra.ai.util.ShareUtils
import com.abhyasmitra.ai.util.StudyMaterialFormatter

@Composable
fun McqTab(result: StudyResult, onMessage: (String) -> Unit) {
    val mcqs = result.mcqs
    if (mcqs.isEmpty()) {
        EmptyState(
            icon = Icons.Rounded.Quiz,
            title = "No MCQs generated",
            message = "This document was processed without the MCQ option. Upload it again with " +
                "\"Generate MCQs\" enabled to practise a quiz.",
        )
        return
    }

    var currentIndex by rememberSaveable { mutableIntStateOf(0) }
    var selectedOption by rememberSaveable { mutableIntStateOf(-1) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    var showScore by rememberSaveable { mutableStateOf(false) }
    var reviewMode by rememberSaveable { mutableStateOf(false) }
    var answersCsv by rememberSaveable { mutableStateOf("") }

    val answers: IntArray = remember(answersCsv, mcqs.size) {
        if (answersCsv.isBlank()) {
            IntArray(mcqs.size) { -1 }
        } else {
            val parsed = answersCsv.split(',').mapNotNull { it.toIntOrNull() }
            IntArray(mcqs.size) { index -> parsed.getOrNull(index) ?: -1 }
        }
    }
    val score = mcqs.indices.count { answers.getOrNull(it) == mcqs[it].correctIndex }

    fun recordAnswer(index: Int, answer: Int): String {
        val updated = answers.copyOf()
        updated[index] = answer
        return updated.joinToString(",")
    }

    when {
        showScore -> {
            ScoreView(
                score = score,
                total = mcqs.size,
                result = result,
                answers = answers,
                onReview = {
                    showScore = false
                    reviewMode = true
                },
                onRestart = {
                    currentIndex = 0
                    selectedOption = -1
                    submitted = false
                    answersCsv = ""
                    showScore = false
                    reviewMode = false
                },
                onMessage = onMessage,
            )
        }
        reviewMode -> {
            ReviewView(
                result = result,
                answers = answers,
                onBackToScore = {
                    reviewMode = false
                    showScore = true
                },
                onMessage = onMessage,
            )
        }
        else -> {
            val mcq = mcqs[currentIndex]
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "QUESTION ${currentIndex + 1} OF ${mcqs.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                "Practice quiz",
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                            Text(
                                "Score $score",
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { (currentIndex + 1).toFloat() / mcqs.size },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                    )
                }

                item {
                    AppCard(contentPadding = 18.dp) {
                        Text(
                            mcq.question,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(14.dp))
                        mcq.options.forEachIndexed { index, option ->
                            val letter = ('A' + index).toString()
                            val isSelected = selectedOption == index
                            val isCorrect = mcq.correctIndex == index
                            val container = when {
                                submitted && isCorrect -> MaterialTheme.colorScheme.secondaryContainer
                                submitted && isSelected && !isCorrect -> MaterialTheme.colorScheme.errorContainer
                                isSelected -> MaterialTheme.colorScheme.primaryContainer
                                else -> MaterialTheme.colorScheme.surface
                            }
                            val content = when {
                                submitted && isCorrect -> MaterialTheme.colorScheme.onSecondaryContainer
                                submitted && isSelected && !isCorrect -> MaterialTheme.colorScheme.onErrorContainer
                                isSelected -> MaterialTheme.colorScheme.onPrimaryContainer
                                else -> MaterialTheme.colorScheme.onSurface
                            }
                            val borderColor = when {
                                submitted && isCorrect -> MaterialTheme.colorScheme.secondary
                                submitted && isSelected && !isCorrect -> MaterialTheme.colorScheme.error
                                isSelected -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.outlineVariant
                            }
                            Surface(
                                onClick = { if (!submitted) selectedOption = index },
                                enabled = !submitted,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                shape = RoundedCornerShape(13.dp),
                                color = container,
                                border = BorderStroke(1.dp, borderColor),
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = if (isSelected || (submitted && isCorrect)) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant
                                        },
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                letter,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = if (isSelected || (submitted && isCorrect)) {
                                                    MaterialTheme.colorScheme.onPrimary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        option,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = content,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (submitted && isCorrect) {
                                        Icon(
                                            Icons.Rounded.CheckCircle,
                                            contentDescription = "Correct answer",
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    } else if (submitted && isSelected) {
                                        Icon(
                                            Icons.Rounded.Cancel,
                                            contentDescription = "Incorrect answer",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (submitted) {
                    item {
                        val correct = selectedOption == mcq.correctIndex
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (correct) MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        if (correct) Icons.Rounded.CheckCircle else Icons.Rounded.Cancel,
                                        contentDescription = null,
                                        tint = if (correct) MaterialTheme.colorScheme.onSecondaryContainer
                                        else MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(7.dp))
                                    Text(
                                        if (correct) "Correct!" else "Not quite",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (correct) MaterialTheme.colorScheme.onSecondaryContainer
                                        else MaterialTheme.colorScheme.onErrorContainer,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                if (!correct) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "Correct answer: ${mcq.answer}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                }
                                if (mcq.explanation.isNotBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        mcq.explanation,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (correct) MaterialTheme.colorScheme.onSecondaryContainer
                                        else MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    if (!submitted) {
                        Button(
                            onClick = {
                                answersCsv = recordAnswer(currentIndex, selectedOption)
                                submitted = true
                            },
                            enabled = selectedOption >= 0,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text("Check answer")
                        }
                    } else {
                        Button(
                            onClick = {
                                if (currentIndex == mcqs.lastIndex) {
                                    showScore = true
                                } else {
                                    currentIndex++
                                    selectedOption = -1
                                    submitted = false
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text(if (currentIndex == mcqs.lastIndex) "See my score" else "Next question")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScoreView(
    score: Int,
    total: Int,
    result: StudyResult,
    answers: IntArray,
    onReview: () -> Unit,
    onRestart: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val percent = if (total == 0) 0 else (score * 100) / total
    val message = when {
        percent == 100 -> "Perfect score. This topic is exam-ready!"
        percent >= 80 -> "Excellent work. Review the missed questions and you are set."
        percent >= 60 -> "Good effort. Revise the explanations for the questions you missed."
        percent >= 40 -> "Keep going. Read the summary and revision notes, then try again."
        else -> "Start with the summary and key points, then come back for another attempt."
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            AppCard(contentPadding = 22.dp, containerColor = MaterialTheme.colorScheme.primary) {
                Text(
                    "QUIZ COMPLETE",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.7f),
                    fontWeight = FontWeight.Bold,
                    letterSpacing = androidx.compose.ui.unit.TextUnit(1f, androidx.compose.ui.unit.TextUnitType.Sp),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "$score / $total",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "$percent% correct",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.secondary,
                )
                Spacer(Modifier.height(14.dp))
                LinearProgressIndicator(
                    progress = { percent / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp),
                    color = MaterialTheme.colorScheme.secondary,
                    trackColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.16f),
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f),
                )
            }
        }
        item {
            Button(
                onClick = onReview,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("Review all answers")
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onRestart,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(7.dp))
                Text("Try again")
            }
            Spacer(Modifier.height(8.dp))
            SecondaryButton(
                label = "Share results",
                onClick = {
                    ShareUtils.shareText(
                        context,
                        "AbhyasMitra AI MCQ results",
                        StudyMaterialFormatter.mcqResults(result, answers),
                    )
                },
                icon = Icons.Rounded.Share,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            Text(
                "Scores stay on this device. Retake the quiz as many times as you like.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ReviewView(
    result: StudyResult,
    answers: IntArray,
    onBackToScore: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val score = result.mcqs.indices.count { answers.getOrNull(it) == result.mcqs[it].correctIndex }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Answer review", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "$score / ${result.mcqs.size} correct",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SecondaryButton(
                    label = "Score",
                    onClick = onBackToScore,
                    icon = Icons.Rounded.Quiz,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(
                    label = "Copy all",
                    onClick = {
                        ShareUtils.copyToClipboard(
                            context,
                            StudyMaterialFormatter.mcqResults(result, answers),
                            "AbhyasMitra MCQ results",
                        )
                        onMessage("Results copied.")
                    },
                    icon = Icons.Rounded.ContentCopy,
                    modifier = Modifier.weight(1f),
                )
                SecondaryButton(
                    label = "Share",
                    onClick = {
                        ShareUtils.shareText(
                            context,
                            "AbhyasMitra AI MCQ results",
                            StudyMaterialFormatter.mcqResults(result, answers),
                        )
                    },
                    icon = Icons.Rounded.Share,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        itemsIndexed(result.mcqs) { index, mcq ->
            ReviewCard(
                number = index + 1,
                mcq = mcq,
                selected = answers.getOrNull(index) ?: -1,
            )
        }
    }
}

@Composable
private fun ReviewCard(number: Int, mcq: McqItem, selected: Int) {
    val correct = selected == mcq.correctIndex
    AppCard(contentPadding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                shape = CircleShape,
                color = if (correct) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.size(28.dp),
            ) {
                androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                    Text(
                        "$number",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (correct) MaterialTheme.colorScheme.onSecondaryContainer
                        else MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
            Spacer(Modifier.width(9.dp))
            Text(
                if (correct) "Correct" else "Incorrect",
                style = MaterialTheme.typography.labelSmall,
                color = if (correct) MaterialTheme.colorScheme.secondary
                else MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(mcq.question, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        Text(
            "Your answer: ${mcq.options.getOrNull(selected) ?: "Not answered"}",
            style = MaterialTheme.typography.bodySmall,
            color = if (correct) MaterialTheme.colorScheme.secondary
            else MaterialTheme.colorScheme.error,
        )
        if (!correct) {
            Text(
                "Correct answer: ${mcq.answer}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary,
            )
        }
        if (mcq.explanation.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                mcq.explanation,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
