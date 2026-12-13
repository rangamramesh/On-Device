package com.ramesh.ondeviceai.benchmark

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.ramesh.gemmarouter.models.DownloadState
import com.ramesh.gemmarouter.models.HuggingFaceTokens
import com.ramesh.gemmarouter.models.LicenseAcceptance
import com.ramesh.gemmarouter.models.ModelCatalog
import com.ramesh.gemmarouter.models.ModelDownloads
import com.ramesh.gemmarouter.models.ModelSpec
import com.ramesh.ondeviceai.ui.theme.TextMuted
import com.ramesh.ondeviceai.ui.theme.TextPrimary

/** Hugging Face token entry plus the catalog models with a download button each (Wi-Fi only). */
@Composable
fun ModelsSection() {
    val context = LocalContext.current
    val catalog = remember { runCatching { ModelCatalog.loadDefault(context) }.getOrNull() } ?: return
    val tokens = remember { HuggingFaceTokens.forDevice(context) }
    val acceptance = remember { LicenseAcceptance.forDevice(context) }
    var hasToken by remember { mutableStateOf(tokens.hasToken()) }
    var askTermsFor by remember { mutableStateOf<ModelSpec?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Models (download on Wi-Fi)", color = TextPrimary, style = MaterialTheme.typography.titleSmall)
        TokenRow(hasToken = hasToken, onSave = { tokens.save(it); hasToken = true }, onClear = { tokens.clear(); hasToken = false })
        catalog.models.forEach { spec ->
            ModelRow(spec) {
                if (acceptance.isAccepted(spec)) ModelDownloads.enqueue(context, spec) else askTermsFor = spec
            }
        }
    }

    askTermsFor?.let { spec ->
        AlertDialog(
            onDismissRequest = { askTermsFor = null },
            title = { Text("${spec.displayName}: ${spec.license}") },
            text = {
                Text(
                    "This model is provided under the ${spec.license}. By downloading it you agree to those terms.\n\n" +
                        "Hugging Face also asks you to accept them once on the model's page, " +
                        "signed in with the account your token belongs to.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    acceptance.accept(spec)
                    ModelDownloads.enqueue(context, spec)
                    askTermsFor = null
                }) { Text("I agree, download") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(spec.licenseUrl))) }) {
                        Text("Read terms")
                    }
                    TextButton(onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://huggingface.co/${spec.huggingFaceRepo}")))
                    }) { Text("Model page") }
                }
            },
        )
    }
}

@Composable
private fun TokenRow(hasToken: Boolean, onSave: (String) -> Unit, onClear: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    if (hasToken) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Hugging Face token saved (encrypted)", color = TextMuted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            TextButton(onClick = onClear) { Text("Remove") }
        }
    } else {
        Column {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it; error = null },
                label = { Text("Hugging Face token (hf_…)") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    error ?: "Needed for Gemma. Create a read token at huggingface.co/settings/tokens.",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    runCatching { onSave(text) }.onSuccess { text = "" }.onFailure { error = it.message }
                }) { Text("Save") }
            }
        }
    }
}

@Composable
private fun ModelRow(spec: ModelSpec, onDownload: () -> Unit) {
    val context = LocalContext.current
    val state by remember(spec.id) { ModelDownloads.observe(context, spec) }.collectAsState(DownloadState.NotStarted)

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(spec.displayName, color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "${spec.sizeMb} MB · needs ${spec.minRamGb} GB RAM${if (spec.supportsImages) " · images" else ""}",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            when (state) {
                is DownloadState.Queued, is DownloadState.Running ->
                    TextButton(onClick = { ModelDownloads.cancel(context, spec) }) { Text("Cancel") }
                is DownloadState.Done -> Text("Downloaded", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                else -> TextButton(onClick = onDownload) { Text("Download") }
            }
        }
        when (val s = state) {
            is DownloadState.Running -> LinearProgressIndicator(progress = { s.progress.fraction }, modifier = Modifier.fillMaxWidth())
            is DownloadState.Queued -> Text("Waiting for Wi-Fi…", color = TextMuted, style = MaterialTheme.typography.bodySmall)
            is DownloadState.Failed -> Text(s.message, color = TextMuted, style = MaterialTheme.typography.bodySmall)
            else -> Unit
        }
    }
}
