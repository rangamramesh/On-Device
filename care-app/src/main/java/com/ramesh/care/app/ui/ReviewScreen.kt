package com.ramesh.care.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.ramesh.care.app.ReviewState
import com.ramesh.care.app.Visit
import com.ramesh.care.app.ui.theme.CareIcons
import com.ramesh.care.core.pipeline.DictationState
import com.ramesh.care.core.report.GermanNumbers
import com.ramesh.care.core.report.IssueSeverity
import com.ramesh.care.core.report.ValueSource
import com.ramesh.care.core.report.VitalSign
import com.ramesh.care.core.report.VitalType

/** Everything the review screen can do; kept in one object to keep the call site readable. */
class ReviewActions(
    val onBack: () -> Unit,
    val onSave: () -> Unit,
    val onAddToDictation: () -> Unit,
    val onEditVital: (Int, Double, Double?) -> Unit,
    val onApplySuggestion: (Int) -> Unit,
    val onConfirmVital: (Int) -> Unit,
    val onRemoveVital: (Int) -> Unit,
    val onAddVital: (VitalSign) -> Unit,
    val onToggleFollowUp: (Int) -> Unit,
    val onCorrectTranscript: (String) -> Unit,
)

@Composable
fun ReviewScreen(visit: Visit, state: ReviewState, dictation: DictationState, actions: ReviewActions, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    var editing by remember { mutableStateOf<Int?>(null) }
    var adding by remember { mutableStateOf(false) }
    var correcting by remember { mutableStateOf(false) }

    Column(modifier.fillMaxSize()) {
        ScreenHeader("Besuchsbericht", "${visit.patient} · heute ${visit.time}", onBack = actions.onBack)

        if (state.processing) {
            Processing(dictation, Modifier.weight(1f))
        } else {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                item { StatusBanner(state) }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionTitle("Vitalwerte", CareIcons.Activity)
                        state.report.vitals.forEachIndexed { i, v ->
                            VitalCard(v, state, i, onEdit = { editing = i }, actions)
                        }
                        OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
                            Icon(CareIcons.Plus, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Wert hinzufügen")
                        }
                    }
                }
                if (state.report.careTasks.isNotEmpty()) item {
                    ListSection("Leistungen", CareIcons.Clipboard, state.report.careTasks.map { it.category.germanLabel to it.description }, c.primaryContainer, c.onPrimaryContainer)
                }
                if (state.report.observations.isNotEmpty()) item {
                    ListSection("Beobachtungen", CareIcons.Eye, state.report.observations.map { it.category.germanLabel to it.text }, c.surfaceContainerHigh, c.onSurfaceVariant)
                }
                if (state.report.patientStatements.isNotEmpty()) item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionTitle("Aussagen", CareIcons.Message)
                        state.report.patientStatements.forEach {
                            Surface(shape = RoundedCornerShape(16.dp), color = c.secondaryContainer, contentColor = c.onSecondaryContainer) {
                                Text("„$it“", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
                if (state.report.followUps.isNotEmpty()) item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionTitle("Nächste Schritte", CareIcons.Arrow)
                        state.report.followUps.forEachIndexed { i, f ->
                            Surface(onClick = { actions.onToggleFollowUp(i) }, shape = RoundedCornerShape(16.dp), color = c.surfaceContainerLowest) {
                                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = i in state.followUpsDone, onCheckedChange = { actions.onToggleFollowUp(i) })
                                    Text(f, style = MaterialTheme.typography.bodyLarge)
                                }
                            }
                        }
                    }
                }
                state.transcript?.let { t ->
                    item { TranscriptCard(t.text, "${modelName(t.modelId)} · ${t.audioSeconds.toInt()} s · auf dem Gerät", state, onCorrect = { correcting = true }) }
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(onClick = actions.onAddToDictation, modifier = Modifier.weight(1f).height(56.dp)) {
                Icon(CareIcons.Mic, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("Neu diktieren")
            }
            Button(onClick = actions.onSave, enabled = !state.processing, modifier = Modifier.weight(1.4f).height(56.dp)) {
                Icon(CareIcons.Check, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("Bericht speichern")
            }
        }
    }

    editing?.let { i ->
        state.report.vitals.getOrNull(i)?.let { v ->
            VitalDialog(v.type, v, onDismiss = { editing = null }, onDone = { a, b -> actions.onEditVital(i, a, b); editing = null }, onDelete = { actions.onRemoveVital(i); editing = null })
        }
    }
    if (adding) {
        AddVitalDialog(onDismiss = { adding = false }, onDone = { actions.onAddVital(it); adding = false })
    }
    if (correcting && state.transcript != null) {
        CorrectTranscriptDialog(state.transcript.text, onDismiss = { correcting = false }, onDone = { actions.onCorrectTranscript(it); correcting = false })
    }
}

