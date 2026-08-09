package com.echotalk.ui

import android.annotation.SuppressLint
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TipsAndUpdates
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Book
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowInsetsCompat
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import com.echotalk.data.ChatMessage
import com.echotalk.data.MessageRole
import com.echotalk.data.ReplyMode
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    vm: ChatViewModel,
    micPermissionGranted: Boolean,
    onRequestMicPermission: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val messages by vm.messages.collectAsState()
    val settings by vm.settings.collectAsState()
    val recording by vm.recording.collectAsState()
    val thinking by vm.thinking.collectAsState()
    val streamingText by vm.streamingText.collectAsState()
    val vmError by vm.error.collectAsState()
    val playError by vm.audioPlayer.lastError.collectAsState()
    val status by vm.status.collectAsState()
    val amplitude by vm.recordingAmplitude.collectAsState()
    val playingId by vm.audioPlayer.playingId.collectAsState()
    val tokenUsage by vm.tokenUsage.collectAsState()
    val sessions by vm.availableSessions.collectAsState()

    var textInput by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val error = vmError ?: playError
    
    var showTokenDetails by remember { mutableStateOf(false) }
    var showSessionManager by remember { mutableStateOf(false) }
    var showVocabulary by remember { mutableStateOf(false) }
    
    val availableReasoningModes = remember(settings.modelId) { vm.getAvailableReasoningModes() }
    val currentReasoningMode = vm.getCurrentReasoningMode()

    LaunchedEffect(messages.size, streamingText) {
        val target = messages.size + if (streamingText.isNotBlank()) 1 else 0
        if (target > 0) listState.animateScrollToItem(target - 1)
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {},
                actions = {
                    // Token usage indicator — always clickable to view details & compress
                    TokenUsageIndicator(
                        usage = tokenUsage,
                        onCompress = { showTokenDetails = true },
                        alwaysClickable = true,
                    )
                    
                    // Reasoning mode selector (if supported)
                    if (availableReasoningModes.size > 1) {
                        ReasoningModeSelector(
                            currentMode = currentReasoningMode,
                            availableModes = availableReasoningModes,
                            onModeSelect = { mode ->
                                vm.updateSettings { it.copy(reasoningMode = mode.apiValue ?: "normal") }
                            },
                        )
                    }
                    
                    IconButton(onClick = { vm.newConversation() }) {
                        Icon(Icons.Default.Refresh, "New conversation")
                    }
                    IconButton(onClick = { showSessionManager = true }) {
                        Icon(Icons.Default.History, "Sessions")
                    }
                    IconButton(onClick = { showVocabulary = true }) {
                        Icon(Icons.Default.Book, "Vocabulary")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, "Settings")
                    }
                },
            )
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .imePadding()
            ) {
                if (settings.scenario.isNotBlank() && settings.scenario != "Free talk") {
                    ScenarioBar(settings.scenario)
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (messages.isEmpty() && streamingText.isBlank()) {
                        item { EmptyState(settings.scenario) }
                    }

                    items(messages, key = { it.id }) { msg ->
                        MessageBubble(
                            msg = msg,
                            playingId = playingId,
                            onPlay = { bytes ->
                                if (playingId == msg.id) vm.audioPlayer.stop()
                                else scope.launch { vm.audioPlayer.play(msg.id, bytes) }
                            },
                        )
                    }

                    if (streamingText.isNotBlank()) {
                        item {
                            MessageBubble(
                                msg = ChatMessage(role = MessageRole.ASSISTANT, text = streamingText),
                                playingId = null,
                                onPlay = {},
                            )
                        }
                    }

                    if (thinking && streamingText.isBlank()) {
                        item { TypingIndicator(status) }
                    }
                }

                error?.let { msg ->
                    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                msg,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { vm.clearError() }) {
                                Icon(
                                    Icons.Default.Close,
                                    "Dismiss",
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }
                }

                if (recording) {
                    RecordingBar(
                        amplitude = amplitude,
                        holdToTalk = vm.voiceInputMode() == VoiceInputMode.HOLD_TO_RECORD,
                        onCancel = { vm.cancelRecording() },
                    )
                }

                InputBar(
                    text = textInput,
                    onTextChange = { textInput = it },
                    replyMode = settings.replyMode,
                    onReplyModeChange = { mode -> vm.updateSettings { it.copy(replyMode = mode) } },
                    enabled = !thinking && !recording,
                    recording = recording,
                    onSend = {
                        vm.sendMessage(textInput)
                        textInput = ""
                    },
                    onMicPress = @SuppressLint("MissingPermission") {
                        if (micPermissionGranted) vm.onMicPress() else onRequestMicPermission()
                    },
                    onMicRelease = { vm.onMicRelease() },
                )
            }
        }
        
        // Token usage detail dialog
        if (showTokenDetails) {
            AlertDialog(
                onDismissRequest = { showTokenDetails = false },
                properties = DialogProperties(usePlatformDefaultWidth = false),
            ) {
                TokenUsageCard(
                    usage = tokenUsage,
                    onCompress = {
                        scope.launch {
                            vm.compressContext()
                            showTokenDetails = false
                        }
                    },
                    onDismiss = { showTokenDetails = false },
                )
            }
        }
        
        // Session manager sheet
        if (showSessionManager) {
            SessionManagerSheet(
                sessions = sessions,
                currentSessionId = vm.currentSessionId.collectAsState().value,
                onLoadSession = { sessionId ->
                    scope.launch {
                        vm.loadSession(sessionId)
                        showSessionManager = false
                    }
                },
                onDeleteSession = { sessionId ->
                    scope.launch {
                        vm.deleteSession(sessionId)
                    }
                },
                onSaveCurrentSession = { title ->
                    scope.launch {
                        vm.saveCurrentSession(title)
                    }
                },
                onNewSession = {
                    vm.newConversation()
                    showSessionManager = false
                },
                onDismiss = { showSessionManager = false },
            )
        }
        
        // Vocabulary management
        if (showVocabulary) {
            androidx.compose.ui.window.Dialog(
                onDismissRequest = { showVocabulary = false },
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    decorFitsSystemWindows = false
                )
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    VocabularyNavigator(
                        vm = vm,
                        onDismiss = { showVocabulary = false }
                    )
                }
            }
        }
    }
}

