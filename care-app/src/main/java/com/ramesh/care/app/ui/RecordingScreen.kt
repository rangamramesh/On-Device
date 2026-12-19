package com.ramesh.care.app.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ramesh.care.android.ble.ConnectionState
import com.ramesh.care.android.ble.DeviceStatus
import com.ramesh.care.app.Visit
import com.ramesh.care.app.ui.theme.CareIcons
import kotlinx.coroutines.flow.StateFlow

private const val BARS = 36

@Composable
fun RecordingScreen(
    visit: Visit,
    level: StateFlow<Float>,
    elapsedSeconds: Double,
    devices: List<DeviceStatus>,
    onDiscard: () -> Unit,
    onFinish: () -> Unit,
    onDevices: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    val history = remember { mutableStateListOf<Float>().apply { repeat(BARS) { add(0f) } } }
    LaunchedEffect(level) {
        level.collect { l ->
            history.add(l)
            if (history.size > BARS) history.removeAt(0)
        }
    }
    val pulse by rememberInfiniteTransition(label = "rec").animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "dot")
    val connected = devices.filter { it.state == ConnectionState.CONNECTED }

    Column(modifier.fillMaxSize()) {
        ScreenHeader(visit.patient, "Besuch ${visit.time} · ${visit.address}", onBack = onDiscard, backIcon = CareIcons.Close, backLabel = "Diktat verwerfen", actions = {
            Row(
                Modifier.clip(RoundedCornerShape(8.dp)).background(c.surfaceContainerHigh).padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(CareIcons.Lock, null, Modifier.size(14.dp), tint = c.onSurfaceVariant)
                Text("Auf dem Gerät", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
            }
        })

        Column(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(
                Modifier.clip(RoundedCornerShape(16.dp)).background(c.errorContainer).padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.size(10.dp).alpha(pulse).clip(CircleShape).background(c.error))
                Text("Aufnahme läuft", style = MaterialTheme.typography.titleSmall, color = c.onErrorContainer)
            }
            val s = elapsedSeconds.toInt()
            Text(
                "%02d:%02d".format(s / 60, s % 60),
                fontFamily = FontFamily.Monospace, fontSize = 64.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.semantics { contentDescription = "Aufnahmedauer ${s / 60} Minuten ${s % 60} Sekunden" },
            )
            Row(Modifier.fillMaxWidth().height(120.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
                history.forEach { l ->
                    Box(Modifier.width(5.dp).height((8 + l * 104).dp).clip(RoundedCornerShape(3.dp)).background(if (l > 0.02f) c.primary else c.outlineVariant))
                }
            }
            Surface(shape = RoundedCornerShape(16.dp), color = c.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Sprechen Sie einfach frei. Hilfreich sind:", style = MaterialTheme.typography.titleSmall)
                    listOf("Vitalwerte" to "Leistungen", "Beobachtungen" to "Aussagen", "Nächste Schritte" to "Besonderheiten").forEach { (a, b) ->
                        Row { Text("• $a", Modifier.weight(1f), color = c.onSurfaceVariant); Text("• $b", Modifier.weight(1f), color = c.onSurfaceVariant) }
                    }
                }
            }
            Surface(onClick = onDevices, shape = RoundedCornerShape(22.dp), color = c.secondaryContainer, contentColor = c.onSecondaryContainer, modifier = Modifier.heightIn(min = 44.dp)) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(CareIcons.Bluetooth, null, Modifier.size(16.dp))
                    Text(
                        when {
                            connected.isNotEmpty() -> "${connected.joinToString { it.device.name }} verbunden · Messwerte kommen automatisch"
                            devices.isNotEmpty() -> "Messgerät einschalten oder messen – es verbindet sich selbst"
                            else -> "Messgerät koppeln"
                        },
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 40.dp), horizontalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.Top) {
            FilledTonalIconButton(onClick = onDiscard, modifier = Modifier.padding(top = 16.dp).size(56.dp)) { Icon(CareIcons.Trash, contentDescription = "Verwerfen") }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                FilledIconButton(onClick = onFinish, modifier = Modifier.size(88.dp), shape = CircleShape, colors = IconButtonDefaults.filledIconButtonColors(containerColor = c.primary)) {
                    Icon(CareIcons.Stop, contentDescription = null, Modifier.size(32.dp))
                }
                Spacer(Modifier.height(8.dp))
                Text("Fertig", style = MaterialTheme.typography.titleSmall)
            }
            Spacer(Modifier.size(56.dp)) // keeps "Fertig" centred; pause comes with offline drafts (Phase 2)
        }
    }
}
