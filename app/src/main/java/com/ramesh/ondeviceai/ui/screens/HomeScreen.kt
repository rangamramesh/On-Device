package com.ramesh.ondeviceai.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.ramesh.gemmarouter.EngineState
import com.ramesh.gemmarouter.router.RoutingPolicy
import com.ramesh.ondeviceai.data.ChatMessage
import com.ramesh.ondeviceai.data.Role
import com.ramesh.ondeviceai.ui.AiViewModel
import com.ramesh.ondeviceai.ui.UiState
import com.ramesh.ondeviceai.ui.components.ShareQuestionCard
import com.ramesh.ondeviceai.ui.components.BannerKind
import com.ramesh.ondeviceai.ui.components.CenteredState
import com.ramesh.ondeviceai.ui.components.Composer
import com.ramesh.ondeviceai.ui.components.ImageSourceSheet
import com.ramesh.ondeviceai.ui.components.InfoBanner
import com.ramesh.ondeviceai.ui.components.MessageBubble
import com.ramesh.ondeviceai.ui.theme.AppIcons
import kotlinx.coroutines.launch

/** Width from which the drawer stays open beside the chat (M3 "expanded" window class). */
private const val EXPANDED_WIDTH_DP = 840

@Composable
fun HomeScreen(viewModel: AiViewModel, onOpenBenchmark: () -> Unit = {}, onOpenModels: () -> Unit = {}, onOpenTerms: () -> Unit = {}, onOpenPrivacy: () -> Unit = {}) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val expanded = LocalConfiguration.current.screenWidthDp >= EXPANDED_WIDTH_DP

    LaunchedEffect(Unit) {
        viewModel.initEngine(context)
        viewModel.initTts(context)
    }

    val drawer: @Composable (modal: Boolean) -> Unit = { modal ->
        val close: () -> Unit = { if (modal) scope.launch { drawerState.close() } }
        DrawerContent(
            uiState = uiState,
            onNewChat = { close(); viewModel.clearConversation(context) },
            onOpenBenchmark = { close(); onOpenBenchmark() },
            onOpenModels = { close(); onOpenModels() },
            onOpenTerms = { close(); onOpenTerms() },
            onOpenPrivacy = { close(); onOpenPrivacy() },
            onRoutingPolicy = viewModel::setRoutingPolicy,
            onHistoryClick = close,
        )
    }

    if (expanded) {
        PermanentNavigationDrawer(drawerContent = {
            PermanentDrawerSheet(Modifier.width(360.dp), drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow) { drawer(false) }
        }) { ChatPane(viewModel, uiState, showMenu = false, onMenu = {}, onOpenModels = onOpenModels) }
    } else {
        ModalNavigationDrawer(drawerState = drawerState, drawerContent = {
            ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow) { drawer(true) }
        }) { ChatPane(viewModel, uiState, showMenu = true, onMenu = { scope.launch { drawerState.open() } }, onOpenModels = onOpenModels) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatPane(viewModel: AiViewModel, uiState: UiState, showMenu: Boolean, onMenu: () -> Unit, onOpenModels: () -> Unit) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.startListening(context)
    }
    LaunchedEffect(uiState.messages.size) {
        if (uiState.messages.isNotEmpty()) listState.animateScrollToItem(uiState.messages.size - 1)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            Column {
                TopAppBar(
                    navigationIcon = { if (showMenu) IconButton(onClick = onMenu) { Icon(AppIcons.Menu, "Open menu") } },
                    title = {
                        Column {
                            Text("Gemma", style = MaterialTheme.typography.titleLarge)
                            Text(statusLine(uiState), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    actions = {
                        IconButton(onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); viewModel.toggleVoice() }) {
                            Icon(if (uiState.isVoiceEnabled) AppIcons.VolumeUp else AppIcons.VolumeOff,
                                if (uiState.isVoiceEnabled) "Turn off reading answers aloud" else "Read answers aloud")
                        }
                        if (uiState.messages.isNotEmpty()) IconButton(onClick = { viewModel.clearConversation(context) }) { Icon(AppIcons.Add, "New chat") }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface, scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer),
                )
                AnimatedVisibility(uiState.contextPressure > 0.1f) {
                    LinearProgressIndicator(
                        progress = { uiState.contextPressure },
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                        color = if (uiState.contextPressure > 0.8f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    )
                }
                ShareQuestionCard(Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                // Model paused after crashing the app; answers come from the cloud meanwhile
                if (uiState.loadNotice != null && uiState.cloudUsable) {
                    InfoBanner(
                        BannerKind.Warning, uiState.loadNotice,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        actionLabel = "Models", onAction = onOpenModels,
                    )
                }
            }
        },
        bottomBar = {
            Composer(
                text = uiState.inputText,
                selectedImage = uiState.selectedImage,
                isGenerating = uiState.isGenerating,
                isListening = uiState.isListening,
                rmsLevel = uiState.rmsLevel,
                canSend = canSend(uiState),
                isAiSpeaking = uiState.isAiSpeaking,
                onStopSpeaking = viewModel::stopSpeaking,
                onTextChange = viewModel::setInputText,
                onAttach = viewModel::toggleImageOptions,
                onClearImage = viewModel::clearImage,
                onSend = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); viewModel.sendMessage(context) },
                onStop = viewModel::stopGeneration,
                onMic = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (uiState.isListening) viewModel.stopListening()
                    else if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) viewModel.startListening(context)
                    else micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            val engine = uiState.engineState
            when {
                uiState.messages.isNotEmpty() -> LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(vertical = 12.dp),
                    modifier = Modifier.fillMaxHeight().widthIn(max = 840.dp).fillMaxWidth(),
                ) {
                    val lastAnswer = uiState.messages.indexOfLast { it.role == Role.MODEL }
                    itemsIndexed(uiState.messages, key = { _, m -> m.id }) { i, message ->
                        if (message.isError) {
                            InfoBanner(
                                BannerKind.Error, message.text,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                actionLabel = if (i == lastAnswer) "Retry" else null,
                                onAction = { viewModel.regenerate(context) },
                            )
                        } else {
                            MessageBubble(
                                message = message,
                                onOptionClick = { viewModel.sendMessage(context, it) },
                                onLongPress = { copyToClipboard(context, message); haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                                onSpeak = { viewModel.speak(message.text) },
                                onRegenerate = if (i == lastAnswer && !uiState.isGenerating) ({ viewModel.regenerate(context) }) else null,
                                onShare = { shareText(context, message.text) },
                            )
                        }
                    }
                }
                engine is EngineState.Loading -> CenteredState(
                    AppIcons.AutoAwesome, "Starting ${uiState.modelLabel.ifEmpty { "the model" }}",
                    "The model is already on your phone; it's being loaded into memory, as on every app start. You can type your question now and it's answered as soon as it's ready.",
                    modifier = Modifier.align(Alignment.Center),
                ) { LinearProgressIndicator(Modifier.width(240.dp)) }
                engine is EngineState.Error && !uiState.cloudUsable && engine.message.startsWith("Model not found") -> CenteredState(
                    AppIcons.Download, "Add a model to start",
                    "Gemma 3 1B (584 MB) fits most phones. It downloads on Wi-Fi and works offline afterwards.",
                    container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.align(Alignment.Center),
                ) { Button(onClick = onOpenModels) { Icon(AppIcons.Download, null); Spacer(Modifier.width(8.dp)); Text("Get a model") } }
                engine is EngineState.Error && !uiState.cloudUsable -> CenteredState(
                    AppIcons.Error, "Couldn’t load the model", engine.message,
                    container = MaterialTheme.colorScheme.errorContainer, content = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.align(Alignment.Center),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { viewModel.retryLoad(context) }) { Text("Retry") }
                        TextButton(onClick = onOpenModels) { Text("Manage models") }
                    }
                }
                uiState.isListening -> CenteredState(AppIcons.MicNone, "Listening…", "Speak your question. Tap the mic again to stop.", modifier = Modifier.align(Alignment.Center))
                else -> CenteredState(
                    if (uiState.selectedImage != null) AppIcons.Image else AppIcons.AutoAwesome,
                    if (uiState.selectedImage != null) "Ask about this image" else "How can I help?",
                    when (uiState.routingPolicy) {
                        RoutingPolicy.ON_DEVICE_ONLY -> "Phone only: nothing you type leaves this phone."
                        RoutingPolicy.PREFER_CLOUD -> if (uiState.cloudAvailable) "Cloud first: answers come from Gemini when it’s reachable." else "Answers stay on this phone."
                        RoutingPolicy.PREFER_ON_DEVICE -> "Answers stay on this phone."
                    },
                    modifier = Modifier.align(Alignment.Center),
                ) {
                    val suggestions = if (uiState.selectedImage != null) listOf("What is this?", "Describe the details") else listOf("Plan a weekend trip", "Write a short poem", "Explain how you work")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                        suggestions.forEach { s -> SuggestionChip(onClick = { viewModel.sendMessage(context, s) }, label = { Text(s) }) }
                    }
                }
            }
            ImageSourceSheet(visible = uiState.showImageOptions, onImageSelected = viewModel::setSelectedImage, onDismiss = viewModel::hideImageOptions)
        }
    }
}

