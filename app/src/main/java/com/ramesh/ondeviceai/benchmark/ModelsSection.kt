package com.ramesh.ondeviceai.benchmark

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.alpha
import com.ramesh.gemmarouter.device.DeviceProfiler
import com.ramesh.gemmarouter.router.ModelSelector
import com.ramesh.ondeviceai.data.ModelFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.ramesh.gemmarouter.models.DownloadState
import com.ramesh.gemmarouter.models.HuggingFaceTokens
import com.ramesh.gemmarouter.models.LicenseAcceptance
import com.ramesh.gemmarouter.models.ModelCatalog
import com.ramesh.gemmarouter.models.ModelDownloads
import com.ramesh.gemmarouter.models.ModelSpec
import com.ramesh.ondeviceai.ui.components.BannerKind
import com.ramesh.ondeviceai.ui.components.IconTile
import com.ramesh.ondeviceai.ui.components.InfoBanner
import com.ramesh.ondeviceai.ui.theme.AppIcons

/** Models screen (Figma "07 Models"): Hugging Face token, then each catalog model with its download state. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    Scaffold(topBar = {
        TopAppBar(title = { Text("Models") }, navigationIcon = { IconButton(onClick = onBack) { Icon(AppIcons.ArrowBack, "Back") } })
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 840.dp).fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
                ModelsSection()
            }
        }
    }
}

/** Token entry, then the catalog sorted for this phone: best fit, also runs, too big. */
@Composable
fun ModelsSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val catalog = remember { runCatching { ModelCatalog.loadDefault(context) }.getOrNull() } ?: return
    val tokens = remember { HuggingFaceTokens.forDevice(context) }
    val acceptance = remember { LicenseAcceptance.forDevice(context) }
    val totalRamMb = remember { runCatching { DeviceProfiler.read(context).info.totalRamMb }.getOrDefault(0L) }
    val groups = remember(catalog, totalRamMb) { ModelSelector.groupForDevice(catalog, totalRamMb) }
    var hasToken by remember { mutableStateOf(tokens.hasToken()) }
    var askTermsFor by remember { mutableStateOf<ModelSpec?>(null) }
    var askDelete by remember { mutableStateOf<ModelSpec?>(null) }
    var showTooBig by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) } // re-reads download states after a delete
    var inUse by remember { mutableStateOf(runCatching { ModelFiles.resolve(context).name }.getOrDefault("")) }
    var accepted by remember { mutableStateOf(catalog.models.filter { acceptance.isAccepted(it) }.map { it.id }.toSet()) }

    @Composable
    fun row(spec: ModelSpec, badge: String?, tooBigReason: String?) = key(spec.id, refresh) {
        ModelRow(
            spec, termsAccepted = spec.id in accepted, inUse = spec.displayName == inUse, badge = badge, tooBigReason = tooBigReason,
            onAskTerms = { askTermsFor = spec }, onDelete = { askDelete = spec },
        ) { ModelDownloads.enqueue(context, spec) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            TokenField(hasToken = hasToken, onSave = { tokens.save(it); hasToken = true }, onClear = { tokens.clear(); hasToken = false })
            InfoBanner(BannerKind.Info, "Downloads use Wi-Fi only, resume if interrupted and are checked before use.")
        }
        if (totalRamMb <= 0) {
            SectionTitle("Models")
            Column { catalog.models.forEach { row(it, null, null) } }
        } else {
            groups.recommended?.let {
                SectionTitle("Best for this phone · ${groups.ramGb} GB RAM")
                row(it, "Recommended", null)
            }
            if (groups.alsoRuns.isNotEmpty()) {
                SectionTitle("Also runs on this phone")
                Column { groups.alsoRuns.forEach { row(it, null, null) } }
            }
            if (groups.recommended == null) {
                InfoBanner(BannerKind.Warning, "None of these models fit a ${groups.ramGb} GB phone. Answers will come from the cloud.", Modifier.padding(horizontal = 16.dp))
            }
            if (groups.tooBig.isNotEmpty()) {
                TextButton(onClick = { showTooBig = !showTooBig }, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text(if (showTooBig) "Hide models too big for this phone" else "Show ${groups.tooBig.size} model${if (groups.tooBig.size == 1) "" else "s"} too big for this phone")
                }
                if (showTooBig) Column { groups.tooBig.forEach { (spec, reason) -> row(spec, null, reason) } }
            }
        }
    }

    askDelete?.let { spec ->
        AlertDialog(
            onDismissRequest = { askDelete = null },
            icon = { Icon(AppIcons.Delete, null) },
            title = { Text("Delete ${spec.displayName}?") },
            text = {
                Text(
                    "Frees ${modelSize(spec)}. You can download it again later." +
                        if (spec.displayName == inUse) " The chat will use another downloaded model, or ask you to get one." else "",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    askDelete = null
                    scope.launch {
                        withContext(Dispatchers.IO) { ModelDownloads.delete(context, spec) }
                        inUse = runCatching { ModelFiles.resolve(context).name }.getOrDefault("")
                        refresh++
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { askDelete = null }) { Text("Cancel") } },
        )
    }

    askTermsFor?.let { spec ->
        AlertDialog(
            onDismissRequest = { askTermsFor = null },
            icon = { Icon(AppIcons.Lock, null, tint = MaterialTheme.colorScheme.secondary) },
            title = { Text("Accept the Gemma Terms?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${spec.displayName} is provided under the ${spec.license}. To download it you must agree to them, and your Hugging Face account must have accepted them on the model's page too.")
                    TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(spec.licenseUrl))) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                        Text("Read the ${spec.license}")
                    }
                    TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://huggingface.co/${spec.huggingFaceRepo}"))) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                        Text("Open model on Hugging Face (${spec.huggingFaceRepo})")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    acceptance.accept(spec); accepted = accepted + spec.id
                    ModelDownloads.enqueue(context, spec); askTermsFor = null
                }) { Text("Agree") }
            },
            dismissButton = { TextButton(onClick = { askTermsFor = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun TokenField(hasToken: Boolean, onSave: (String) -> Unit, onClear: () -> Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    if (hasToken) {
        ListItem(
            headlineContent = { Text("Hugging Face token saved") },
            supportingContent = { Text("Stored encrypted on this phone. Only sent to Hugging Face.") },
            leadingContent = { Icon(AppIcons.Key, null) },
            trailingContent = { TextButton(onClick = onClear) { Text("Remove") } },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            modifier = Modifier.fillMaxWidth(),
        )
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it; error = null },
                label = { Text("Hugging Face token") },
                leadingIcon = { Icon(AppIcons.Key, null) },
                supportingText = { Text(error ?: "Read token from huggingface.co/settings/tokens. Stored encrypted.") },
                isError = error != null,
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = {
                    if (!HuggingFaceTokens.isPlausible(text)) error = "Tokens start with hf_ and are at least 20 characters."
                    else runCatching { onSave(text) }.onSuccess { text = "" }.onFailure { error = it.message }
                }) { Text("Save token") }
                TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://huggingface.co/settings/tokens"))) }) { Text("Get a token") }
            }
        }
    }
}

