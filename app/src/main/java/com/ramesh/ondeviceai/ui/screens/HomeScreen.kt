package com.ramesh.ondeviceai.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import android.content.ClipboardManager
import android.content.Context
import android.content.ClipData
import android.widget.Toast
import com.ramesh.ondeviceai.data.*
import com.ramesh.gemmarouter.EngineState
import com.ramesh.gemmarouter.router.RoutingPolicy
import com.ramesh.ondeviceai.ui.AiViewModel
import com.ramesh.ondeviceai.ui.components.*
import com.ramesh.ondeviceai.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(viewModel: AiViewModel, onOpenBenchmark: () -> Unit = {}) {
    val uiState      by viewModel.uiState.collectAsState()
    val listState     = rememberLazyListState()
    val coroutineScope= rememberCoroutineScope()
    val context       = LocalContext.current
    val haptic        = LocalHapticFeedback.current
    val drawerState   = rememberDrawerState(initialValue = DrawerValue.Closed)

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            viewModel.startListening(context)
        }
    }

    // Init engine and TTS on first composition
    LaunchedEffect(Unit) { 
        viewModel.initEngine(context)
        viewModel.initTts(context)
    }

    // Auto-scroll to bottom when new message arrives
    LaunchedEffect(uiState.messages.size) {
        if (uiState.messages.isNotEmpty()) {
            coroutineScope.launch {
                listState.animateScrollToItem(uiState.messages.size - 1)
            }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = DeepVoid,
                drawerContentColor = TextPrimary,
                modifier = Modifier.width(300.dp).fillMaxHeight(),
                drawerShape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp)
            ) {
                HistoryDrawerContent(
                    messages = uiState.messages,
                    onNewChat = {
                        coroutineScope.launch { drawerState.close() }
                        viewModel.clearConversation(context)
                    },
                    onClose = { coroutineScope.launch { drawerState.close() } },
                    onOpenBenchmark = {
                        coroutineScope.launch { drawerState.close() }
                        onOpenBenchmark()
                    },
                    routingPolicy = uiState.routingPolicy,
                    cloudAvailable = uiState.cloudAvailable,
                    onRoutingPolicy = viewModel::setRoutingPolicy,
                )
            }
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Obsidian)
                .drawBehind {
                    drawCircle(
                        brush  = Brush.radialGradient(
                            colors = listOf(ArcaneViolet.copy(alpha = 0.08f), Color.Transparent),
                            center = Offset(0f, 0f),
                            radius = size.width * 0.8f,
                        ),
                        center = Offset(0f, 0f),
                        radius = size.width * 0.8f,
                    )
                }
        ) {
            Column(modifier = Modifier.fillMaxSize()) {

                // ── Message List ────────────────────────────────────
                Box(modifier = Modifier.weight(1f)) {
                    if (uiState.messages.isEmpty()) {
                        EmptyState(
                            selectedImage = uiState.selectedImage,
                            onSuggestionClick = { viewModel.sendMessage(context, it) },
                            modifier = Modifier.align(Alignment.Center)
                        )
                    } else {
                        LazyColumn(
                            state          = listState,
                            contentPadding = PaddingValues(top = 92.dp, bottom = 12.dp),
                            modifier       = Modifier.fillMaxSize(),
                        ) {
                            items(
                                items = uiState.messages,
                                key   = { it.id },
                            ) { message ->
                                this@Column.AnimatedVisibility(
                                    visible = true,
                                    enter   = slideInVertically { 40 } + fadeIn(),
                                ) {
                                    ChatBubble(
                                        message = message,
                                        onOptionClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            viewModel.sendMessage(context, it)
                                        },
                                        onLongPress = {
                                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            val clip = ClipData.newPlainText("AI Message", message.text)
                                            clipboard.setPrimaryClip(clip)
                                            Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // ── Input Area ──────────────────────────────────────
                InputArea(
                    text            = uiState.inputText,
                    selectedImage   = uiState.selectedImage,
                    isGenerating    = uiState.isGenerating,
                    isListening     = uiState.isListening,
                    rmsLevel        = uiState.rmsLevel,
                    engineReady     = uiState.engineState == EngineState.Ready || uiState.cloudUsable,
                    isAiSpeaking    = uiState.isAiSpeaking,
                    onStopSpeaking  = viewModel::stopSpeaking,
                    onStopGeneration = viewModel::stopGeneration,
                    onTextChange    = viewModel::setInputText,
                    onAttachClick   = viewModel::toggleImageOptions,
                    onClearImage    = viewModel::clearImage,
                    onSend          = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.sendMessage(context)
                    },
                    onVoiceClick    = { 
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        if (uiState.isListening) {
                            viewModel.stopListening()
                        } else {
                            val permission = android.Manifest.permission.RECORD_AUDIO
                            val hasPermission = androidx.core.content.ContextCompat.checkSelfPermission(
                                context, permission
                            ) == android.content.pm.PackageManager.PERMISSION_GRANTED

                            if (hasPermission) {
                                viewModel.startListening(context)
                            } else {
                                permissionLauncher.launch(permission)
                            }
                        }
                    }
                )
            }

            // ── Top Bar ───────────
            Column {
                TopBar(
                    engineState    = uiState.engineState,
                    cloudAvailable = uiState.cloudUsable,
                    messageCount   = uiState.messages.size,
                    isVoiceEnabled = uiState.isVoiceEnabled,
                    onMenuClick    = { coroutineScope.launch { drawerState.open() } },
                    onToggleVoice  = { 
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        viewModel.toggleVoice() 
                    },
                    onClearHistory = { 
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        viewModel.clearConversation(context)
                    },
                )
                
                // Context Pressure Indicator
                AnimatedVisibility(visible = uiState.contextPressure > 0.1f) {
                    LinearProgressIndicator(
                        progress = { uiState.contextPressure },
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                        color = if (uiState.contextPressure > 0.8f) DangerRose else ArcaneViolet,
                        trackColor = Color.Transparent
                    )
                }
            }

            // ── Image Source Sheet ────────
            ImageSourceSheet(
                visible         = uiState.showImageOptions,
                onImageSelected = viewModel::setSelectedImage,
                onDismiss       = { viewModel.toggleImageOptions() },
            )
        }
    }
}

@Composable
private fun VoiceVisualizer(rmsLevel: Float) {
    val infiniteTransition = rememberInfiniteTransition(label = "voice")
    
    // Smooth the RMS level a bit
    val animatedRms by animateFloatAsState(
        targetValue = (rmsLevel.coerceIn(-2f, 10f) + 2f) / 12f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "rms"
    )

    Row(
        modifier = Modifier.size(24.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(3) { index ->
            val heightMult by infiniteTransition.animateFloat(
                initialValue = 0.2f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(400 + index * 100),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "bar"
            )
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight(0.2f + (animatedRms * 0.8f * heightMult))
                    .clip(CircleShape)
                    .background(ArcaneViolet)
            )
        }
    }
}

@Composable
private fun TopBar(
    engineState: EngineState,
    cloudAvailable: Boolean,
    messageCount: Int,
    isVoiceEnabled: Boolean,
    onMenuClick: () -> Unit,
    onToggleVoice: () -> Unit,
    onClearHistory: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(listOf(DeepVoid, DeepVoid.copy(alpha = 0.8f), DeepVoid.copy(alpha = 0f))),
            )
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment     = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            IconButton(onClick = onMenuClick) {
                Icon(AppIcons.Menu, contentDescription = "Menu", tint = TextPrimary)
            }
            
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Brush.linearGradient(listOf(ArcaneViolet, NeonTeal))),
                contentAlignment = Alignment.Center,
            ) {
                Text("G", style = MaterialTheme.typography.titleLarge, color = Color.White)
            }

            Column {
                Text("Gemma 3n", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val dotColor = when (engineState) {
                        is EngineState.Ready   -> NeonTeal
                        is EngineState.Loading -> WarmAmber
                        else                -> if (cloudAvailable) WarmAmber else DangerRose
                    }
                    val dotAnim by rememberInfiniteTransition(label = "dot").animateFloat(
                        initialValue  = 0.5f,
                        targetValue   = 1f,
                        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
                        label         = "pulse",
                    )
                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(dotColor.copy(alpha = if (engineState is EngineState.Loading) dotAnim else 1f)))
                    Text(
                        text  = when (engineState) {
                            is EngineState.Ready   -> "On-device · Offline"
                            is EngineState.Loading -> "Loading model…"
                            else                -> if (cloudAvailable) "Cloud fallback · Gemini" else "Not ready"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                }
            }
        }

        Row {
            IconButton(onClick = onToggleVoice) {
                Icon(
                    if (isVoiceEnabled) AppIcons.VolumeUp else AppIcons.VolumeOff,
                    contentDescription = "Toggle voice",
                    tint = if (isVoiceEnabled) ArcaneViolet else TextMuted,
                )
            }
            if (messageCount > 0) {
                IconButton(onClick = onClearHistory) {
                    Icon(AppIcons.RestartAlt, contentDescription = "Clear chat", tint = TextMuted)
                }
            }
        }
    }
}

