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
import androidx.compose.material3.Switch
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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedCard
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.alpha
import com.ramesh.gemmarouter.device.DeviceProfiler
import com.ramesh.gemmarouter.router.ModelSelector
import com.ramesh.ondeviceai.background.BackgroundBenchmarks
import com.ramesh.ondeviceai.data.ModelFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.ramesh.gemmarouter.models.DownloadState
import com.ramesh.gemmarouter.models.HuggingFaceApi
import androidx.compose.runtime.LaunchedEffect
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
    val baseCatalog = remember { runCatching { ModelCatalog.loadDefault(context) }.getOrNull() } ?: return
    val tokens = remember { HuggingFaceTokens.forDevice(context) }
    // Licence and "needs accepted terms" as Hugging Face reports them now (cached for offline use)
    var remoteInfo by remember { mutableStateOf(ModelLicenceCache.load(context)) }
    LaunchedEffect(Unit) {
        remoteInfo = withContext(Dispatchers.IO) { ModelLicenceCache.refresh(context, baseCatalog.models, tokens.get()) }
    }
    val catalog = remember(baseCatalog, remoteInfo) {
        ModelCatalog(baseCatalog.models.map { HuggingFaceApi.withRemote(it, remoteInfo[it.id]) })
    }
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
    val modelPrefs = remember { context.getSharedPreferences("models", android.content.Context.MODE_PRIVATE) }
    var keepOne by remember { mutableStateOf(modelPrefs.getBoolean("keep_one", true)) }
    var askReplace by remember { mutableStateOf<ModelSpec?>(null) }

    /** Downloads [spec]; with "keep only one model", the others go once it has arrived and checks out. */
    fun enqueueDownload(spec: ModelSpec) = ModelDownloads.enqueue(
        context, spec,
        then = BackgroundBenchmarks.afterDownload(context, spec),
        replaceOthers = keepOne,
        alsoDelete = if (keepOne) listOf(ModelFiles.legacyPath(context)) else emptyList(),
    )

    fun startDownload(spec: ModelSpec) {
        if (keepOne && replacedBy(context, catalog, spec).isNotEmpty()) askReplace = spec else enqueueDownload(spec)
    }

    @Composable
    fun row(spec: ModelSpec, badge: String?, tooBigReason: String?) = key(spec.id, refresh) {
        ModelRow(
            spec, termsAccepted = spec.id in accepted, inUse = spec.displayName == inUse, badge = badge, tooBigReason = tooBigReason,
            onAskTerms = { askTermsFor = spec }, onDelete = { askDelete = spec },
        ) { startDownload(spec) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            TokenField(hasToken = hasToken, onSave = { tokens.save(it); hasToken = true }, onClear = { tokens.clear(); hasToken = false })
            InfoBanner(BannerKind.Info, "Downloads use Wi-Fi only, resume if interrupted and are checked against Hugging Face's fingerprint of the file.")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Keep only one model", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Saves space: a new model replaces the old one once it has downloaded. Turn off to keep several, e.g. for comparing.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = keepOne, onCheckedChange = { keepOne = it; modelPrefs.edit().putBoolean("keep_one", it).apply() })
            }
        }
        if (totalRamMb <= 0) {
            SectionTitle("Models")
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { catalog.models.forEach { row(it, null, null) } }
        } else {
            groups.recommended?.let {
                SectionTitle("Best for this phone · ${groups.ramGb} GB RAM")
                row(it, "Recommended", null)
            }
            if (groups.alsoRuns.isNotEmpty()) {
                SectionTitle("Also runs on this phone")
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { groups.alsoRuns.forEach { row(it, null, null) } }
            }
            if (groups.recommended == null) {
                InfoBanner(BannerKind.Warning, "None of these models fit a ${groups.ramGb} GB phone. Answers will come from the cloud.", Modifier.padding(horizontal = 16.dp))
            }
            if (groups.tooBig.isNotEmpty()) {
                TextButton(onClick = { showTooBig = !showTooBig }, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text(if (showTooBig) "Hide models too big for this phone" else "Show ${groups.tooBig.size} model${if (groups.tooBig.size == 1) "" else "s"} too big for this phone")
                }
                if (showTooBig) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { groups.tooBig.forEach { (spec, reason) -> row(spec, null, reason) } }
            }
        }
    }

    askReplace?.let { spec ->
        val old = replacedBy(context, catalog, spec)
        val oldNames = old.joinToString(" and ") { it.first }
        val freed = old.sumOf { it.second }
        val roomForBoth = ModelDownloads.modelsDir(context).apply { mkdirs() }.usableSpace >= spec.sizeBytes + 300_000_000L
        AlertDialog(
            onDismissRequest = { askReplace = null },
            icon = { Icon(AppIcons.Download, null) },
            title = { Text("Replace $oldNames?") },
            text = {
                Text(
                    if (roomForBoth) "${spec.displayName} will replace $oldNames and free ${bytesText(freed)}. Your current model keeps working until the new one has downloaded; if the download fails, nothing is deleted."
                    else "There isn't room for both models during the download. Delete $oldNames now (frees ${bytesText(freed)}) and then download ${spec.displayName}? Until it's ready, answers come from the cloud.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    askReplace = null
                    if (roomForBoth) enqueueDownload(spec)
                    else scope.launch {
                        withContext(Dispatchers.IO) {
                            catalog.models.filter { it.id != spec.id && ModelDownloads.isDownloaded(context, it) }.forEach { ModelDownloads.delete(context, it) }
                            java.io.File(ModelFiles.legacyPath(context)).delete()
                        }
                        enqueueDownload(spec)
                        refresh++
                    }
                }) { Text(if (roomForBoth) "Download" else "Delete and download") }
            },
            dismissButton = { TextButton(onClick = { askReplace = null }) { Text("Cancel") } },
        )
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
                        withContext(Dispatchers.IO) {
                            ModelDownloads.delete(context, spec)
                            com.ramesh.ondeviceai.telemetry.Telemetry.event(com.ramesh.ondeviceai.telemetry.Events.MODEL_DELETED, "model" to spec.id)
                            com.ramesh.ondeviceai.data.LoadGuard.forDevice(context).forget(ModelDownloads.file(context, spec).path)
                        }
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
            title = { Text("Accept the ${spec.license}?") },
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
                    askTermsFor = null
                    startDownload(spec)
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

