package com.ramesh.ondeviceai.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import com.ramesh.ondeviceai.data.*
import com.ramesh.ondeviceai.ui.theme.*

@Composable
fun ChatBubble(
    message: ChatMessage,
    onOptionClick: (String) -> Unit = {},
    onLongPress: () -> Unit = {}
) {
    val isUser = message.role == Role.USER

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
    ) {
        // Role label, plus where a model answer came from (T21)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(
                start  = if (isUser) 0.dp else 12.dp,
                end    = if (isUser) 12.dp else 0.dp,
                bottom = 3.dp,
            ),
        ) {
            Text(
                text  = if (isUser) "You" else "Gemma",
                style = MaterialTheme.typography.labelSmall,
                color = if (isUser) WarmAmber.copy(alpha = 0.7f) else ArcaneLight.copy(alpha = 0.7f),
            )
            if (!isUser) {
                answerBadge(message.source, message.fallbackReason)?.let { badge ->
                    SourceBadge(badge, isCloud = message.source == com.ramesh.gemmarouter.router.AnswerSource.CLOUD)
                }
            }
        }

        // Bubble
        Box(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .clip(
                    RoundedCornerShape(
                        topStart    = if (isUser) 18.dp else 4.dp,
                        topEnd      = if (isUser) 4.dp else 18.dp,
                        bottomStart = 18.dp,
                        bottomEnd   = 18.dp,
                    )
                )
                .background(
                    if (isUser)
                        Brush.linearGradient(listOf(ArcaneDim, ArcaneViolet.copy(alpha = 0.6f)))
                    else
                        Brush.linearGradient(listOf(SurfaceCard, SurfaceRaised))
                )
                .border(
                    width  = 0.5.dp,
                    brush  = Brush.linearGradient(
                        if (isUser) listOf(ArcaneViolet, ArcaneLight.copy(alpha = 0.3f))
                        else        listOf(BorderGlow.copy(alpha = 0.4f), BorderSubtle)
                    ),
                    shape = RoundedCornerShape(
                        topStart    = if (isUser) 18.dp else 4.dp,
                        topEnd      = if (isUser) 4.dp else 18.dp,
                        bottomStart = 18.dp,
                        bottomEnd   = 18.dp,
                    )
                )
                .pointerInput(Unit) {
                    detectTapGestures(
                        onLongPress = { onLongPress() }
                    )
                }
                .padding(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Attached image thumbnail
                message.image?.let { bmp ->
                    Image(
                        bitmap       = bmp.asImageBitmap(),
                        contentDescription = "Attached image",
                        contentScale = ContentScale.Crop,
                        modifier     = Modifier
                            .fillMaxWidth()
                            .height(160.dp)
                            .clip(RoundedCornerShape(10.dp))
                    )
                }

                // Message text with Markdown support
                if (message.text.isNotEmpty()) {
                    val (plainText, options) = parseOptions(message.text)
                    
                    Text(
                        text  = parseMarkdown(plainText),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                    )

                    // Render interactive options if present
                    if (options.isNotEmpty() && !isUser) {
                        FlowRow(
                            modifier = Modifier.padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            options.forEach { option ->
                                SuggestionChip(
                                    onClick = { onOptionClick(option) },
                                    label = { Text(option, style = MaterialTheme.typography.labelSmall) },
                                    colors = SuggestionChipDefaults.suggestionChipColors(
                                        containerColor = ArcaneViolet.copy(alpha = 0.1f),
                                        labelColor = ArcaneLight
                                    ),
                                    border = BorderStroke(0.5.dp, ArcaneViolet.copy(alpha = 0.3f))
                                )
                            }
                        }
                    }
                }

                // Streaming cursor
                if (message.isStreaming) {
                    StreamingCursor()
                }
            }
        }
    }
}

/** Small pill: teal for on-device, amber for cloud. */
@Composable
private fun SourceBadge(text: String, isCloud: Boolean) {
    val color = if (isCloud) WarmAmber else NeonTeal
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.12f))
            .border(0.5.dp, color.copy(alpha = 0.4f), RoundedCornerShape(50))
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

/**
 * Extracts options formatted as [Option Text] from the string.
 * Returns the cleaned text and the list of options.
 */
fun parseOptions(text: String): Pair<String, List<String>> {
    val optionRegex = Regex("\\[(.*?)\\]")
    val options = optionRegex.findAll(text).map { it.groupValues[1] }.toList()
    val cleanedText = text.replace(optionRegex, "").trim()
    return Pair(cleanedText, options)
}

/**
 * Simple Markdown parser for Bold (**text**) and Bullets (* text).
 */
fun parseMarkdown(text: String): AnnotatedString {
    return buildAnnotatedString {
        val lines = text.split("\n")
        var inCodeBlock = false

        lines.forEachIndexed { index, line ->
            val trimmedLine = line.trim()

            when {
                // Code Blocks
                trimmedLine.startsWith("```") -> {
                    inCodeBlock = !inCodeBlock
                    return@forEachIndexed
                }
                
                inCodeBlock -> {
                    withStyle(style = SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = Obsidian,
                        color = NeonTeal
                    )) {
                        append(line)
                    }
                }

                // Bullets
                trimmedLine.startsWith("* ") || trimmedLine.startsWith("- ") -> {
                    append("  •  ")
                    appendBoldSegments(line.substring(line.indexOf("*") + 2))
                }

                // Inline code `code`
                trimmedLine.contains("`") -> {
                    appendInlineCodeSegments(line)
                }

                else -> {
                    appendBoldSegments(line)
                }
            }
            if (index < lines.size - 1) append("\n")
        }
    }
}

private fun AnnotatedString.Builder.appendBoldSegments(text: String) {
    val boldRegex = Regex("\\*\\*(.*?)\\*\\*")
    var currentPos = 0
    boldRegex.findAll(text).forEach { match ->
        append(text.substring(currentPos, match.range.first))
        withStyle(style = SpanStyle(fontWeight = FontWeight.Bold, color = ArcaneLight)) {
            append(match.groupValues[1])
        }
        currentPos = match.range.last + 1
    }
    append(text.substring(currentPos))
}

private fun AnnotatedString.Builder.appendInlineCodeSegments(text: String) {
    val codeRegex = Regex("`(.*?)`")
    var currentPos = 0
    codeRegex.findAll(text).forEach { match ->
        appendBoldSegments(text.substring(currentPos, match.range.first))
        withStyle(style = SpanStyle(
            fontFamily = FontFamily.Monospace,
            background = SurfaceCard,
            color = NeonTeal
        )) {
            append(match.groupValues[1])
        }
        currentPos = match.range.last + 1
    }
    appendBoldSegments(text.substring(currentPos))
}

@Composable
fun StreamingCursor() {
    val alpha by rememberInfiniteTransition(label = "cursor").animateFloat(
        initialValue    = 1f,
        targetValue     = 0f,
        animationSpec   = infiniteRepeatable(
            animation  = tween(500, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "blink"
    )
    Box(
        modifier = Modifier
            .size(width = 8.dp, height = 14.dp)
            .background(ArcaneViolet.copy(alpha = alpha), RoundedCornerShape(2.dp))
    )
}
