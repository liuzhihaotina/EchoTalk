package com.echotalk.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.echotalk.data.*
import com.echotalk.net.LlmClient
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatchImportDialog(
    currentSettings: AppSettings,
    onDismiss: () -> Unit,
    onApply: (ImportSelection, List<ApiEndpoint>, String?, String) -> Unit,
) {
    val scope = rememberCoroutineScope()

    // Load previously saved presets to extract unique endpoints
    val savedPresets = remember {
        ConfigPreset.listFromJson(currentSettings.savedPresets)
    }
    val savedEndpoints = remember(savedPresets) {
        savedPresets.map { it.endpoint }.distinctBy { it.baseUrl.trimEnd('/') + "|" + it.apiKey }
    }

    var inputText by remember { mutableStateOf(currentSettings.lastImportText) }
    var parsedEndpoints by remember { mutableStateOf<List<ApiEndpoint>>(emptyList()) }
    var showInstructions by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }

    // Parse input text on load and when it changes
    LaunchedEffect(inputText) {
        parsedEndpoints = if (inputText.isBlank()) savedEndpoints else ApiEndpointParser.parse(inputText)
    }

    var fetching by remember { mutableStateOf(false) }
    var fetchResults by remember { mutableStateOf<List<EndpointModels>>(emptyList()) }

    var selectedMain by remember { mutableStateOf<ModelRef?>(null) }
    var selectedAsr by remember { mutableStateOf<AudioSource>(AudioSource.Device) }
    var selectedTts by remember { mutableStateOf<AudioSource>(AudioSource.Device) }

    // Collect all chat, ASR, TTS options after fetch.
    val chatOptions = remember(fetchResults) {
        fetchResults.flatMapIndexed { idx, result ->
            result.models
                .filter { ModelClassifier.isChat(it) }
                .sortedWith(compareBy({ ModelClassifier.chatRank(it) }, { it }))
                .map { ModelRef(idx, result.endpoint.name, it) }
        }
    }
    val asrOptions = remember(fetchResults) {
        fetchResults.flatMapIndexed { idx, result ->
            result.models
                .filter { ModelClassifier.isAsr(it) }
                .sortedBy { it }
                .map { ModelRef(idx, result.endpoint.name, it) }
        }
    }
    val ttsOptions = remember(fetchResults) {
        fetchResults.flatMapIndexed { idx, result ->
            result.models
                .filter { ModelClassifier.isTts(it) }
                .sortedBy { it }
                .map { ModelRef(idx, result.endpoint.name, it) }
        }
    }

    val mainHasAudioIn = selectedMain?.let { ModelClassifier.audioIn(it.id) } == true
    val mainHasAudioOut = selectedMain?.let { ModelClassifier.audioOut(it.id) } == true

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth(0.96f)
                .heightIn(max = 640.dp),
        ) {
            Column(
                modifier = Modifier
                    .padding(24.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("批量导入", style = MaterialTheme.typography.headlineSmall)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, "关闭")
                    }
                }

                // Instructions toggle
                TextButton(onClick = { showInstructions = !showInstructions }) {
                    Text(if (showInstructions) "隐藏说明" else "查看格式说明")
                }
                if (showInstructions) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text(
                            ApiConfigTemplate.instructions,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }

                // Show saved endpoints if any
                if (savedEndpoints.isNotEmpty() && inputText.isBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                "已保存 ${savedEndpoints.size} 个服务商",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Spacer(Modifier.height(4.dp))
                            savedEndpoints.forEach { ep ->
                                Text(
                                    "• ${ep.name} (${ep.baseUrl})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "可直接点击『获取模型』重新选择，或粘贴新配置替换",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }

                // Step 1: Paste
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    label = { Text("粘贴配置") },
                    placeholder = { Text(ApiConfigTemplate.template) },
                    minLines = 6,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                )

                if (parsedEndpoints.isNotEmpty()) {
                    Text(
                        "识别到 ${parsedEndpoints.size} 个服务商",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    parsedEndpoints.forEach { ep ->
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Column(Modifier.padding(8.dp)) {
                                Text(ep.name, style = MaterialTheme.typography.labelLarge)
                                Text(ep.baseUrl, style = MaterialTheme.typography.bodySmall)
                                Text("Key: ${ep.keyPreview}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }

                // Step 2: Fetch
                Button(
                    onClick = {
                        scope.launch {
                            fetching = true
                            fetchResults = parsedEndpoints.map { ep ->
                                async {
                                    try {
                                        val list = LlmClient.listModels(ep.baseUrl, ep.apiKey)
                                        EndpointModels(ep, list)
                                    } catch (e: Exception) {
                                        EndpointModels(ep, emptyList(), e.message)
                                    }
                                }
                            }.awaitAll()
                            fetching = false
                            // Auto-select first available chat model.
                            if (selectedMain == null && chatOptions.isNotEmpty()) {
                                selectedMain = chatOptions.first()
                            }
                        }
                    },
                    enabled = !fetching && parsedEndpoints.isNotEmpty(),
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
                    Text(if (fetching) "获取中…" else "获取模型")
                }

                // Fetch results
                if (fetchResults.isNotEmpty()) {
                    HorizontalDivider()
                    Text("模型列表", style = MaterialTheme.typography.titleMedium)
                    fetchResults.forEach { result ->
                        Surface(
                            color = if (result.error != null) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.tertiaryContainer
                            },
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Column(Modifier.padding(8.dp)) {
                                Text(result.endpoint.name, style = MaterialTheme.typography.labelMedium)
                                if (result.error != null) {
                                    Text(
                                        "失败: ${result.error}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                } else {
                                    Text(
                                        "${result.models.size} 个模型",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                }

                // Step 3: Select
                if (chatOptions.isNotEmpty()) {
                    HorizontalDivider()
                    Text("选择模型组合", style = MaterialTheme.typography.titleMedium)

                    // Main LLM
                    DropdownSelector(
                        label = "主对话模型",
                        options = chatOptions,
                        selected = selectedMain,
                        onSelect = { selectedMain = it },
                        display = { it.label },
                    )

                    // ASR
                    val asrChoices = buildList {
                        if (mainHasAudioIn) {
                            add(AudioSource.Native to "原生音频输入 · ${selectedMain!!.id}")
                        }
                        asrOptions.forEach { add(AudioSource.Server(it) to it.label) }
                        add(AudioSource.Device to "设备本地 (Device)")
                    }
                    AudioSourceSelector(
                        label = "语音识别 (ASR)${if (mainHasAudioIn) " - 可选" else ""}",
                        choices = asrChoices,
                        selected = selectedAsr,
                        onSelect = { selectedAsr = it },
                    )

                    // TTS
                    val ttsChoices = buildList {
                        if (mainHasAudioOut) {
                            add(AudioSource.Native to "原生语音输出 · ${selectedMain!!.id}")
                        }
                        ttsOptions.forEach { add(AudioSource.Server(it) to it.label) }
                        add(AudioSource.Device to "设备本地 (Device)")
                    }
                    AudioSourceSelector(
                        label = "语音合成 (TTS)${if (mainHasAudioOut) " - 可选" else ""}",
                        choices = ttsChoices,
                        selected = selectedTts,
                        onSelect = { selectedTts = it },
                    )

                    // Apply
                    OutlinedTextField(
                        value = presetName,
                        onValueChange = { presetName = it },
                        label = { Text("配置名称 (可选)") },
                        placeholder = { Text("例: 日常使用 / 工作配置") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    
                    Button(
                        onClick = {
                            selectedMain?.let { main ->
                                onApply(
                                    ImportSelection(main, selectedAsr, selectedTts),
                                    parsedEndpoints,
                                    presetName.ifBlank { null },
                                    inputText,
                                )
                            }
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = selectedMain != null,
                    ) {
                        Text("应用配置")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DropdownSelector(
    label: String,
    options: List<ModelRef>,
    selected: ModelRef?,
    onSelect: (ModelRef) -> Unit,
    display: (ModelRef) -> String,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
    ) {
        OutlinedTextField(
            value = selected?.let(display).orEmpty(),
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            options.forEach { opt ->
                DropdownMenuItem(
                    text = { Text(display(opt)) },
                    onClick = {
                        onSelect(opt)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun AudioSourceSelector(
    label: String,
    choices: List<Pair<AudioSource, String>>,
    selected: AudioSource,
    onSelect: (AudioSource) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(4.dp))
        choices.forEach { (source, displayName) ->
            Row(Modifier.fillMaxWidth()) {
                RadioButton(
                    selected = selected == source,
                    onClick = { onSelect(source) },
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
        }
    }
}
