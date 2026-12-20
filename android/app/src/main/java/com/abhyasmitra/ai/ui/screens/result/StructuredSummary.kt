package com.abhyasmitra.ai.ui.screens.result

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abhyasmitra.ai.util.SummaryBlock
import com.abhyasmitra.ai.util.SummaryMarkdown

/**
 * Renders the point-wise Markdown summary returned by the backend.
 *
 * Headings are bold and coloured, points keep their own line, and inline
 * ``**keywords**`` are shown in bold. The parser is intentionally small so the
 * app does not need a Markdown dependency.
 */
@Composable
fun StructuredSummary(
    markdown: String,
    modifier: Modifier = Modifier,
) {
    val blocks = remember(markdown) { SummaryMarkdown.parse(markdown) }
    if (blocks.isEmpty()) {
        Text(
            text = markdown,
            modifier = modifier,
            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 27.sp),
            color = MaterialTheme.colorScheme.onSurface,
        )
        return
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        blocks.forEachIndexed { index, block ->
            when (block) {
                is SummaryBlock.Heading -> {
                    if (index > 0) Spacer(Modifier.height(10.dp))
                    Text(
                        text = annotatedInline(block.text),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            lineHeight = 24.sp,
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(bottom = 2.dp),
                    )
                }

                is SummaryBlock.Paragraph -> {
                    Text(
                        text = annotatedInline(block.text),
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }

                is SummaryBlock.Bullet -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                    ) {
                        Text(
                            text = "•",
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = FontWeight.Bold,
                                lineHeight = 25.sp,
                            ),
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.widthIn(min = 18.dp),
                        )
                        Text(
                            text = annotatedInline(block.text),
                            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 25.sp),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                is SummaryBlock.Numbered -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                    ) {
                        Text(
                            text = "${block.number}.",
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = FontWeight.Bold,
                                lineHeight = 25.sp,
                            ),
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.widthIn(min = 22.dp),
                        )
                        Text(
                            text = annotatedInline(block.text),
                            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 25.sp),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

private val boldPattern = Regex("\\*\\*(.+?)\\*\\*")

private fun annotatedInline(text: String): AnnotatedString = buildAnnotatedString {
    var cursor = 0
    boldPattern.findAll(text).forEach { match ->
        if (match.range.first > cursor) {
            append(text.substring(cursor, match.range.first))
        }
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
            append(match.groupValues[1])
        }
        cursor = match.range.last + 1
    }
    if (cursor < text.length) {
        append(text.substring(cursor))
    }
}
