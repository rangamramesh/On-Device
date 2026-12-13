package com.ramesh.ondeviceai.benchmark

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ramesh.gemmarouter.ComputeBackend
import com.ramesh.gemmarouter.benchmark.BenchmarkResult
import com.ramesh.ondeviceai.ui.theme.AppIcons
import com.ramesh.ondeviceai.ui.theme.Obsidian
import com.ramesh.ondeviceai.ui.theme.TextMuted
import com.ramesh.ondeviceai.ui.theme.TextPrimary
import java.util.Locale

@Composable
fun BenchmarkScreen(onBack: () -> Unit, viewModel: BenchmarkViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    BackHandler(enabled = !state.isRunning, onBack = onBack)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Obsidian)
            .statusBarsPadding()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, enabled = !state.isRunning) {
                Icon(AppIcons.Close, contentDescription = "Back", tint = TextPrimary)
            }
            Text("Benchmark", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
        }

        if (state.deviceSummary.isNotEmpty()) {
            Text("This phone", color = TextPrimary, style = MaterialTheme.typography.titleSmall)
            Text(state.deviceSummary, color = TextMuted, style = MaterialTheme.typography.bodySmall)
        }

        ModelsSection()

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ComputeBackend.entries.forEach { backend ->
                FilterChip(
                    selected = state.backend == backend,
                    onClick = { viewModel.setBackend(backend) },
                    label = { Text(backend.name) },
                    enabled = !state.isRunning,
                )
            }
        }

        Button(onClick = viewModel::run, enabled = !state.isRunning, modifier = Modifier.fillMaxWidth()) {
            Text(if (state.isRunning) "Running…" else "Run benchmark")
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.isRunning) CircularProgressIndicator(modifier = Modifier.padding(4.dp))
            Text(state.status, color = TextMuted, style = MaterialTheme.typography.bodyMedium)
        }

        state.results.forEach { ResultCard(it) }

        if (state.results.isNotEmpty()) {
            OutlinedButton(
                onClick = { context.startActivity(viewModel.shareIntent()) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Share JSON") }
            state.savedFile?.let {
                Text("Saved to $it", color = TextMuted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun ResultCard(r: BenchmarkResult) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            "${r.promptId.replaceFirstChar { it.uppercase() }} prompt · ${r.backend} · median of ${r.repeats}",
            color = TextPrimary,
            style = MaterialTheme.typography.titleSmall,
        )
        Text(benchmarkSummaryLines(r).joinToString("\n"), color = TextMuted, style = MaterialTheme.typography.bodySmall)
    }
}

/** The lines shown for one result; kept separate so it can be unit-tested. */
internal fun benchmarkSummaryLines(r: BenchmarkResult): List<String> = listOf(
    "Load ${r.initMs.ms()} · first token ${r.timeToFirstTokenMs.ms()}",
    "Prompt ${r.prefill.tokens} tok at ${r.prefillTokensPerSecond.oneDecimal()} tok/s",
    "Answer ${r.decode.tokens} tok at ${r.decodeTokensPerSecond.oneDecimal()} tok/s",
    "Peak memory ${r.peakMemoryMb?.let { "$it MB" } ?: "n/a"} · heat ${r.worstThermal}" +
        if (r.isRepresentative) "" else " (throttled: numbers are low)",
)

private fun Double.ms(): String = if (this >= 1000) "${(this / 1000).oneDecimal()} s" else "${this.toLong()} ms"

private fun Double.oneDecimal(): String = String.format(Locale.ROOT, "%.1f", this)