/** One catalog model (Figma "Model Row"): not downloaded, downloading, downloaded, or locked until the terms are accepted. */
@Composable
private fun ModelRow(
    spec: ModelSpec,
    termsAccepted: Boolean,
    inUse: Boolean,
    badge: String?,
    tooBigReason: String?,
    onAskTerms: () -> Unit,
    onDelete: () -> Unit,
    onDownload: () -> Unit,
) {
    val context = LocalContext.current
    val state by remember(spec.id) { ModelDownloads.observe(context, spec) }.collectAsState(DownloadState.NotStarted)
    val details = modelDetails(spec)
    val openTermsOrPage = {
        if (spec.requiresLicenseAcceptance && !termsAccepted) {
            onAskTerms()
        } else {
            val url = "https://huggingface.co/${spec.huggingFaceRepo}"
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }
    ListItem(
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = spec.displayName, modifier = Modifier.clickable(onClick = openTermsOrPage))
                badge?.let {
                    Text(
                        it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.small).padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
        },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(details)
                tooBigReason?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                when (val s = state) {
                    is DownloadState.Running -> {
                        LinearProgressIndicator(progress = { s.progress.fraction }, modifier = Modifier.fillMaxWidth())
                        Text(downloadStatus(s.progress.downloadedBytes, s.progress.totalBytes), style = MaterialTheme.typography.bodySmall)
                    }
                    is DownloadState.Queued -> Text("Waiting for Wi-Fi…", style = MaterialTheme.typography.bodySmall)
                    is DownloadState.Failed -> Text(s.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    else -> Unit
                }
            }
        },
        leadingContent = {
            Box(Modifier.clickable(onClick = openTermsOrPage)) {
                IconTile(AppIcons.Memory, size = 40, container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer, circle = true)
            }
        },
        trailingContent = {
            when {
                state is DownloadState.Running || state is DownloadState.Queued ->
                    IconButton(onClick = { ModelDownloads.cancel(context, spec) }) { Icon(AppIcons.Close, "Cancel download") }
                state is DownloadState.Done -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(AppIcons.CheckCircle, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(20.dp))
                    Text(if (inUse) "In use" else "Ready", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                    IconButton(onClick = onDelete) { Icon(AppIcons.Delete, "Delete ${spec.displayName}") }
                }
                tooBigReason != null -> Unit
                spec.requiresLicenseAcceptance && !termsAccepted -> OutlinedButton(onClick = onAskTerms) {
                    Icon(AppIcons.Lock, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Accept terms")
                }
                else -> FilledTonalButton(onClick = onDownload) {
                    Icon(AppIcons.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(if (state is DownloadState.Failed) "Retry" else "Download")
                }
            }
        },
        modifier = Modifier.fillMaxWidth().alpha(if (tooBigReason != null && state !is DownloadState.Done) 0.6f else 1f),
    )
}

@Composable
private fun SectionTitle(text: String) =
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))

/** "584 MB" / "2.6 GB" (decimal, as Hugging Face shows sizes) */
internal fun modelSize(spec: ModelSpec): String {
    val mb = spec.sizeBytes / 1_000_000
    return if (mb >= 1000) String.format(java.util.Locale.ROOT, "%.1f GB", spec.sizeBytes / 1e9) else "$mb MB"
}

/** "584 MB · needs 6 GB RAM · text" / "2.6 GB · needs 8 GB RAM · text + images" */
internal fun modelDetails(spec: ModelSpec): String {
    return "${modelSize(spec)} · needs ${spec.minRamGb} GB RAM · ${if (spec.supportsImages) "text + images" else "text"}"
}

/** "41% · 240 of 584 MB" */
internal fun downloadStatus(done: Long, total: Long): String {
    val mb = 1_000_000L
    val pct = if (total > 0) (done * 100 / total) else 0
    return "$pct% · ${done / mb} of ${total / mb} MB"
}
