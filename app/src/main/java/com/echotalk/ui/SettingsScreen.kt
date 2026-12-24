package com.echotalk.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.echotalk.BuildConfig
import com.echotalk.data.*
import com.echotalk.net.LlmClient
import com.echotalk.prompt.SCENARIOS
import com.echotalk.update.UpdateChecker
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    onUpdate: (AppSettings) -> Unit,
    canGoBack: Boolean,
    onBack: () -> Unit,
    updateState: UpdateUiState,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var fetching by remember { mutableStateOf(false) }
    var fetchError by remember { mutableStateOf<String?>(null) }
    var fetchNote by remember { mutableStateOf<String?>(null) }
    var showKey by remember { mutableStateOf(false) }
    var showBatchImport by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    if (canGoBack) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!canGoBack) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Text(
                        "Add a base URL, API key and model to start practicing.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            SectionTitle("Model endpoint")
            
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AssistChip(
                    onClick = {
                        onUpdate(
                            settings.copy(
                                baseUrl = "https://api.siliconflow.cn/v1",
                                modelId = "Qwen/Qwen2.5-Omni-7B",
                                capability = AudioCapability.AUTO,
                                asrModel = "FunAudioLLM/SenseVoiceSmall",
                                ttsModel = "FunAudioLLM/CosyVoice2-0.5B",
                                ttsVoice = "FunAudioLLM/CosyVoice2-0.5B:alex",
                                modelVoice = "Chelsie",
                            )
                        )
                    },
                    label = { Text("硅基流动默认") },
                )
                
                AssistChip(
                    onClick = { showBatchImport = true },
                    label = { Text("批量导入") },
                )
            }
            
            // Show saved presets for quick switching
            val savedPresets = remember(settings.savedPresets) {
                ConfigPreset.listFromJson(settings.savedPresets)
            }
            if (savedPresets.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.small,
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            "已保存的配置方案 (点击切换)",
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Spacer(Modifier.height(8.dp))
                        savedPresets.forEach { preset ->
                            val isCurrent = settings.baseUrl.trimEnd('/') == preset.endpoint.baseUrl.trimEnd('/') &&
                                          settings.apiKey == preset.endpoint.apiKey &&
                                          settings.modelId == preset.modelId &&
                                          settings.capability == preset.capability
                            FilterChip(
                                selected = isCurrent,
                                onClick = {
                                    if (!isCurrent) {
                                        onUpdate(settings.applyingPreset(preset))
                                    }
                                },
                                label = { Text(preset.name) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "点击『批量导入』可添加新配置或重新选择模型",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = settings.baseUrl,
                onValueChange = { onUpdate(settings.copy(baseUrl = it)) },
                label = { Text("Base URL") },
                supportingText = { Text("OpenAI-compatible root, e.g. https://api.siliconflow.cn/v1") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = settings.apiKey,
                onValueChange = { onUpdate(settings.copy(apiKey = it)) },
                label = { Text("API key") },
                singleLine = true,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showKey = !showKey }) {
                        Icon(
                            if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            if (showKey) "Hide key" else "Show key",
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = settings.modelId,
                onValueChange = { onUpdate(settings.copy(modelId = it)) },
                label = { Text("Model ID") },
                supportingText = {
                    val guess = AppSettings.guessCapability(settings.modelId)
                    Text(
                        if (settings.capability == AudioCapability.AUTO)
                            "Detected: ${guess.name.lowercase().replace('_', ' ')}"
                        else
                            "Overridden below"
                    )
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                onClick = {
                    scope.launch {
                        fetching = true
                        fetchError = null
                        fetchNote = null
                        try {
                            val list = LlmClient.listModels(settings.baseUrl, settings.apiKey)
                            models = list
                            fetchNote = if (list.isEmpty()) {
                                "Endpoint returned no models. Type the id manually."
                            } else {
                                "${list.size} models available."
                            }
                        } catch (e: Exception) {
                            fetchError = e.message
                        } finally {
                            fetching = false
                        }
                    }
                },
                enabled = !fetching && settings.baseUrl.isNotBlank() && settings.apiKey.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (fetching) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (fetching) "Loading models…" else "Fetch available models")
            }

            if (models.isNotEmpty()) {
                DropdownField(
                    label = "Pick a model",
                    value = settings.modelId,
                    options = models,
                    onSelect = { onUpdate(settings.copy(modelId = it)) },
                )
            }

            fetchNote?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            fetchError?.let {
                Text("Could not load models: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            HorizontalDivider()
            SectionTitle("Audio routing")
            Text(
                "Auto uses the model's own voice when it has one, and falls back to ASR/TTS otherwise. " +
                    "It also self-corrects when the server rejects audio.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            DropdownField(
                label = "Model audio capability",
                value = settings.capability.label(),
                options = AudioCapability.entries.map { it.label() },
                onSelect = { picked ->
                    val cap = AudioCapability.entries.first { it.label() == picked }
                    onUpdate(settings.copy(capability = cap, learnedForModel = ""))
                },
            )

            val cap = settings.resolvedCapability()
            Text(
                "Active: ${cap.label()}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )

            if (cap.makesAudioOut) {
                OutlinedTextField(
                    value = settings.modelVoice,
                    onValueChange = { onUpdate(settings.copy(modelVoice = it)) },
                    label = { Text("Model voice") },
                    supportingText = { Text("Qwen-Omni: Chelsie or Ethan") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = settings.modelPcmSampleRate.toString(),
                    onValueChange = { raw ->
                        raw.filter { it.isDigit() }.take(6).toIntOrNull()?.let {
                            onUpdate(settings.copy(modelPcmSampleRate = it))
                        }
                    },
                    label = { Text("Raw PCM sample rate") },
                    supportingText = { Text("Only used if the voice sounds too fast or slow. Qwen-Omni: 24000") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            HorizontalDivider()
            SectionTitle("Speech to text (fallback)")

            SegmentedRow(
                options = AsrProvider.entries.map { it.name.lowercase().replaceFirstChar(Char::titlecase) },
                selectedIndex = AsrProvider.entries.indexOf(settings.asrProvider),
                onSelect = { onUpdate(settings.copy(asrProvider = AsrProvider.entries[it])) },
            )

            if (settings.asrProvider == AsrProvider.SERVER) {
                OutlinedTextField(
                    value = settings.asrModel,
                    onValueChange = { onUpdate(settings.copy(asrModel = it)) },
                    label = { Text("ASR model") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = settings.asrBaseUrl,
                    onValueChange = { onUpdate(settings.copy(asrBaseUrl = it)) },
                    label = { Text("ASR base URL (optional)") },
                    supportingText = { Text("Blank = same as the model endpoint") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Text(
                    "Uses the phone's recognizer. Works offline on most devices, but there is no recording to replay.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider()
            SectionTitle("Text to speech (fallback)")

            SegmentedRow(
                options = TtsProvider.entries.map { it.name.lowercase().replaceFirstChar(Char::titlecase) },
                selectedIndex = TtsProvider.entries.indexOf(settings.ttsProvider),
                onSelect = { onUpdate(settings.copy(ttsProvider = TtsProvider.entries[it])) },
            )

            if (settings.ttsProvider == TtsProvider.SERVER) {
                OutlinedTextField(
                    value = settings.ttsModel,
                    onValueChange = { onUpdate(settings.copy(ttsModel = it)) },
                    label = { Text("TTS model") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = settings.ttsVoice,
                    onValueChange = { onUpdate(settings.copy(ttsVoice = it)) },
                    label = { Text("TTS voice") },
                    supportingText = { Text("CosyVoice2 format: model:voice, e.g. FunAudioLLM/CosyVoice2-0.5B:alex") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                SliderRow(
                    label = "Speaking speed",
                    value = settings.ttsSpeed,
                    range = 0.5f..1.5f,
                    display = { String.format("%.2fx", it) },
                    onChange = { onUpdate(settings.copy(ttsSpeed = it)) },
                )
            } else {
                Text(
                    "Uses the phone's TTS engine. Plays immediately; replay is not available.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider()
            SectionTitle("Practice")

            DropdownField(
                label = "Your level",
                value = settings.level.name.lowercase().replaceFirstChar(Char::titlecase),
                options = Level.entries.map { it.name.lowercase().replaceFirstChar(Char::titlecase) },
                onSelect = { picked ->
                    onUpdate(settings.copy(level = Level.entries.first { it.name.equals(picked, true) }))
                },
            )

            DropdownField(
                label = "Scenario",
                value = settings.scenario,
                options = SCENARIOS,
                onSelect = { onUpdate(settings.copy(scenario = it)) },
            )

            OutlinedTextField(
                value = settings.persona,
                onValueChange = { onUpdate(settings.copy(persona = it)) },
                label = { Text("Partner persona") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )

            SwitchRow(
                title = "Coach feedback",
                subtitle = "Adds a short correction card under your messages. Costs one extra request per turn.",
                checked = settings.correctionsEnabled,
                onCheckedChange = { onUpdate(settings.copy(correctionsEnabled = it)) },
            )

            if (settings.correctionsEnabled) {
                OutlinedTextField(
                    value = settings.explainLanguage,
                    onValueChange = { onUpdate(settings.copy(explainLanguage = it)) },
                    label = { Text("Explain corrections in") },
                    supportingText = { Text("e.g. Chinese, English, Japanese") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            SliderRow(
                label = "Creativity (temperature)",
                value = settings.temperature,
                range = 0f..1.5f,
                display = { String.format("%.2f", it) },
                onChange = { onUpdate(settings.copy(temperature = it)) },
            )

            SliderRow(
                label = "History kept (${settings.historyTurns} messages)",
                value = settings.historyTurns.toFloat(),
                range = 2f..30f,
                steps = 13,
                display = { "${it.toInt()}" },
                onChange = { onUpdate(settings.copy(historyTurns = it.toInt())) },
            )

            HorizontalDivider()
            SectionTitle("Vocabulary Learning")
            
            SwitchRow(
                title = "Enable vocabulary tracking",
                subtitle = "Track and review words from conversations",
                checked = settings.vocabularyEnabled,
                onCheckedChange = { onUpdate(settings.copy(vocabularyEnabled = it)) },
            )
            
            if (settings.vocabularyEnabled) {
                SwitchRow(
                    title = "Auto-extract vocabulary",
                    subtitle = "Automatically identify and save new words from conversations. Costs one extra request per turn.",
                    checked = settings.autoExtractVocabulary,
                    onCheckedChange = { onUpdate(settings.copy(autoExtractVocabulary = it)) },
                )
                
                SliderRow(
                    label = "Daily review limit (${settings.dailyReviewLimit} words)",
                    value = settings.dailyReviewLimit.toFloat(),
                    range = 5f..50f,
                    steps = 8,
                    display = { "${it.toInt()}" },
                    onChange = { onUpdate(settings.copy(dailyReviewLimit = it.toInt())) },
                )
                
                SwitchRow(
                    title = "Review reminders",
                    subtitle = "Get notified when words need review",
                    checked = settings.reviewReminderEnabled,
                    onCheckedChange = { onUpdate(settings.copy(reviewReminderEnabled = it)) },
                )
            }

            HorizontalDivider()
            SectionTitle("Playback")

            SwitchRow(
                title = "Auto-play replies",
                subtitle = "Speak the answer as soon as it arrives.",
                checked = settings.autoPlayReply,
                onCheckedChange = { onUpdate(settings.copy(autoPlayReply = it)) },
            )

            SwitchRow(
                title = "Transcribe my voice",
                subtitle = "Shows what you said when the model listens to the audio directly. Adds one ASR call.",
                checked = settings.transcribeMyVoice,
                onCheckedChange = { onUpdate(settings.copy(transcribeMyVoice = it)) },
            )

            Text(
                "The API key is stored in app-private storage without encryption. Fine for personal use; " +
                    "avoid keys with broad billing access.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            HorizontalDivider()
            SectionTitle("About")

            Text(
                "EchoTalk v${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodyMedium,
            )

            SwitchRow(
                title = "Auto check for updates",
                subtitle = "Check GitHub releases at startup (at most once a day).",
                checked = settings.autoCheckUpdates,
                onCheckedChange = { onUpdate(settings.copy(autoCheckUpdates = it)) },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = { updateState.checkNow() },
                    enabled = !updateState.checking,
                ) {
                    if (updateState.checking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("Check for updates")
                }
            }

            updateState.statusMessage?.let { msg ->
                Text(
                    msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (updateState.showReleasesLink) {
                TextButton(onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(UpdateChecker.RELEASES_URL))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }) {
                    Text("Open GitHub releases")
                }
            }

            if (canGoBack) {
                Button(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
                    Text("Back to chat")
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
    
    // Batch import dialog
    if (showBatchImport) {
        BatchImportDialog(
            currentSettings = settings,
            onDismiss = { showBatchImport = false },
            onApply = { selection, endpoints, presetName, importText ->
                onUpdate(settings.applying(selection, endpoints, presetName, importText))
                showBatchImport = false
            },
        )
    }
}

private fun AudioCapability.label(): String = when (this) {
    AudioCapability.AUTO -> "Auto detect"
    AudioCapability.TEXT_ONLY -> "Text only"
    AudioCapability.AUDIO_IN -> "Audio in"
    AudioCapability.AUDIO_OUT -> "Audio out"
    AudioCapability.AUDIO_IN_OUT -> "Audio in and out"
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DropdownField(
    label: String,
    value: String,
    options: List<String>,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SegmentedRow(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, label ->
            SegmentedButton(
                selected = selectedIndex == index,
                onClick = { onSelect(index) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
            ) {
                Text(label)
            }
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    display: (Float) -> String,
    onChange: (Float) -> Unit,
    steps: Int = 0,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(display(value), style = MaterialTheme.typography.bodyMedium)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
        )
    }
}
