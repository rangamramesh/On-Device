package com.ramesh.ondeviceai.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.ramesh.ondeviceai.background.BackgroundBenchmarks
import com.ramesh.ondeviceai.background.BackgroundPlan
import com.ramesh.ondeviceai.background.BackgroundStore

/**
 * Asked once, after the first background benchmark: share the speeds anonymously? Nothing is sent
 * before the user taps Share; "Not now" deletes the waiting results and never asks again.
 */
@Composable
fun ShareQuestionCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var visible by remember { mutableStateOf(BackgroundBenchmarks.shouldAskConsent(context)) }
    var showPreview by remember { mutableStateOf(false) }
    if (!visible) return
    val store = remember { BackgroundStore(context) }

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), shape = MaterialTheme.shapes.medium, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Your phone tested itself", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(shareQuestionText(store.pendingModel, store.pendingBestTokensPerSecond), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { BackgroundBenchmarks.acceptSharing(context); visible = false }) { Text("Share") }
                TextButton(onClick = { BackgroundBenchmarks.declineSharing(context); visible = false }) { Text("Not now") }
                TextButton(onClick = { showPreview = true }) { Text("What’s shared") }
            }
        }
    }
    if (showPreview) {
        val preview = remember {
            BackgroundBenchmarks.pendingPayloads(context).firstOrNull()?.let { runCatching { org.json.JSONObject(it.readText()).toString(2) }.getOrNull() }.orEmpty()
        }
        AlertDialog(
            onDismissRequest = { showPreview = false },
            title = { Text("What’s shared") },
            text = { Text(preview, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { showPreview = false }) { Text("Close") } },
        )
    }
}

/** "Gemma 3 1B wrote about 23 words a second on this phone. Share the speeds anonymously …" */
internal fun shareQuestionText(model: String, tokensPerSecond: Double): String =
    "${model.ifEmpty { "Your model" }.let { if (it == "model.litertlm") "Your model" else it }} wrote about " +
        "${BackgroundPlan.wordsPerSecond(tokensPerSecond)} words a second on this phone. Share the speeds anonymously to help " +
        "others pick a model? Only the phone model, chip, Android version, RAM and speeds. No chats, no IDs."
