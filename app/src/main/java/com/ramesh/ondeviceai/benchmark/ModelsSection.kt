package com.ramesh.ondeviceai.benchmark

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ramesh.gemmarouter.models.DownloadState
import com.ramesh.gemmarouter.models.ModelCatalog
import com.ramesh.gemmarouter.models.ModelDownloads
import com.ramesh.gemmarouter.models.ModelSpec
import com.ramesh.ondeviceai.ui.theme.TextMuted
import com.ramesh.ondeviceai.ui.theme.TextPrimary

/** Lists the catalog models with a download button each (Wi-Fi only). */
@Composable
fun ModelsSection() {
    val context = LocalContext.current
    val catalog = remember { runCatching { ModelCatalog.loadDefault(context) }.getOrNull() } ?: return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Models (download on Wi-Fi)", color = TextPrimary, style = MaterialTheme.typography.titleSmall)
        catalog.models.forEach { ModelRow(it) }
    }
}

@Composable
private fun ModelRow(spec: ModelSpec) {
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
                else -> TextButton(onClick = { ModelDownloads.enqueue(context, spec, wifiOnly = true) }) { Text("Download") }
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