@Composable
private fun ScenarioBar(scenario: String) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
        Text(
            "Scenario: $scenario",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun EmptyState(scenario: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Default.GraphicEq,
            null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(12.dp))
        Text("Let's practice English", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            if (scenario.isBlank() || scenario == "Free talk")
                "Hold the mic and say hello, or type a message."
            else
                "Hold the mic and start the \"$scenario\" conversation.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun TypingIndicator(status: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            status ?: "Thinking…",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun InputBar(
    text: String,
    onTextChange: (String) -> Unit,
    replyMode: ReplyMode,
    onReplyModeChange: (ReplyMode) -> Unit,
    enabled: Boolean,
    recording: Boolean,
    onSend: () -> Unit,
    onMicPress: () -> Unit,
    onMicRelease: () -> Unit,
) {
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            if (!recording) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReplyMode.entries.forEach { mode ->
                        FilterChip(
                            selected = replyMode == mode,
                            onClick = { onReplyModeChange(mode) },
                            label = {
                                Text(
                                    when (mode) {
                                        ReplyMode.TEXT -> "Text"
                                        ReplyMode.VOICE -> "Voice"
                                        ReplyMode.BOTH -> "Both"
                                    }
                                )
                            },
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                if (!recording) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = onTextChange,
                        placeholder = { Text("Type, or hold the mic to speak") },
                        modifier = Modifier.weight(1f),
                        enabled = enabled,
                        maxLines = 4,
                        shape = RoundedCornerShape(24.dp),
                    )
                } else {
                    // Empty spacer to push mic button to the right during recording
                    Spacer(Modifier.weight(1f))
                }

                if (text.isNotBlank()) {
                    FilledIconButton(
                        onClick = onSend,
                        enabled = enabled,
                        modifier = Modifier.size(56.dp),
                    ) {
                        Icon(Icons.Default.Send, "Send")
                    }
                } else {
                    val scale by animateFloatAsState(if (recording) 1.15f else 1f, label = "micScale")
                    Box(
                        Modifier
                            .size(56.dp)
                            .scale(scale)
                            .clip(CircleShape)
                            .background(
                                if (recording) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.primary
                            )
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onPress = {
                                        if (!enabled) return@detectTapGestures
                                        onMicPress()
                                        // Wait for the user to release, regardless of enabled state,
                                        // so we can properly stop recording when they lift their finger.
                                        val released = tryAwaitRelease()
                                        if (released) onMicRelease()
                                    }
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Default.Mic,
                            "Hold to speak",
                            tint = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecordingBar(
    amplitude: Float,
    holdToTalk: Boolean,
    onCancel: () -> Unit,
) {
    Surface(
        tonalElevation = 3.dp,
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    val pulse by animateFloatAsState(
                        targetValue = 1f + amplitude.coerceIn(0f, 0.3f),
                        label = "pulse"
                    )
                    Icon(
                        Icons.Default.Mic,
                        contentDescription = null,
                        modifier = Modifier
                            .size(32.dp)
                            .scale(pulse),
                        tint = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Listening…",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { amplitude.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.error,
                            trackColor = MaterialTheme.colorScheme.error.copy(alpha = 0.3f),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (holdToTalk) "Release to send" else "Stops automatically when you pause",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f),
                        )
                    }
                }
                if (holdToTalk) {
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = onCancel) {
                        Text(
                            "Cancel",
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecordingOverlay(
    amplitude: Float,
    holdToTalk: Boolean,
    onCancel: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f)),
        contentAlignment = Alignment.Center,
    ) {
        Surface(shape = RoundedCornerShape(20.dp), tonalElevation = 6.dp) {
            Column(
                Modifier.padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val pulse by animateFloatAsState(1f + amplitude.coerceIn(0f, 1f), label = "pulse")
                Icon(
                    Icons.Default.Mic,
                    null,
                    modifier = Modifier
                        .size(56.dp)
                        .scale(pulse),
                    tint = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(16.dp))
                Text("Listening…", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { amplitude.coerceIn(0f, 1f) },
                    modifier = Modifier.width(180.dp),
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    if (holdToTalk) "Release to send" else "Stops automatically when you pause",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (holdToTalk) {
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = onCancel) { Text("Cancel") }
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(
    msg: ChatMessage,
    playingId: String?,
    onPlay: (ByteArray) -> Unit,
) {
    val isUser = msg.role == MessageRole.USER
    val audio = if (isUser) msg.userAudio else msg.assistantAudio
    val bodyText = msg.text.ifBlank { msg.transcript }

    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (isUser) 16.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 16.dp,
            ),
            color = if (isUser) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.widthIn(max = 300.dp),
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                when {
                    bodyText.isNotBlank() -> Text(bodyText, style = MaterialTheme.typography.bodyLarge)
                    msg.spokeAudio -> Text(
                        "Voice message",
                        style = MaterialTheme.typography.bodyMedium,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (msg.transcript.isNotBlank() && msg.text.isNotBlank() && msg.transcript != msg.text) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        msg.transcript,
                        style = MaterialTheme.typography.bodySmall,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (audio != null) {
                    Spacer(Modifier.height(4.dp))
                    val playing = playingId == msg.id
                    TextButton(
                        onClick = { onPlay(audio) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Icon(
                            if (playing) Icons.Default.Stop else Icons.Default.PlayArrow,
                            null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (playing) "Stop" else if (isUser) "Hear myself" else "Play",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }

        if (isUser && msg.correction.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            CoachCard(msg.correction)
        }
    }
}

@Composable
private fun CoachCard(text: String) {
    var expanded by remember { mutableStateOf(true) }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = Modifier.widthIn(max = 300.dp),
    ) {
        Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.TipsAndUpdates,
                    null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "Coach",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        if (expanded) "Hide coach feedback" else "Show coach feedback",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }
            if (expanded) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
        }
    }
}
