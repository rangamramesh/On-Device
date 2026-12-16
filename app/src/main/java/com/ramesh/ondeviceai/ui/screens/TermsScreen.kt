package com.ramesh.ondeviceai.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ramesh.ondeviceai.ui.theme.AppIcons

/** The app's Terms of Use, read from assets/terms_of_use.md. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TermsScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val blocks = remember { termsBlocks(runCatching { context.assets.open("terms_of_use.md").bufferedReader().use { it.readText() } }.getOrDefault("")) }
    Scaffold(topBar = {
        TopAppBar(title = { Text("Terms of Use") }, navigationIcon = { IconButton(onClick = onBack) { Icon(AppIcons.ArrowBack, "Back") } })
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 720.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp).navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                blocks.forEach { (kind, text) ->
                    when (kind) {
                        TermsBlock.Title -> Unit // already in the top bar
                        TermsBlock.Heading -> Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                        TermsBlock.Bullet -> Text("•  $text", style = MaterialTheme.typography.bodyMedium)
                        TermsBlock.Paragraph -> Text(text, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

internal enum class TermsBlock { Title, Heading, Bullet, Paragraph }

/** Tiny Markdown reader for the terms file: "# ", "## ", "- " and paragraphs. */
internal fun termsBlocks(md: String): List<Pair<TermsBlock, String>> =
    md.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { line ->
        when {
            line.startsWith("## ") -> TermsBlock.Heading to line.removePrefix("## ")
            line.startsWith("# ") -> TermsBlock.Title to line.removePrefix("# ")
            line.startsWith("- ") -> TermsBlock.Bullet to line.removePrefix("- ")
            else -> TermsBlock.Paragraph to line
        }
    }
