package com.ramesh.ondeviceai.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ramesh.gemmarouter.benchmark.SharingConsent
import com.ramesh.gemmarouter.models.PrefsStore
import com.ramesh.ondeviceai.background.BackgroundBenchmarks
import com.ramesh.ondeviceai.background.BackgroundStore
import com.ramesh.ondeviceai.telemetry.Telemetry
import com.ramesh.ondeviceai.telemetry.TelemetryConsent
import com.ramesh.ondeviceai.ui.theme.AppIcons

/** Every data choice in one place: crash reports, usage statistics, benchmark sharing, background runs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyScreen(onBack: () -> Unit, onTerms: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val consent = remember { TelemetryConsent(context) }
    val sharing = remember { SharingConsent(PrefsStore(context, "gemma_router_sharing")) }
    var crash by remember { mutableStateOf(consent.crashReports) }
    var usage by remember { mutableStateOf(consent.usageStats) }
    var share by remember { mutableStateOf(sharing.isOptedIn) }
    var background by remember { mutableStateOf(BackgroundStore(context).enabled) }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Privacy") }, navigationIcon = { IconButton(onClick = onBack) { Icon(AppIcons.ArrowBack, "Back") } })
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 720.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp).navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    "Your chats never leave the phone unless an answer comes from the cloud. These switches cover everything else the app may send.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PrivacySwitch(
                    "Crash reports",
                    "If the app crashes or is closed by Android (e.g. out of memory), a report goes to the developer: phone model, Android version, which model and backend were in use, and memory. No chats.",
                    crash,
                ) { crash = it; Telemetry.setCrashReports(context, it) }
                HorizontalDivider()
                PrivacySwitch(
                    "Usage statistics",
                    "Anonymous counts of how the app is used: models downloaded, load times, answers on the phone or in the cloud. No chats, no ads.",
                    usage,
                ) { usage = it; Telemetry.setUsageStats(context, it) }
                HorizontalDivider()
                PrivacySwitch(
                    "Share benchmark results",
                    "Speeds measured on this phone help others pick a model: phone model, chip, Android version, RAM and timings.",
                    share,
                ) { on ->
                    share = on
                    if (on) BackgroundBenchmarks.acceptSharing(context) else { sharing.isOptedIn = false; BackgroundStore(context).consentAsked = true }
                }
                HorizontalDivider()
                PrivacySwitch(
                    "Benchmark in the background",
                    "Measures each downloaded model once, on the phone. Results stay here unless sharing is on.",
                    background,
                ) { background = it; BackgroundBenchmarks.setEnabled(context, it) }
                TextButton(onClick = onTerms) { Text("Terms of Use") }
            }
        }
    }
}

@Composable
private fun PrivacySwitch(title: String, text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
