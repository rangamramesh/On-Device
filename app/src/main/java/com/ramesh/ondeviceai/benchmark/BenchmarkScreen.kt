package com.ramesh.ondeviceai.benchmark

import com.ramesh.ondeviceai.background.BackgroundBenchmarks
import com.ramesh.ondeviceai.background.backgroundStatus
import androidx.compose.runtime.mutableIntStateOf
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ramesh.gemmarouter.ComputeBackend
import com.ramesh.gemmarouter.benchmark.BenchmarkResult
import com.ramesh.gemmarouter.benchmark.ThermalLevel
import com.ramesh.ondeviceai.ui.components.BannerKind
import com.ramesh.ondeviceai.ui.components.InfoBanner
import com.ramesh.ondeviceai.ui.components.MetricCard
import com.ramesh.ondeviceai.ui.theme.AppIcons
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BenchmarkScreen(onBack: () -> Unit, viewModel: BenchmarkViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    BackHandler(enabled = !state.isRunning, onBack = onBack)

    LaunchedEffect(state.savedFile) {
        if (state.savedFile != null && snackbar.showSnackbar("Results saved to benchmarks/", actionLabel = "Share") == SnackbarResult.ActionPerformed) {
            context.startActivity(viewModel.shareIntent())
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Benchmark") },
                navigationIcon = { IconButton(onClick = onBack, enabled = !state.isRunning) { Icon(AppIcons.ArrowBack, "Back") } },
                actions = {
                    if (state.results.isNotEmpty()) IconButton(onClick = { context.startActivity(viewModel.shareIntent()) }) { Icon(AppIcons.Share, "Share results") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 840.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                LaunchedEffect(Unit) { viewModel.refreshBackends() }
                DeviceCard(state)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${state.modelLabel.ifEmpty { "Model" }} · backend", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ComputeBackend.entries.forEach { backend ->
                            FilterChip(
                                selected = state.backend == backend,
                                onClick = { viewModel.setBackend(backend) },
                                label = { Text(backend.name) },
                                leadingIcon = if (state.backend == backend) ({ Icon(AppIcons.CheckCircle, null, Modifier.size(18.dp)) }) else null,
                                enabled = !state.isRunning && backend !in state.blocked,
                            )
                        }
                    }
                    state.blocked.forEach { (backend, why) ->
                        Text("$backend not available: $why", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (state.isRunning) RunningCard(state.status, onStop = viewModel::stop)
                Button(onClick = viewModel::run, enabled = !state.isRunning, modifier = Modifier.fillMaxWidth()) {
                    Icon(AppIcons.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Run benchmark")
                }
                if (!state.isRunning && state.results.isEmpty()) {
                    Text(state.status, style = MaterialTheme.typography.bodyMedium, color = if (state.status.startsWith("Failed")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (state.results.isNotEmpty()) Results(state.results, state.representative, onRunAgain = viewModel::run)
                if (state.results.isNotEmpty() && state.shareAvailable) {
                    CommunityShareCard(state, preview = viewModel::sharePreview, onShare = viewModel::shareAnonymously, onAlways = viewModel::setAlwaysShare)
                }
                if (state.results.isNotEmpty()) {
                    OutlinedButton(onClick = { context.startActivity(viewModel.shareIntent()) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(AppIcons.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Share JSON")
                    }
                }
                BackgroundCard(state.backgroundEnabled, onChange = viewModel::setBackground)
            }
        }
    }
}

/** Setting plus status: background benchmark on/off, last run, results waiting to share, last upload. */
@Composable
private fun BackgroundCard(enabled: Boolean, onChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) } // re-reads the status after a button press
    val status = remember(tick, enabled) { backgroundStatus(context) }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Benchmark in the background", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Measures each downloaded model once (again after updates), when the chat isn’t using it and the battery isn’t low. Works with the app closed, never downloads or changes your model.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = enabled, onCheckedChange = onChange)
            }
            if (enabled) {
                status.lines.forEach { (label, value, isError) ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(value, style = MaterialTheme.typography.bodyMedium, color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (status.canShare) FilledTonalButton(onClick = { BackgroundBenchmarks.acceptSharing(context); tick++ }) { Text("Share anonymously") }
                    TextButton(onClick = { BackgroundBenchmarks.runNow(context); tick++ }) { Text("Run now") }
                    TextButton(onClick = { tick++ }) { Text("Refresh") }
                }
            }
        }
    }
}

/** Opt-in anonymous sharing (T24 design): see exactly what's sent, share once, or always. */
@Composable
private fun CommunityShareCard(state: BenchmarkUiState, preview: () -> String, onShare: () -> Unit, onAlways: (Boolean) -> Unit) {
    var showPreview by remember { mutableStateOf(false) }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Help others pick a model", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text("Share these numbers anonymously: phone model, chip, Android version, RAM in GB, the month and the speeds. No prompts, no answers, no IDs.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
            when (state.share) {
                ShareStatus.Sent -> Text("Shared. Thank you!", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
                ShareStatus.Failed -> Text("Couldn’t share. Check your connection and try again.", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                else -> Unit
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { showPreview = true }) { Text("See what’s shared") }
                if (state.share != ShareStatus.Sent) FilledTonalButton(onClick = onShare, enabled = state.share != ShareStatus.Sending) {
                    Text(if (state.share == ShareStatus.Sending) "Sharing…" else "Share anonymously")
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Share automatically after each run", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.weight(1f))
                Switch(checked = state.alwaysShare, onCheckedChange = onAlways)
            }
        }
    }
    if (showPreview) {
        AlertDialog(
            onDismissRequest = { showPreview = false },
            title = { Text("What’s shared") },
            text = { Text(preview(), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { showPreview = false }) { Text("Close") } },
        )
    }
}

@Composable
private fun DeviceCard(state: BenchmarkUiState) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(AppIcons.PhoneAndroid, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Text(state.deviceName.ifEmpty { "This phone" }, style = MaterialTheme.typography.titleMedium)
            }
            if (state.deviceDetails.isNotEmpty()) Text(state.deviceDetails, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (state.deviceAdvice.isNotEmpty()) Text(state.deviceAdvice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun RunningCard(status: String, onStop: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(status, style = MaterialTheme.typography.titleMedium)
            Text("3 prompts, 1 warm-up and 3 measured runs each. Keep the app open and the screen on.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedButton(onClick = onStop) { Icon(AppIcons.Stop, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Stop") }
        }
    }
}

@Composable
private fun Results(results: List<BenchmarkResult>, representative: Boolean, onRunAgain: () -> Unit) {
    val main = headlineResult(results)
    if (!representative) InfoBanner(BannerKind.Warning, "The phone got hot during this run, so these numbers are lower than normal. Let it cool and run again.", actionLabel = "Run again", onAction = onRunAgain)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Results · median of ${main.repeats}", style = MaterialTheme.typography.titleMedium)
        Text(if (representative) "Representative" else "Not representative", style = MaterialTheme.typography.labelMedium,
            color = if (representative) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error)
    }
    val worst = worstHeat(results)
    val cards = listOf(
        Triple("Load", splitMs(main.initMs), AppIcons.Download),
        Triple("First token", splitMs(main.timeToFirstTokenMs), AppIcons.Bolt),
        Triple("Prefill", main.prefillTokensPerSecond.oneDecimal() to "tok/s", AppIcons.Bolt),
        Triple("Decode", main.decodeTokensPerSecond.oneDecimal() to "tok/s", AppIcons.Bolt),
        Triple("Peak memory", (main.peakMemoryMb?.let { if (it >= 1024) String.format(Locale.ROOT, "%.1f", it / 1024.0) to "GB" else "$it" to "MB" } ?: ("n/a" to "")), AppIcons.Memory),
        Triple("Heat", heatLabel(worst) to "", AppIcons.Thermostat),
    )
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp), maxItemsInEachRow = 3) {
        cards.forEach { (label, vu, icon) ->
            MetricCard(label, vu.first, vu.second, icon, modifier = Modifier.weight(1f).widthIn(min = 150.dp),
                valueColor = if (label == "Heat" && worst.isThrottling) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.Unspecified)
        }
    }
    Text("Per prompt", style = MaterialTheme.typography.titleSmall)
    results.forEach { r ->
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("${r.promptId.replaceFirstChar { it.uppercase() }} prompt · ${r.backend}", style = MaterialTheme.typography.labelLarge)
            Text(benchmarkSummaryLines(r).joinToString("\n"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The result shown in the metric cards: the medium prompt when present, else the first. */
internal fun headlineResult(results: List<BenchmarkResult>): BenchmarkResult = results.firstOrNull { it.promptId == "medium" } ?: results.first()

/** Hottest known state across the runs; UNKNOWN only when no run could read it. */
internal fun worstHeat(results: List<BenchmarkResult>): ThermalLevel =
    results.map { it.worstThermal }.filter { it != ThermalLevel.UNKNOWN }.maxOrNull() ?: ThermalLevel.UNKNOWN

internal fun heatLabel(level: ThermalLevel): String = when (level) {
    ThermalLevel.UNKNOWN -> "Unknown"
    ThermalLevel.NONE -> "Normal"
    else -> level.name.lowercase().replaceFirstChar(Char::uppercase)
}

private fun splitMs(ms: Double): Pair<String, String> = if (ms >= 1000) (ms / 1000).oneDecimal() to "s" else ms.toLong().toString() to "ms"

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