@Composable
private fun Processing(dictation: DictationState, modifier: Modifier) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        CircularProgressIndicator()
        Spacer(Modifier.height(20.dp))
        val text = when (dictation) {
            is DictationState.Transcribing -> "Diktat wird erkannt … ${(dictation.progress * 100).toInt()} %"
            is DictationState.Extracting -> "Bericht wird erstellt …"
            else -> "Modelle werden geladen …"
        }
        Text(text, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text("Alles läuft auf diesem Gerät.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StatusBanner(state: ReviewState) {
    val c = MaterialTheme.colorScheme
    val (container, content, title, body) = when {
        state.error != null -> Banner(c.errorContainer, c.onErrorContainer, "Bericht unvollständig", state.error)
        state.hasErrors -> Banner(c.errorContainer, c.onErrorContainer, "Wert korrigieren", "Mindestens ein Wert ist nicht möglich. Bitte korrigieren, dann speichern.")
        state.openWarnings > 0 -> Banner(c.tertiaryContainer, c.onTertiaryContainer, if (state.openWarnings == 1) "1 Wert bitte prüfen" else "${state.openWarnings} Werte bitte prüfen", "Entwurf aus Ihrem Diktat. Erst nach Ihrer Prüfung wird gespeichert.")
        else -> Banner(c.primaryContainer, c.onPrimaryContainer, "Entwurf bereit", "Bitte kurz durchsehen und speichern.")
    }
    Surface(shape = RoundedCornerShape(16.dp), color = container, contentColor = content) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(CareIcons.Warning, null, Modifier.size(22.dp))
            Column { Text(title, style = MaterialTheme.typography.titleSmall); Text(body, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

private data class Banner(val container: androidx.compose.ui.graphics.Color, val content: androidx.compose.ui.graphics.Color, val title: String, val body: String)

@Composable
private fun VitalCard(v: VitalSign, state: ReviewState, index: Int, onEdit: () -> Unit, actions: ReviewActions) {
    val c = MaterialTheme.colorScheme
    val issues = state.issuesFor("vitals[$index]")
    val error = issues.any { it.severity == IssueSeverity.ERROR }
    val warning = issues.isNotEmpty() && !error
    val accent = if (error) c.error else c.tertiary
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = c.surfaceContainerLowest,
        border = if (issues.isEmpty()) BorderStroke(1.dp, c.surfaceContainerHigh) else BorderStroke(2.dp, accent),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(v.type.germanLabel, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(v.mainText(), style = MaterialTheme.typography.headlineMedium)
                        Text(v.unit, Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                    }
                }
                SourceTag(v.source)
                FilledTonalIconButton(onClick = onEdit, colors = if (issues.isEmpty()) IconButtonDefaults.filledTonalIconButtonColors() else IconButtonDefaults.filledTonalIconButtonColors(containerColor = if (error) c.errorContainer else c.tertiaryContainer)) {
                    Icon(CareIcons.Pencil, contentDescription = "${v.type.germanLabel} bearbeiten", Modifier.size(20.dp))
                }
            }
            issues.forEach { issue ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(CareIcons.Warning, null, Modifier.size(16.dp).padding(top = 2.dp), tint = accent)
                    Text(issue.message, style = MaterialTheme.typography.bodySmall, color = accent)
                }
            }
            if (warning) {
                val suggestion = state.suggestionFor(index)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (suggestion != null) {
                        Button(onClick = { actions.onApplySuggestion(index) }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = c.tertiary)) {
                            Text("${suggestion.mainText()} übernehmen")
                        }
                    }
                    OutlinedButton(onClick = { actions.onConfirmVital(index) }, modifier = Modifier.weight(1f)) { Text("${v.mainText()} behalten") }
                }
            }
        }
    }
}