/** Where answers come from (T20). */
@Composable
private fun RoutingPolicyPicker(
    selected: RoutingPolicy,
    cloudAvailable: Boolean,
    onSelect: (RoutingPolicy) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Answer with", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RoutingPolicy.entries.forEach { policy ->
                FilterChip(
                    selected = policy == selected,
                    onClick = { onSelect(policy) },
                    label = { Text(policyLabel(policy), style = MaterialTheme.typography.labelSmall) },
                )
            }
        }
        Text(
            text = when {
                selected == RoutingPolicy.ON_DEVICE_ONLY -> "Private: nothing leaves the phone."
                !cloudAvailable -> "Cloud not set up (docs/cloud-fallback.md): answers stay on the phone."
                selected == RoutingPolicy.PREFER_CLOUD -> "Cloud first, phone if the cloud fails."
                else -> "Phone first, cloud if the phone can't answer."
            },
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
        )
    }
}

internal fun policyLabel(policy: RoutingPolicy): String = when (policy) {
    RoutingPolicy.PREFER_ON_DEVICE -> "Phone first"
    RoutingPolicy.ON_DEVICE_ONLY -> "Phone only"
    RoutingPolicy.PREFER_CLOUD -> "Cloud first"
}

@Composable
private fun HistoryDrawerContent(
    messages: List<ChatMessage>,
    onNewChat: () -> Unit,
    onClose: () -> Unit,
    onOpenBenchmark: () -> Unit,
    routingPolicy: RoutingPolicy,
    cloudAvailable: Boolean,
    onRoutingPolicy: (RoutingPolicy) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Recent", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            IconButton(onClick = onClose) {
                Icon(AppIcons.Close, contentDescription = "Close", tint = TextMuted)
            }
        }

        Button(
            onClick = onNewChat,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = SurfaceCard),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("New Chat", color = TextPrimary)
        }

        Button(
            onClick = onOpenBenchmark,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = SurfaceCard),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(AppIcons.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Benchmark", color = TextPrimary)
        }

        RoutingPolicyPicker(routingPolicy, cloudAvailable, onRoutingPolicy)

        HorizontalDivider(color = BorderSubtle.copy(alpha = 0.5f))

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val userMessages = messages.filter { it.role == Role.USER }
            if (userMessages.isEmpty()) {
                item {
                    Text("No history yet", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                }
            } else {
                items(userMessages.takeLast(10).reversed()) { msg ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(SurfaceCard.copy(alpha = 0.3f))
                            .clickable { onClose() }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(AppIcons.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(16.dp), tint = TextMuted)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = (msg.text ?: "").take(30) + if ((msg.text ?: "").length > 30) "..." else "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        
        Text(
            "Privacy: All chats are stored locally and never leave your device.",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
            modifier = Modifier.padding(bottom = 8.dp)
        )
    }
}

@Composable
private fun EmptyState(
    selectedImage: android.graphics.Bitmap?,
    onSuggestionClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isVision = selectedImage != null
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier.size(72.dp).clip(RoundedCornerShape(20.dp)).background(
                Brush.linearGradient(if (isVision) listOf(NeonTeal.copy(alpha = 0.2f), ArcaneViolet.copy(alpha = 0.1f)) else listOf(ArcaneViolet.copy(alpha = 0.2f), NeonTeal.copy(alpha = 0.1f)))
            ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(if (isVision) AppIcons.Image else AppIcons.AutoAwesome, contentDescription = null, tint = if (isVision) NeonTeal else ArcaneLight, modifier = Modifier.size(32.dp))
        }
        Text(text = if (isVision) "Vision Mode" else "Ask anything", style = MaterialTheme.typography.displayMedium, color = TextPrimary)
        Text(text = if (isVision) "Gemma can see your image." else "Everything runs offline.", style = MaterialTheme.typography.bodyMedium, color = TextSecondary, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(modifier = Modifier.height(16.dp))
        val suggestions = if (isVision) listOf("What is this?", "Describe details") else listOf("Tell a joke", "Write a haiku")
        suggestions.forEach { suggestion ->
            SuggestionChip(onClick = { onSuggestionClick(suggestion) }, label = { Text(suggestion, style = MaterialTheme.typography.bodySmall, color = ArcaneLight) })
        }
    }
}

@Composable
private fun SuggestionChip(
    onClick: () -> Unit,
    label: @Composable () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = SurfaceCard.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, BorderSubtle.copy(alpha = 0.3f))
    ) {
        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            label()
        }
    }
}