/**
 * One catalog model as a card. Text and actions sit on separate lines, so a long name, the badge
 * and the buttons never squeeze each other on a narrow phone.
 *
 *   [icon]  Recommended                      <- badge on its own line
 *           Gemma 4 E2B
 *           2.6 GB · needs 8 GB RAM · text + images
 *           (reason / progress)
 *   ----------------------------------------
 *   Ready · In use              [Delete] / [Download] / [Accept terms]
 */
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
    val highlighted = badge != null
    val dimmed = tooBigReason != null && state !is DownloadState.Done
    var showInfo by remember { mutableStateOf(false) }
    if (showInfo) {
        ModelInfoSheet(
            spec = spec,
            fit = tooBigReason ?: if (badge != null) "Recommended: the best model that fits this phone" else "Runs on this phone",
            status = when {
                state is DownloadState.Done && inUse -> "Downloaded · in use by the chat"
                state is DownloadState.Done -> "Downloaded"
                state is DownloadState.Running || state is DownloadState.Queued -> "Downloading"
                else -> "Not downloaded"
            },
            onOpen = { url -> context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) },
            onDismiss = { showInfo = false },
        )
    }
    OutlinedCard(
        colors = CardDefaults.outlinedCardColors(
            containerColor = if (highlighted) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surface,
        ),
        border = BorderStroke(if (highlighted) 2.dp else 1.dp, if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).alpha(if (dimmed) 0.6f else 1f),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.clickable { showInfo = true }) {
                    IconTile(AppIcons.Memory, size = 40, container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer, circle = true)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    badge?.let {
                        Text(
                            it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary, maxLines = 1,
                            modifier = Modifier.background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small).padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                    Text(spec.displayName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.clickable { showInfo = true })
                    Text(modelDetails(spec), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { modelCapabilities(spec).forEach { CapabilityChip(it) } }
                    tooBigReason?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                }
                IconButton(onClick = { showInfo = true }) { Icon(AppIcons.Info, "Details about ${spec.displayName}") }
            }
            when (val s = state) {
                is DownloadState.Running -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LinearProgressIndicator(progress = { s.progress.fraction }, modifier = Modifier.fillMaxWidth())
                    Text(downloadStatus(s.progress.downloadedBytes, s.progress.totalBytes), style = MaterialTheme.typography.bodySmall)
                }
                is DownloadState.Failed -> Text(s.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                else -> Unit
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Status on the left
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    when (state) {
                        is DownloadState.Done -> {
                            Icon(AppIcons.CheckCircle, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                            Text(if (inUse) "Downloaded · in use" else "Downloaded", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                        }
                        is DownloadState.Queued -> Text("Waiting for Wi-Fi…", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        is DownloadState.Running -> Text("Downloading…", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else -> Unit
                    }
                }
                // Action on the right
                when {
                    state is DownloadState.Running || state is DownloadState.Queued ->
                        TextButton(onClick = { ModelDownloads.cancel(context, spec) }) { Text("Cancel") }
                    state is DownloadState.Done -> OutlinedButton(onClick = onDelete) {
                        Icon(AppIcons.Delete, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Delete")
                    }
                    tooBigReason != null -> Unit
                    spec.requiresLicenseAcceptance && !termsAccepted -> OutlinedButton(onClick = onAskTerms) {
                        Icon(AppIcons.Lock, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Accept terms")
                    }
                    else -> FilledTonalButton(onClick = onDownload) {
                        Icon(AppIcons.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(if (state is DownloadState.Failed) "Retry" else "Download")
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) =
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))

/** "584 MB" / "2.6 GB" (decimal, as Hugging Face shows sizes) */
internal fun modelSize(spec: ModelSpec): String {
    val mb = spec.sizeBytes / 1_000_000
    return if (mb >= 1000) String.format(java.util.Locale.ROOT, "%.1f GB", spec.sizeBytes / 1e9) else "$mb MB"
}

/** What the app can send to the model today. Audio and video come later, when the app can attach them. */
internal fun modelCapabilities(spec: ModelSpec): List<String> = if (spec.supportsImages) listOf("Text", "Image") else listOf("Text")

@Composable
private fun CapabilityChip(label: String) = Text(
    label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer,
    modifier = Modifier.background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.small).padding(horizontal = 8.dp, vertical = 2.dp),
)

/** Details sheet behind the card's info button. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelInfoSheet(spec: ModelSpec, fit: String, status: String, onOpen: (String) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(spec.displayName, style = MaterialTheme.typography.headlineSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { modelCapabilities(spec).forEach { CapabilityChip(it) } }
            modelInfoRows(spec, fit, status).forEach { (label, value) ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(value, style = MaterialTheme.typography.bodyLarge)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onOpen(spec.licenseUrl) }) { Text("Model terms") }
                TextButton(onClick = { onOpen("https://huggingface.co/${spec.huggingFaceRepo}") }) { Text("Hugging Face page") }
            }
        }
    }
}

/** Label/value rows for the details sheet. */
internal fun modelInfoRows(spec: ModelSpec, fit: String, status: String): List<Pair<String, String>> = listOf(
    "Works with" to if (spec.supportsImages) "Text and images. Answers stay on the phone." else "Text only. Questions with images are answered in the cloud.",
    "On this phone" to fit,
    "Status" to status,
    "Download size" to modelSize(spec),
    "Memory needed" to "Phones with ${spec.minRamGb} GB RAM or more",
    "Licence" to spec.license,
    "File" to spec.fileName,
)

/** "584 MB · needs 6 GB RAM" */
internal fun modelDetails(spec: ModelSpec): String {
    return "${modelSize(spec)} · needs ${spec.minRamGb} GB RAM"
}

/** "41% · 240 of 584 MB" */
internal fun downloadStatus(done: Long, total: Long): String {
    val mb = 1_000_000L
    val pct = if (total > 0) (done * 100 / total) else 0
    return "$pct% · ${done / mb} of ${total / mb} MB"
}

/** Models that downloading [spec] would replace, as (name, bytes on disk). */
private fun replacedBy(context: android.content.Context, catalog: ModelCatalog, spec: ModelSpec): List<Pair<String, Long>> {
    val downloaded = catalog.models.filter { it.id != spec.id && ModelDownloads.isDownloaded(context, it) }
        .map { it.displayName to ModelDownloads.file(context, it).length() }
    val legacy = java.io.File(ModelFiles.legacyPath(context)).takeIf { it.isFile }?.let { "the model copied with adb" to it.length() }
    return downloaded + listOfNotNull(legacy)
}

/** "584 MB" / "3.7 GB" */
internal fun bytesText(bytes: Long): String =
    if (bytes >= 1_000_000_000) String.format(java.util.Locale.ROOT, "%.1f GB", bytes / 1e9) else "${bytes / 1_000_000} MB"

/** Licence and gating per model from Hugging Face, kept so the screen is right offline too. */
internal object ModelLicenceCache {
    private fun prefs(context: android.content.Context) = context.getSharedPreferences("hf_model_info", android.content.Context.MODE_PRIVATE)

    fun load(context: android.content.Context): Map<String, HuggingFaceApi.RemoteModel> =
        prefs(context).all.mapNotNull { (id, v) ->
            (v as? String)?.split('|')?.takeIf { it.size == 2 }?.let { id to HuggingFaceApi.RemoteModel(it[0].ifEmpty { null }, it[1] == "1") }
        }.toMap()

    /** Asks Hugging Face for each model; keeps the old answer when a request fails. */
    fun refresh(context: android.content.Context, models: List<ModelSpec>, token: String?): Map<String, HuggingFaceApi.RemoteModel> {
        val api = HuggingFaceApi()
        val edit = prefs(context).edit()
        for (m in models) {
            api.model(m, token)?.let { edit.putString(m.id, "${it.licenseId.orEmpty()}|${if (it.gated) "1" else "0"}") }
        }
        edit.apply() // the in-memory values update at once
        return load(context)
    }
}