@Composable
private fun SourceTag(source: ValueSource) {
    val c = MaterialTheme.colorScheme
    when (source) {
        ValueSource.DEVICE -> Tag("Gerät", c.secondaryContainer, c.onSecondaryContainer, CareIcons.Bluetooth)
        ValueSource.SPOKEN -> Tag("Gesprochen", c.surfaceContainerHigh, c.onSurfaceVariant, CareIcons.Mic)
        ValueSource.MANUAL -> Tag("Geprüft", c.surfaceContainerHigh, c.onSurfaceVariant, CareIcons.Check)
    }
    Spacer(Modifier.width(8.dp))
}

@Composable
private fun ListSection(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, items: List<Pair<String, String>>, tagColor: androidx.compose.ui.graphics.Color, tagText: androidx.compose.ui.graphics.Color) {
    val c = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(title, icon)
        Surface(shape = RoundedCornerShape(16.dp), color = c.surfaceContainerLowest) {
            Column {
                items.forEachIndexed { i, (tag, text) ->
                    if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = c.surfaceContainerHigh)
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Tag(tag, tagColor, tagText)
                        Text(text, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun TranscriptCard(text: String, meta: String, state: ReviewState, onCorrect: () -> Unit) {
    val c = MaterialTheme.colorScheme
    // Highlight numbers the nurse should compare with flagged values
    val flagged = state.issues.isNotEmpty()
    val numbers = if (flagged) GermanNumbers.extractWithPositions(text).map { it.first } else emptyList()
    val annotated = buildAnnotatedString {
        var last = 0
        Regex("""\d+(?:[.,]\d+)?""").findAll(text).forEach { m ->
            append(text.substring(last, m.range.first))
            if (m.range.first in numbers) withStyle(SpanStyle(background = c.tertiaryContainer, color = c.onTertiaryContainer)) { append(m.value) } else append(m.value)
            last = m.range.last + 1
        }
        append(text.substring(last))
    }
    Surface(shape = RoundedCornerShape(16.dp), color = c.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Ihr Diktat", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Text(meta, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
            Text(annotated, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            TextButton(onClick = onCorrect, contentPadding = PaddingValues(0.dp)) { Text("Text korrigieren und neu auswerten") }
        }
    }
}

@Composable
private fun VitalDialog(type: VitalType, current: VitalSign?, onDismiss: () -> Unit, onDone: (Double, Double?) -> Unit, onDelete: (() -> Unit)?) {
    val bp = type == VitalType.BLOOD_PRESSURE
    var a by remember { mutableStateOf(current?.value?.let(::formatNumber).orEmpty()) }
    var b by remember { mutableStateOf(current?.secondaryValue?.let(::formatNumber).orEmpty()) }
    val av = parseDecimal(a)
    val bv = parseDecimal(b)
    val valid = av != null && (!bp || bv != null)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(type.germanLabel) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(a, { a = it }, label = { Text(if (bp) "Systolisch" else "Wert (${type.defaultUnit})") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                if (bp) OutlinedTextField(b, { b = it }, label = { Text("Diastolisch") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            }
        },
        confirmButton = { TextButton(onClick = { onDone(av!!, if (bp) bv else null) }, enabled = valid) { Text("Übernehmen") } },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Entfernen") }
                TextButton(onClick = onDismiss) { Text("Abbrechen") }
            }
        },
    )
}

@Composable
private fun AddVitalDialog(onDismiss: () -> Unit, onDone: (VitalSign) -> Unit) {
    var type by remember { mutableStateOf<VitalType?>(null) }
    val chosen = type
    if (chosen == null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Wert hinzufügen") },
            text = { Column { VitalType.entries.forEach { t -> DropdownMenuItem(text = { Text(t.germanLabel) }, onClick = { type = t }) } } },
            confirmButton = {},
            dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
        )
    } else {
        VitalDialog(chosen, null, onDismiss, onDone = { a, b -> onDone(VitalSign(chosen, a, b, source = ValueSource.MANUAL)) }, onDelete = null)
    }
}

@Composable
private fun CorrectTranscriptDialog(text: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var value by remember { mutableStateOf(text) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Diktat korrigieren") },
        text = { OutlinedTextField(value, { value = it }, minLines = 5, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(onClick = { onDone(value) }, enabled = value.isNotBlank()) { Text("Neu auswerten") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

private fun modelName(id: String) = when {
    id.startsWith("parakeet") -> "Parakeet"
    id.startsWith("whisper") -> "Whisper"
    else -> id
}
