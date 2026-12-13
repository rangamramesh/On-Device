package com.ramesh.ondeviceai.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.ramesh.ondeviceai.ui.theme.AppIcons

/**
 * Bottom input bar (Figma "Composer"): Empty → mic, Typing → filled Send, Generating → tonal Stop,
 * Listening → field turns primary-container with a live level.
 */
@Composable
fun Composer(
    text: String,
    selectedImage: Bitmap?,
    isGenerating: Boolean,
    isListening: Boolean,
    rmsLevel: Float,
    canSend: Boolean,
    isAiSpeaking: Boolean,
    onStopSpeaking: () -> Unit,
    onTextChange: (String) -> Unit,
    onAttach: () -> Unit,
    onClearImage: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onMic: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    Surface(color = c.surfaceContainer, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.navigationBarsPadding().imePadding().padding(horizontal = 8.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AnimatedVisibility(isAiSpeaking) {
                InfoBanner(BannerKind.Info, "Reading the answer aloud", actionLabel = "Stop", onAction = onStopSpeaking, modifier = Modifier.padding(horizontal = 8.dp))
            }
            AnimatedVisibility(selectedImage != null) {
                selectedImage?.let { bmp ->
                    Box(Modifier.padding(start = 56.dp, top = 6.dp)) {
                        Image(bmp.asImageBitmap(), "Selected image", contentScale = ContentScale.Crop, modifier = Modifier.size(72.dp).clip(MaterialTheme.shapes.medium))
                        SmallFloatingActionButton(onClick = onClearImage, containerColor = c.errorContainer, contentColor = c.onErrorContainer,
                            modifier = Modifier.align(Alignment.TopEnd).offset(x = 12.dp, y = (-12).dp).size(28.dp)) {
                            Icon(AppIcons.Close, "Remove image", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = onAttach, enabled = !isGenerating) {
                    Icon(if (selectedImage != null) AppIcons.Image else AppIcons.AttachFile, "Attach image",
                        tint = if (selectedImage != null) c.primary else c.onSurfaceVariant)
                }
                Box(
                    Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp))
                        .background(if (isListening) c.primaryContainer else c.surfaceContainerHighest)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    BasicTextField(
                        value = text, onValueChange = onTextChange, maxLines = 5,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.onSurface),
                        cursorBrush = SolidColor(c.primary),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        modifier = Modifier.fillMaxWidth(),
                        decorationBox = { inner ->
                            if (text.isEmpty()) Text(
                                when { isListening -> "Listening…"; selectedImage != null -> "Ask about this image"; else -> "Message Gemma" },
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (isListening) c.onPrimaryContainer else c.onSurfaceVariant,
                            )
                            inner()
                        },
                    )
                }
                when {
                    isGenerating -> FilledTonalIconButton(onClick = onStop) { Icon(AppIcons.Stop, "Stop generating") }
                    text.isNotBlank() || selectedImage != null -> FilledIconButton(onClick = onSend, enabled = canSend) { Icon(AppIcons.ArrowUpward, "Send") }
                    isListening -> FilledIconButton(onClick = onMic) { LevelBars(rmsLevel) }
                    else -> IconButton(onClick = onMic) { Icon(AppIcons.MicNone, "Speak", tint = c.onSurfaceVariant) }
                }
            }
        }
    }
}

/** Three bars that follow the microphone level. */
@Composable
fun LevelBars(rmsLevel: Float, modifier: Modifier = Modifier) {
    val level by animateFloatAsState((rmsLevel.coerceIn(-2f, 10f) + 2f) / 12f, label = "rms")
    Row(modifier.size(20.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(0.6f, 1f, 0.75f).forEach { k ->
            Box(Modifier.width(3.dp).fillMaxHeight((0.25f + level * 0.75f * k).coerceIn(0.2f, 1f)).clip(CircleShape).background(MaterialTheme.colorScheme.onPrimary))
        }
    }
}
