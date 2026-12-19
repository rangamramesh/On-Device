package com.ramesh.care.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ramesh.care.app.Visit
import com.ramesh.care.app.VisitStatus
import com.ramesh.care.app.i18n.LocalStrings
import com.ramesh.care.app.ui.theme.CareIcons
import com.ramesh.care.core.i18n.Language
import com.ramesh.care.app.ui.theme.CareTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TodayScreen(visits: List<Visit>, onDictate: (Visit) -> Unit, onSettings: () -> Unit, onLanguage: (Language) -> Unit, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val open = visits.filter { it.status == VisitStatus.OPEN }
    val next = open.firstOrNull()
    val later = open.drop(1)
    val done = visits.filter { it.status == VisitStatus.DOCUMENTED }
    val date = remember(s) { SimpleDateFormat(s.datePattern, s.locale).format(Date()) }

    Column(modifier.fillMaxSize()) {
        ScreenHeader(s.today, s.visitsCount(date, visits.size), actions = {
            LanguageSwitch(s.language, onLanguage)
            IconButton(onClick = onSettings) { Icon(CareIcons.Sliders, contentDescription = s.settingsCd) }
        })
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item { PrivacyChip() }
            item { ProgressCard(done.size, visits.size) }
            if (next != null) {
                item { SectionLabel(s.nextVisit) }
                item { NextVisitCard(next) { onDictate(next) } }
            }
            if (later.isNotEmpty()) {
                item { SectionLabel(s.later) }
                item { VisitList(later, onDictate) }
            }
            if (done.isNotEmpty()) {
                item { SectionLabel(s.done) }
                item { VisitList(done, onDictate) }
            }
        }
        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
            NavigationBarItem(selected = true, onClick = {}, icon = { Icon(CareIcons.Calendar, null) }, label = { Text(s.navTour) })
            NavigationBarItem(selected = false, onClick = {}, enabled = false, icon = { Icon(CareIcons.Users, null) }, label = { Text(s.navPatients) })
            NavigationBarItem(selected = false, onClick = {}, enabled = false, icon = { Icon(CareIcons.File, null) }, label = { Text(s.navReports) })
        }
    }
}

@Composable
private fun PrivacyChip() {
    val extra = CareTheme.extra
    val s = LocalStrings.current
    Row(
        Modifier.clip(RoundedCornerShape(12.dp)).background(extra.successContainer).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(CareIcons.ShieldCheck, null, Modifier.size(18.dp), tint = extra.onSuccessContainer)
        Text(s.privacyChip, style = MaterialTheme.typography.labelMedium, color = extra.onSuccessContainer)
    }
}

@Composable
private fun ProgressCard(done: Int, total: Int) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(LocalStrings.current.documented(done, total), style = MaterialTheme.typography.titleSmall)
            LinearProgressIndicator(
                progress = { if (total == 0) 0f else done.toFloat() / total },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                trackColor = MaterialTheme.colorScheme.outlineVariant,
                drawStopIndicator = {},
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NextVisitCard(visit: Visit, onDictate: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val s = LocalStrings.current
    Surface(shape = RoundedCornerShape(28.dp), color = c.primaryContainer, contentColor = c.onPrimaryContainer) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Initials(visit.initials, c.primary, c.onPrimary)
                Column {
                    Text(visit.patient(s), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
                    Text("${visit.time} · ${s.minutes(visit.durationMinutes)}", style = MaterialTheme.typography.bodyMedium)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(CareIcons.MapPin, null, Modifier.size(18.dp))
                Text(visit.address, style = MaterialTheme.typography.bodyMedium)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                visit.tags.forEach { Tag(it.label(s.language), Color.White.copy(alpha = 0.6f), c.onPrimaryContainer, modifier = Modifier.heightIn(min = 28.dp)) }
            }
            Button(onClick = onDictate, modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(28.dp)) {
                Icon(CareIcons.Mic, null, Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(s.dictateVisit, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun VisitList(visits: List<Visit>, onOpen: (Visit) -> Unit) {
    val c = MaterialTheme.colorScheme
    val s = LocalStrings.current
    Surface(shape = RoundedCornerShape(16.dp), color = c.surfaceContainerLowest) {
        Column {
            visits.forEachIndexed { i, v ->
                if (i > 0) HorizontalDivider(Modifier.padding(start = 74.dp), color = c.surfaceContainerHigh)
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = s.dictate) { onOpen(v) }.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(v.time, Modifier.width(44.dp), style = MaterialTheme.typography.titleSmall, color = c.primary)
                    Column(Modifier.weight(1f)) {
                        Text(v.patient(s), style = MaterialTheme.typography.bodyLarge)
                        val sub = if (v.status == VisitStatus.DOCUMENTED) s.reportSaved else v.tags.joinToString(" · ") { it.label(s.language) }
                        Text(sub, style = MaterialTheme.typography.bodySmall, color = if (v.status == VisitStatus.DOCUMENTED) CareTheme.extra.success else c.onSurfaceVariant)
                    }
                    Icon(if (v.status == VisitStatus.DOCUMENTED) CareIcons.Check else CareIcons.Chevron, null, Modifier.size(20.dp), tint = c.outline)
                }
            }
        }
    }
}