@Composable
private fun ChatBubble(
    message: ChatMessage,
    onOptionClick: (String) -> Unit,
    onLongPress: () -> Unit,
) {
    val isUser = message.role == Role.USER
    val alignment = if (isUser) Alignment.End else Alignment.Start
    val bgColor = if (isUser) ArcaneViolet.copy(alpha = 0.15f) else SurfaceCard.copy(alpha = 0.5f)
    val shape = if (isUser) {
        RoundedCornerShape(20.dp, 4.dp, 20.dp, 20.dp)
    } else {
        RoundedCornerShape(4.dp, 20.dp, 20.dp, 20.dp)
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalAlignment = alignment
    ) {
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (!isUser) {
                Box(
                    modifier = Modifier.padding(bottom = 4.dp, end = 8.dp).size(28.dp).clip(CircleShape).background(Brush.linearGradient(listOf(ArcaneViolet, NeonTeal))),
                    contentAlignment = Alignment.Center
                ) {
                    Text("G", style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
            }

            Surface(
                color = bgColor,
                shape = shape,
                modifier = Modifier.combinedClickable(
                    onClick = {},
                    onLongClick = onLongPress
                )
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    if (message.image != null) {
                        Image(
                            bitmap = message.image.asImageBitmap(),
                            contentDescription = null,
                            modifier = Modifier.padding(bottom = 8.dp).sizeIn(maxWidth = 200.dp, maxHeight = 200.dp).clip(RoundedCornerShape(12.dp)),
                            contentScale = ContentScale.Fit
                        )
                    }
                    Text(
                        text = message.text,
                        color = TextPrimary,
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            }
        }

        // GenUI Option Chips
        if (!isUser) {
            FlowRow(
                modifier = Modifier.padding(top = 8.dp, start = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val suggestions = listOf("Tell me more", "Summarize this")
                suggestions.forEach { option ->
                    SuggestionChip(
                        onClick = { onOptionClick(option) },
                        label = { Text(option, style = MaterialTheme.typography.labelSmall, color = NeonTeal) }
                    )
                }
            }
        }
    }
}

@Composable
private fun InputArea(
    text: String,
    selectedImage: android.graphics.Bitmap?,
    isGenerating: Boolean,
    isListening: Boolean,
    rmsLevel: Float,
    engineReady: Boolean,
    isAiSpeaking: Boolean,
    onStopSpeaking: () -> Unit,
    onStopGeneration: () -> Unit,
    onTextChange: (String) -> Unit,
    onAttachClick: () -> Unit,
    onClearImage: () -> Unit,
    onSend: () -> Unit,
    onVoiceClick: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, DeepVoid))).navigationBarsPadding().imePadding().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AnimatedVisibility(visible = isAiSpeaking) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(ArcaneViolet.copy(alpha = 0.1f))
                    .clickable { onStopSpeaking() }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                VoiceVisualizer(rmsLevel = 5f) // Fixed level for AI speaking animation
                Spacer(Modifier.width(8.dp))
                Text("AI is speaking... Tap to stop", style = MaterialTheme.typography.labelSmall, color = ArcaneLight)
            }
        }

        AnimatedVisibility(visible = selectedImage != null) {
            selectedImage?.let { bmp ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    Box {
                        Image(bitmap = bmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)).border(0.5.dp, BorderGlow, RoundedCornerShape(12.dp)))
                        Box(modifier = Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp).size(20.dp).clip(CircleShape).background(DangerRose).clickable { onClearImage() }, contentAlignment = Alignment.Center) {
                            Icon(AppIcons.Close, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(SurfaceCard).border(width = 1.dp, brush = Brush.linearGradient(if (selectedImage != null) listOf(NeonTeal, NeonTeal.copy(alpha = 0.3f)) else listOf(ArcaneViolet.copy(alpha = 0.6f), BorderSubtle)), shape = RoundedCornerShape(20.dp)).padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            IconButton(onClick = onAttachClick, enabled = !isGenerating, modifier = Modifier.size(44.dp)) {
                Icon(if (selectedImage != null) AppIcons.Image else AppIcons.AttachFile, contentDescription = null, tint = if (selectedImage != null) ArcaneViolet else TextMuted, modifier = Modifier.size(20.dp))
            }

            BasicTextField(
                value = text, onValueChange = onTextChange, modifier = Modifier.weight(1f).padding(vertical = 10.dp), textStyle = MaterialTheme.typography.bodyLarge.copy(color = TextPrimary), maxLines = 5, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), cursorBrush = SolidColor(ArcaneViolet),
                decorationBox = { inner ->
                    if (text.isEmpty()) Text(text = if (selectedImage != null) "Ask about this image…" else "Message Gemma…", style = MaterialTheme.typography.bodyLarge, color = TextMuted)
                    inner()
                }
            )

            IconButton(onClick = onVoiceClick, modifier = Modifier.size(44.dp)) {
                if (isListening) {
                    VoiceVisualizer(rmsLevel = rmsLevel)
                } else {
                    Icon(AppIcons.MicNone, contentDescription = null, tint = TextMuted, modifier = Modifier.size(20.dp))
                }
            }

            val sendReady = text.isNotBlank() && engineReady && !isGenerating
            Box(modifier = Modifier.padding(4.dp).size(40.dp).clip(CircleShape).background(if (sendReady || isGenerating) Brush.linearGradient(listOf(ArcaneViolet, NeonTeal.copy(alpha = 0.8f))) else Brush.linearGradient(listOf(BorderSubtle, BorderSubtle))).clickable(enabled = sendReady || isGenerating) { 
                if (isGenerating) onStopGeneration() else onSend() 
            }, contentAlignment = Alignment.Center) {
                if (isGenerating) Icon(AppIcons.Stop, contentDescription = "Stop", tint = Color.White, modifier = Modifier.size(18.dp))
                else Icon(AppIcons.ArrowUpward, contentDescription = null, tint = if (sendReady) Color.White else TextMuted, modifier = Modifier.size(18.dp))
            }
        }
        Text(text = "On-device · Private · No internet needed", style = MaterialTheme.typography.labelSmall, color = TextMuted, modifier = Modifier.align(Alignment.CenterHorizontally))
    }
}
