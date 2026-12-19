package com.ramesh.care.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.ramesh.care.android.SpeechDownloadState
import com.ramesh.care.android.ble.ConnectionState
import com.ramesh.care.android.ble.DeviceStatus
import com.ramesh.care.android.ble.ScannedDevice
import com.ramesh.care.app.i18n.LocalStrings
import com.ramesh.care.app.ui.theme.CareIcons
import com.ramesh.care.core.i18n.Language
import com.ramesh.care.app.ui.theme.CareTheme
import com.ramesh.care.core.speech.SpeechModelSpec
import com.ramesh.gemmarouter.EngineState
import kotlinx.coroutines.flow.Flow
import java.io.File

/** What the settings screen needs to know and do. */
class SettingsModel(
    val speechModels: List<SpeechModelSpec>,
    val recommendedId: String?,
    val installed: Set<String>,
    val download: (String) -> Flow<SpeechDownloadState>,
    val reportModel: File?,
    val reportState: EngineState,
    val totalRamGb: Double,
    val onDownload: (String) -> Unit,
    val onDelete: (SpeechModelSpec) -> Unit,
    val onRefresh: () -> Unit,
    val onDevices: () -> Unit,
    val onLanguage: (Language) -> Unit,
)

@Composable
fun SettingsScreen(m: SettingsModel, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val extra = CareTheme.extra
    val str = LocalStrings.current
    Column(modifier.fillMaxSize()) {
        ScreenHeader(str.modelsAndPrivacy, onBack = onBack)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            item {
                Surface(shape = RoundedCornerShape(28.dp), color = extra.successContainer, contentColor = extra.onSuccessContainer) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Surface(shape = CircleShape, color = extra.success, contentColor = c.onPrimary, modifier = Modifier.size(44.dp)) {
                                Icon(CareIcons.ShieldCheck, null, Modifier.padding(11.dp))
                            }
                            Text(str.privacyTitle, style = MaterialTheme.typography.titleMedium)
                        }
                        str.privacyPoints.forEach {
                            Text("✓ $it", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            item {
                Surface(shape = RoundedCornerShape(16.dp), color = c.surfaceContainerLowest) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(str.languageTitle, style = MaterialTheme.typography.bodyLarge)
                            Text(str.languageHelp, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                        }
                        LanguageSwitch(str.language, m.onLanguage)
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionLabel(str.speechRecognition)
                    m.speechModels.forEach { spec -> SpeechModelCard(spec, spec.id == m.recommendedId, spec.id in m.installed, m) }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionLabel(str.reportWriting)
                    Surface(shape = RoundedCornerShape(16.dp), color = c.surfaceContainerLowest, border = BorderStroke(1.dp, c.surfaceContainerHigh)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.Top) {
                                Column(Modifier.weight(1f)) {
                                    Text(m.reportModel?.name ?: str.noReportModel, style = MaterialTheme.typography.titleMedium)
                                    Text(str.reportModelSubtitle, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                                }
                                when {
                                    m.reportState == EngineState.Ready -> Tag(str.active, c.primaryContainer, c.onPrimaryContainer)
                                    m.reportModel != null -> Tag(str.ready, c.surfaceContainerHigh, c.onSurfaceVariant)
                                }
                            }
                            Text(
                                if (m.reportModel == null) str.noReportModelHelp
                                else str.ramHelp(formatNumber(Math.round(m.totalRamGb * 10) / 10.0, str.language)),
                                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                            )
                            (m.reportState as? EngineState.Error)?.let { Text(it.message, style = MaterialTheme.typography.bodySmall, color = c.error) }
                            TextButton(onClick = m.onRefresh, contentPadding = PaddingValues(0.dp)) { Text(str.searchAgain) }
                        }
                    }
                }
            }
            item {
                Surface(onClick = m.onDevices, shape = RoundedCornerShape(16.dp), color = c.surfaceContainerLowest) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(CareIcons.Bluetooth, null, tint = c.primary)
                        Text(str.measuringDevices, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Icon(CareIcons.Chevron, null, tint = c.outline)
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeechModelCard(spec: SpeechModelSpec, recommended: Boolean, installed: Boolean, m: SettingsModel) {
    val c = MaterialTheme.colorScheme
    val str = LocalStrings.current
    val download by m.download(spec.id).collectAsState(SpeechDownloadState.NotStarted)
    // A finished background download: re-check what is installed
    LaunchedEffect(download) { if (download == SpeechDownloadState.Done && !installed) m.onRefresh() }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = c.surfaceContainerLowest,
        border = if (recommended && installed) BorderStroke(2.dp, c.primary) else BorderStroke(1.dp, c.surfaceContainerHigh),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(spec.displayName, style = MaterialTheme.typography.titleMedium)
                    Text(str.languagesAndSize(spec.languages.size, spec.approxSizeMb), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
                if (installed && recommended) Tag(str.active, c.primaryContainer, c.onPrimaryContainer)
            }
            if (recommended) Tag(str.recommended, c.surfaceContainer, c.onSurfaceVariant)
            when (val d = download) {
                is SpeechDownloadState.Running -> {
                    Row { Text(str.downloading, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall); Text("${(d.fraction * 100).toInt()} %", style = MaterialTheme.typography.bodySmall) }
                    LinearProgressIndicator(progress = { d.fraction }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)), drawStopIndicator = {})
                }
                SpeechDownloadState.Queued -> Text(str.waitingForWifi, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                is SpeechDownloadState.Failed -> Text(str.downloadFailed(d.message), style = MaterialTheme.typography.bodySmall, color = c.error)
                SpeechDownloadState.Done, SpeechDownloadState.NotStarted -> Unit
            }
            if (!installed && download !is SpeechDownloadState.Running && download != SpeechDownloadState.Queued) {
                Button(onClick = { m.onDownload(spec.id) }) { Icon(CareIcons.Download, null, Modifier.size(18.dp)); Text("  " + str.download(spec.approxSizeMb)) }
            }
            if (installed) {
                TextButton(onClick = { m.onDelete(spec) }, contentPadding = PaddingValues(0.dp)) { Text(str.deleteFromPhone) }
            }
        }
    }
}

/** What the devices screen needs. */
class DevicesModel(
    val bluetoothReady: Boolean,
    val paired: List<DeviceStatus>,
    val scanned: List<ScannedDevice>,
    val scanning: Boolean,
    val onScan: () -> Unit,
    val onStopScan: () -> Unit,
    val onPair: (ScannedDevice) -> Unit,
    val onForget: (String) -> Unit,
    val onRequestBluetooth: () -> Unit,
)

@Composable
fun DevicesScreen(m: DevicesModel, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val str = LocalStrings.current
    Column(modifier.fillMaxSize()) {
        ScreenHeader(str.measuringDevices, onBack = onBack)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            item {
                Text(
                    str.devicesIntro,
                    Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant,
                )
            }
            if (!m.bluetoothReady) item {
                Surface(shape = RoundedCornerShape(16.dp), color = c.tertiaryContainer, contentColor = c.onTertiaryContainer) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(str.bluetoothOff, style = MaterialTheme.typography.titleSmall)
                        Button(onClick = m.onRequestBluetooth) { Text(str.allowBluetooth) }
                    }
                }
            }
            if (m.paired.isNotEmpty()) item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionLabel(str.paired)
                    m.paired.forEach { PairedCard(it, m.onForget) }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(str.nearby, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = c.onSurfaceVariant)
                        if (m.scanning) TextButton(onClick = m.onStopScan) { Text(str.searchingStop) }
                        else TextButton(onClick = m.onScan, enabled = m.bluetoothReady) { Text(str.search) }
                    }
                    if (m.scanned.isEmpty()) {
                        Text(
                            if (m.scanning) str.pressDeviceButton else str.tapSearch,
                            Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                        )
                    } else {
                        Surface(shape = RoundedCornerShape(16.dp), color = c.surfaceContainerLowest) {
                            Column {
                                m.scanned.forEachIndexed { i, d ->
                                    if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = c.surfaceContainerHigh)
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(d.displayName(str.language), style = MaterialTheme.typography.bodyLarge)
                                            Text(str.signal(d.kind.displayName(str.language), d.signal), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                                        }
                                        Button(onClick = { m.onPair(d) }) { Text(str.pair) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item {
                Surface(shape = RoundedCornerShape(16.dp), color = c.surfaceContainer) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(CareIcons.Mic, null, Modifier.size(18.dp), tint = c.onSurfaceVariant)
                        Text(str.noDeviceHint, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun PairedCard(status: DeviceStatus, onForget: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    val str = LocalStrings.current
    val name = status.device.displayName(str.language)
    val connected = status.state == ConnectionState.CONNECTED
    Surface(shape = RoundedCornerShape(16.dp), color = c.surfaceContainerLowest, border = if (connected) BorderStroke(2.dp, c.primary) else BorderStroke(1.dp, c.surfaceContainerHigh)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(CareIcons.Bluetooth, null, tint = if (connected) c.secondary else c.onSurfaceVariant)
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        status.error ?: when (status.state) {
                            ConnectionState.CONNECTED -> str.connected
                            ConnectionState.CONNECTING -> str.connecting
                            ConnectionState.DISCONNECTED -> str.disconnected
                            ConnectionState.FAILED -> str.connectionFailed
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (connected) CareTheme.extra.success else c.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { onForget(status.device.address) }) { Icon(CareIcons.Trash, contentDescription = str.removeCd(name)) }
            }
            status.lastReading?.let { r ->
                Surface(shape = RoundedCornerShape(12.dp), color = c.surfaceContainerLow) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(str.lastReading, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                            Text(r.vitals.joinToString(" · ") { "${it.type.label(str.language)} ${it.mainText(str.language)} ${it.unit}" }, style = MaterialTheme.typography.titleMedium)
                        }
                        Tag(str.inReport, CareTheme.extra.successContainer, CareTheme.extra.onSuccessContainer)
                    }
                }
            }
        }
    }
}
