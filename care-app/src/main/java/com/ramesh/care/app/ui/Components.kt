package com.ramesh.care.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ramesh.care.app.i18n.LocalStrings
import com.ramesh.care.app.ui.theme.CareIcons
import com.ramesh.care.core.report.VitalSign
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.ramesh.care.core.i18n.Language
import com.ramesh.care.core.report.formatValue

/** Header used by every screen: optional back button, title, subtitle, actions. */
@Composable
fun ScreenHeader(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    backIcon: ImageVector = CareIcons.Back,
    backLabel: String = LocalStrings.current.let { if (it.language == Language.DE) "Zurück" else "Back" },
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.padding(start = if (onBack != null) 4.dp else 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) { Icon(backIcon, contentDescription = backLabel) }
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        actions()
    }
}

/** Small rounded label ("Gerät", "Aktiv", a care-task category). */
@Composable
fun Tag(text: String, container: Color, content: Color, icon: ImageVector? = null, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(8.dp)).background(container).padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(12.dp), tint = content)
        Text(text, style = MaterialTheme.typography.labelSmall, color = content)
    }
}

/** Section title with a teal icon, as in the review screen. */
@Composable
fun SectionTitle(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier) {
    Row(modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

/** Grey section label ("Später", "Gekoppelt"). */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Round avatar with initials. */
@Composable
fun Initials(text: String, container: Color, content: Color, size: Int = 48) {
    Box(Modifier.size(size.dp).clip(RoundedCornerShape(50)).background(container), contentAlignment = Alignment.Center) {
        Text(text, color = content, style = MaterialTheme.typography.titleMedium)
    }
}

/** 37.8 in English, 37,8 in German; whole numbers without decimals. */
fun formatNumber(v: Double, language: Language = Language.EN): String = formatValue(v, language)

fun VitalSign.mainText(language: Language = Language.EN): String =
    if (secondaryValue != null) "${formatNumber(value, language)}/${formatNumber(secondaryValue!!, language)}" else formatNumber(value, language)

/** The EN | DE switch. Each half is a radio button for accessibility services. */
@Composable
fun LanguageSwitch(current: Language, onChange: (Language) -> Unit, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier.clip(RoundedCornerShape(20.dp)).border(1.dp, c.outline, RoundedCornerShape(20.dp)).selectableGroup(),
    ) {
        Language.entries.forEach { lang ->
            val selected = lang == current
            Box(
                Modifier
                    .size(width = 48.dp, height = 40.dp)
                    .background(if (selected) c.secondaryContainer else Color.Transparent)
                    .selectable(selected = selected, role = Role.RadioButton, onClick = { onChange(lang) })
                    .semantics { contentDescription = if (lang == Language.DE) "Deutsch" else "English" },
                contentAlignment = Alignment.Center,
            ) {
                Text(lang.name, style = MaterialTheme.typography.labelLarge, color = if (selected) c.onSecondaryContainer else c.onSurfaceVariant)
            }
        }
    }
}

/** Parses "37,8" or "37.8"; null if not a number. */
fun parseDecimal(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