/** Second line of the top app bar: model, backend and where answers come from. */
internal fun statusLine(s: UiState): String {
    val model = s.modelLabel.ifEmpty { "Gemma" }
    val privacy = if (s.routingPolicy == RoutingPolicy.ON_DEVICE_ONLY) " · phone only" else ""
    return when (val e = s.engineState) {
        is EngineState.Ready -> if (s.isGenerating) "Generating…" else "$model · ${s.backendLabel.ifEmpty { "on-device" }}$privacy"
        is EngineState.Loading -> "Starting $model…"
        is EngineState.Error -> when {
            s.cloudUsable -> "Cloud fallback · Gemini"
            e.message.startsWith("Model not found") -> "No model on this phone"
            else -> "Model failed to load"
        }
        else -> "Starting…"
    }
}

internal fun canSend(s: UiState): Boolean =
    !s.isGenerating && (s.engineState is EngineState.Ready || s.engineState is EngineState.Loading || s.cloudUsable)

@Composable
private fun DrawerContent(
    uiState: UiState,
    onNewChat: () -> Unit,
    onOpenBenchmark: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenTerms: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onRoutingPolicy: (RoutingPolicy) -> Unit,
    onHistoryClick: () -> Unit,
) {
    Column(Modifier.fillMaxHeight().statusBarsPadding().padding(horizontal = 12.dp, vertical = 16.dp)) {
        Text("Gemma Router", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp))
        FilledTonalButton(onClick = onNewChat, modifier = Modifier.padding(start = 4.dp)) { Icon(AppIcons.Add, null); Spacer(Modifier.width(8.dp)); Text("New chat") }
        RoutingPolicyPicker(uiState.routingPolicy, uiState.cloudAvailable, onRoutingPolicy, Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp))
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
        Text("Recent", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp))
        val recent = uiState.messages.filter { it.role == Role.USER }.takeLast(8).reversed()
        Column(Modifier.weight(1f)) {
            if (recent.isEmpty()) {
                Text("No chats yet. Everything is saved only on this phone.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            } else recent.forEachIndexed { i, m ->
                NavigationDrawerItem(
                    label = { Text(m.text.ifBlank { "Image question" }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    icon = { Icon(AppIcons.ChatBubbleOutline, null) },
                    selected = i == 0, onClick = onHistoryClick,
                )
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
        NavigationDrawerItem(label = { Text("Benchmark") }, icon = { Icon(AppIcons.Bolt, null) }, selected = false, onClick = onOpenBenchmark)
        NavigationDrawerItem(label = { Text("Models") }, icon = { Icon(AppIcons.Download, null) }, selected = false, onClick = onOpenModels)
        NavigationDrawerItem(label = { Text("Privacy") }, icon = { Icon(AppIcons.Lock, null) }, selected = false, onClick = onOpenPrivacy)
        NavigationDrawerItem(label = { Text("Terms of Use") }, icon = { Icon(AppIcons.Info, null) }, selected = false, onClick = onOpenTerms)
    }
}

/** Where answers come from (T20): Phone first / Phone only / Cloud first. */
@Composable
private fun RoutingPolicyPicker(selected: RoutingPolicy, cloudAvailable: Boolean, onSelect: (RoutingPolicy) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Answer with", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoutingPolicy.entries.forEach { policy ->
                FilterChip(
                    selected = policy == selected,
                    onClick = { onSelect(policy) },
                    label = { Text(policyLabel(policy)) },
                    leadingIcon = if (policy == selected) ({ Icon(AppIcons.CheckCircle, null, Modifier.padding(0.dp).width(18.dp)) }) else null,
                    colors = FilterChipDefaults.filterChipColors(),
                )
            }
        }
        Text(policyHelp(selected, cloudAvailable), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun policyLabel(policy: RoutingPolicy): String = when (policy) {
    RoutingPolicy.PREFER_ON_DEVICE -> "Phone first"
    RoutingPolicy.ON_DEVICE_ONLY -> "Phone only"
    RoutingPolicy.PREFER_CLOUD -> "Cloud first"
}

internal fun policyHelp(selected: RoutingPolicy, cloudAvailable: Boolean): String = when {
    selected == RoutingPolicy.ON_DEVICE_ONLY -> "Private: nothing leaves the phone."
    !cloudAvailable -> "Cloud isn’t set up, so answers stay on the phone."
    selected == RoutingPolicy.PREFER_CLOUD -> "Cloud first, phone if the cloud fails."
    else -> "Phone first, cloud if the phone can’t answer."
}

private fun copyToClipboard(context: Context, message: ChatMessage) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Gemma message", message.text))
    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
}

private fun shareText(context: Context, text: String) {
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }, "Share answer"))
}
