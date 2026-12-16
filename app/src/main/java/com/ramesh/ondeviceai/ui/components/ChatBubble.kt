package com.ramesh.ondeviceai.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.ramesh.gemmarouter.router.AnswerSource
import com.ramesh.ondeviceai.data.ChatMessage
import com.ramesh.ondeviceai.data.Role
import com.ramesh.ondeviceai.data.answerBadge
import com.ramesh.ondeviceai.data.answerReason
import com.ramesh.ondeviceai.ui.theme.AppIcons

/**
 * One chat message (Figma component "Message").
 * User: primary-container bubble on the right. Assistant: surface-container-high bubble with the
 * source badge above and read-aloud / regenerate / share actions below once the answer is complete.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageBubble(
    message: ChatMessage,
    onOptionClick: (String) -> Unit = {},
    onLongPress: () -> Unit = {},
    onSpeak: (() -> Unit)? = null,
    onRegenerate: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val isUser = message.role == Role.USER
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(
        topStart = 20.dp, topEnd = 20.dp,
        bottomStart = if (isUser) 20.dp else 4.dp, bottomEnd = if (isUser) 4.dp else 20.dp,
    )
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (!isUser) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Gemma", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                answerBadge(message.source, message.fallbackReason)?.let {
                    var showWhy by remember { mutableStateOf(false) }
                    SourceBadge(it, isCloud = message.source == AnswerSource.CLOUD, onClick = { showWhy = true })
                    if (showWhy) {
                        AlertDialog(
                            onDismissRequest = { showWhy = false },
                            icon = { Icon(if (message.source == AnswerSource.CLOUD) AppIcons.Cloud else AppIcons.PhoneAndroid, null) },
                            title = { Text(if (message.source == AnswerSource.CLOUD) "Answered in the cloud" else "Answered on this phone") },
                            text = { Text(answerReason(message.source, message.fallbackReason).orEmpty()) },
                            confirmButton = { TextButton(onClick = { showWhy = false }) { Text("OK") } },
                        )
                    }
                }
            }
        }
        Surface(
            shape = shape,
            color = if (isUser) colors.primaryContainer else colors.surfaceContainerHigh,
            contentColor = if (isUser) colors.onPrimaryContainer else colors.onSurface,
            modifier = Modifier
                .widthIn(max = 320.dp)
                .clip(shape)
                .combinedClickable(onClick = {}, onLongClick = onLongPress, onLongClickLabel = "Copy message"),
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                message.image?.takeIf { !it.isRecycled }?.let { bmp ->
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Attached image",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().height(160.dp).clip(MaterialTheme.shapes.medium),
                    )
                }
                val (plain, options) = parseOptions(message.text)
                if (plain.isNotEmpty()) {
                    Text(parseMarkdown(plain, colors), style = MaterialTheme.typography.bodyLarge)
                }
                if (message.isStreaming) StreamingCursor()
                if (options.isNotEmpty() && !isUser && !message.isStreaming) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        options.forEach { option -> SuggestionChip(onClick = { onOptionClick(option) }, label = { Text(option) }) }
                    }
                }
            }
        }
        if (!isUser && !message.isStreaming && message.text.isNotEmpty()) {
            Row {
                onSpeak?.let { IconButton(onClick = it) { Icon(AppIcons.VolumeUp, "Read aloud", tint = colors.onSurfaceVariant) } }
                onRegenerate?.let { IconButton(onClick = it) { Icon(AppIcons.RestartAlt, "Regenerate", tint = colors.onSurfaceVariant) } }
                onShare?.let { IconButton(onClick = it) { Icon(AppIcons.Share, "Share", tint = colors.onSurfaceVariant) } }
            }
        }
    }
}

/**
 * Where an answer came from (Figma "Source Badge"): teal on-device, amber cloud.
 * Icon + text, so the meaning never depends on colour alone.
 */
@Composable
fun SourceBadge(text: String, isCloud: Boolean, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val bg = if (isCloud) colors.tertiaryContainer else colors.secondaryContainer
    val fg = if (isCloud) colors.onTertiaryContainer else colors.onSecondaryContainer
    Row(
        modifier = modifier.clip(RoundedCornerShape(50))
            .then(if (onClick != null) Modifier.clickable(onClickLabel = "Why", onClick = onClick) else Modifier)
            .background(bg).padding(horizontal = 8.dp, vertical = 2.dp)
            .semantics { contentDescription = "Answer source: $text" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(if (isCloud) AppIcons.Cloud else AppIcons.PhoneAndroid, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
        Text(text, style = MaterialTheme.typography.labelSmall, color = fg)
    }
}

/** Extracts options formatted as [Option Text]; returns the cleaned text and the options. */
fun parseOptions(text: String): Pair<String, List<String>> {
    val optionRegex = Regex("\\[(.*?)\\]")
    val options = optionRegex.findAll(text).map { it.groupValues[1] }.toList()
    return text.replace(optionRegex, "").trim() to options
}

/** Simple Markdown: **bold**, bullets, `inline code` and ``` blocks, coloured from the theme. */
fun parseMarkdown(text: String, colors: ColorScheme): AnnotatedString = buildAnnotatedString {
    val code = SpanStyle(fontFamily = FontFamily.Monospace, background = colors.surfaceContainerHighest, color = colors.secondary)
    val lines = text.split("\n")
    var inCodeBlock = false
    lines.forEachIndexed { index, line ->
        val trimmed = line.trim()
        when {
            trimmed.startsWith("```") -> { inCodeBlock = !inCodeBlock; return@forEachIndexed }
            inCodeBlock -> withStyle(code) { append(line) }
            trimmed.startsWith("* ") || trimmed.startsWith("- ") -> { append("  •  "); appendBold(trimmed.substring(2)) }
            trimmed.contains("`") -> appendInlineCode(line, code)
            else -> appendBold(line)
        }
        if (index < lines.size - 1) append("\n")
    }
}

private fun AnnotatedString.Builder.appendBold(text: String) {
    var pos = 0
    Regex("\\*\\*(.*?)\\*\\*").findAll(text).forEach { m ->
        append(text.substring(pos, m.range.first))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(m.groupValues[1]) }
        pos = m.range.last + 1
    }
    append(text.substring(pos))
}

private fun AnnotatedString.Builder.appendInlineCode(text: String, code: SpanStyle) {
    var pos = 0
    Regex("`(.*?)`").findAll(text).forEach { m ->
        appendBold(text.substring(pos, m.range.first))
        withStyle(code) { append(m.groupValues[1]) }
        pos = m.range.last + 1
    }
    appendBold(text.substring(pos))
}

@Composable
fun StreamingCursor() {
    val alpha by rememberInfiniteTransition(label = "cursor").animateFloat(
        initialValue = 1f, targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(500, easing = LinearEasing), RepeatMode.Reverse), label = "blink",
    )
    Box(Modifier.size(width = 8.dp, height = 16.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = alpha), RoundedCornerShape(2.dp)))
}
