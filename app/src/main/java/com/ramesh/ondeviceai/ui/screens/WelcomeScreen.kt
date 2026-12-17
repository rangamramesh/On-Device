package com.ramesh.ondeviceai.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.ramesh.ondeviceai.ui.components.IconTile
import com.ramesh.ondeviceai.ui.theme.AppIcons

/** First-launch screen (Figma "01 Welcome"). */
@Composable
fun WelcomeScreen(onGetModel: () -> Unit, onSkip: () -> Unit, onTerms: () -> Unit = {}) {
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) {
        Box(contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 600.dp).fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                    Spacer(Modifier.height(16.dp))
                    IconTile(AppIcons.AutoAwesome, size = 72)
                    Text("Private AI that runs on your phone", style = MaterialTheme.typography.headlineMedium)
                    Text("Gemma answers right here, offline. When your phone can’t, you choose whether the cloud may help.",
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Feature(AppIcons.PhoneAndroid, "Runs on your phone", "Picks the Gemma model your phone can handle.")
                    Feature(AppIcons.Lock, "Phone only mode", "Nothing you type leaves the device.")
                    Feature(AppIcons.Cloud, "Cloud when you allow it", "Used only if the phone is too slow, hot or low on memory.")
                }
                Button(onClick = onGetModel, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Icon(AppIcons.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Get a model")
                }
                TextButton(onClick = onSkip, modifier = Modifier.fillMaxWidth()) { Text("I already copied a model with adb") }
                // Usage statistics are off until the user ticks this (or turns them on in Privacy)
                val context = androidx.compose.ui.platform.LocalContext.current
                var usage by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(com.ramesh.ondeviceai.telemetry.TelemetryConsent(context).usageStats) }
                androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    androidx.compose.material3.Checkbox(checked = usage, onCheckedChange = {
                        usage = it
                        com.ramesh.ondeviceai.telemetry.Telemetry.setUsageStats(context, it)
                    })
                    Text("Help improve the app with anonymous usage statistics (no chats, no ads). You can change this in Privacy.", style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = onTerms, modifier = Modifier.fillMaxWidth()) {
                    Text("By continuing you agree to the Terms of Use", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun Feature(icon: ImageVector, title: String, body: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        IconTile(icon, size = 40, container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer, circle = true)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
