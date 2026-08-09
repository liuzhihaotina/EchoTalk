package com.echotalk.ui

import android.Manifest
import android.app.Application
import android.util.Log
import androidx.annotation.RequiresPermission
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.echotalk.audio.AudioPlayer
import com.echotalk.audio.DeviceAsr
import com.echotalk.audio.DeviceTts
import com.echotalk.audio.WavRecorder
import com.echotalk.audio.ensurePlayableAudio
import com.echotalk.context.ContextManager
import com.echotalk.context.ModelCapability
import com.echotalk.context.ReasoningMode
import com.echotalk.context.SessionManager
import com.echotalk.data.*
import com.echotalk.memory.VocabularyManager
import com.echotalk.memory.VocabularyItem
import com.echotalk.memory.VocabularyStats
import com.echotalk.memory.StorageInfo
import com.echotalk.net.*
import com.echotalk.prompt.buildCorrectionPrompt
import com.echotalk.prompt.buildSystemPrompt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.File

/** What the mic button should do, given the current capability/provider mix. */
enum class VoiceInputMode {
    /** Record a WAV: either the model eats audio directly, or server ASR transcribes it. */
    HOLD_TO_RECORD,
    /** Device speech recognizer runs the whole show and stops on silence. */
    DEVICE_LISTEN,
}

class ChatViewModel(app: Application) : AndroidViewModel(app) {

    private val settingsRepo = SettingsRepository(app)
    val settings: StateFlow<AppSettings> = settingsRepo.settings

    private val contextManager = ContextManager()
    private val sessionManager = SessionManager(app)
    val vocabularyManager = VocabularyManager(app)

    // Current session ID
    private val _currentSessionId = MutableStateFlow(java.util.UUID.randomUUID().toString())
    val currentSessionId: StateFlow<String> = _currentSessionId.asStateFlow()

    val audioPlayer = AudioPlayer(app)
    private val recorder = WavRecorder()
    private val deviceAsr = DeviceAsr(app)
    private val deviceTts by lazy { DeviceTts(getApplication<Application>()) }

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _recording = MutableStateFlow(false)
    val recording: StateFlow<Boolean> = _recording.asStateFlow()

    val recordingAmplitude: StateFlow<Float> = recorder.amplitude

    private val _status = MutableStateFlow<String?>(null)
    /** Transient progress text: "Transcribing…", "Speaking…". */
    val status: StateFlow<String?> = _status.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _thinking = MutableStateFlow(false)
    val thinking: StateFlow<Boolean> = _thinking.asStateFlow()

    private val _streamingText = MutableStateFlow("")
    val streamingText: StateFlow<String> = _streamingText.asStateFlow()

    private val _tokenUsage = MutableStateFlow(TokenUsage())
    val tokenUsage: StateFlow<TokenUsage> = _tokenUsage.asStateFlow()

    private val _availableSessions = MutableStateFlow<List<ConversationSession>>(emptyList())
    val availableSessions: StateFlow<List<ConversationSession>> = _availableSessions.asStateFlow()

    /** Human-readable summary of the active pipeline, shown in the UI. */
    val pipelineLabel: StateFlow<String> = settings
        .map { s ->
            val cap = s.resolvedCapability()
            val inPart = if (cap.takesAudioIn) "model audio-in" else "ASR: ${s.asrProvider.name.lowercase()}"
            val outPart = when {
                s.replyMode == ReplyMode.TEXT -> "text only"
                cap.makesAudioOut -> "model voice"
                else -> "TTS: ${s.ttsProvider.name.lowercase()}"
            }
            "$inPart · $outPart"
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    init {
        // Load sessions on startup
        viewModelScope.launch {
            refreshSessions()
        }
        
        // Load vocabulary on startup
        viewModelScope.launch {
            vocabularyManager.load()
        }
        
        // Auto-save every 30 seconds when there are messages
        viewModelScope.launch {
            while (true) {
                kotlinx.coroutines.delay(30_000)
                if (_messages.value.isNotEmpty()) {
                    autoSaveCurrentSession()
                }
            }
        }
        
        // Update token count whenever messages change
        viewModelScope.launch {
            _messages.collect { messages ->
                updateTokenUsage(messages)
            }
        }
    }

    fun voiceInputMode(): VoiceInputMode {
        val s = settings.value
        val needsWav = s.resolvedCapability().takesAudioIn || s.asrProvider == AsrProvider.SERVER
        return if (needsWav) VoiceInputMode.HOLD_TO_RECORD else VoiceInputMode.DEVICE_LISTEN
    }

    fun clearError() {
        _error.value = null
        audioPlayer.clearError()
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) = settingsRepo.update(transform)

    // ---------------- context management ----------------

    private fun updateTokenUsage(messages: List<ChatMessage>) {
        val s = settings.value
        val modelCapability = ModelCapability.detect(s.modelId)
        val maxTokens = if (s.contextWindowSize > 0) s.contextWindowSize else modelCapability.maxContextTokens
        
        val systemPromptTokens = contextManager.estimateSystemPromptTokens(
            buildSystemPrompt(s.level, s.scenario, s.persona, s.explainLanguage)
        )
        val historyTokens = contextManager.countHistoryTokens(messages)
        val totalTokens = systemPromptTokens + historyTokens
        
        val usagePercent = if (maxTokens > 0) (totalTokens.toFloat() / maxTokens) else 0f
        
        _tokenUsage.value = TokenUsage(
            currentTokens = totalTokens,
            maxTokens = maxTokens,
            usagePercent = usagePercent,
            messageCount = messages.size,
            systemPromptTokens = systemPromptTokens,
            historyTokens = historyTokens,
        )
        
        // Auto-compress if threshold exceeded
        if (s.enableAutoCompress && usagePercent >= s.autoCompressThreshold) {
            viewModelScope.launch {
                compressContext()
            }
        }
    }

    suspend fun compressContext() {
        val s = settings.value
        val modelCapability = ModelCapability.detect(s.modelId)
        val maxTokens = if (s.contextWindowSize > 0) s.contextWindowSize else modelCapability.maxContextTokens
        
        // Target 50% usage after compression
        val targetTokens = (maxTokens * 0.5).toInt()
        
        val compressed = contextManager.compressHistory(_messages.value, targetTokens)
        _messages.value = compressed
        
        _status.value = "Context compressed to ${compressed.size} messages"
        kotlinx.coroutines.delay(2000)
        _status.value = null
    }

    fun getModelCapability(): ModelCapability {
        return ModelCapability.detect(settings.value.modelId)
    }

    fun getAvailableReasoningModes(): List<ReasoningMode> {
        return getModelCapability().supportedReasoningModes
    }

    fun getCurrentReasoningMode(): ReasoningMode {
        return ReasoningMode.values().firstOrNull { 
            it.apiValue == settings.value.reasoningMode || it.name.lowercase() == settings.value.reasoningMode.lowercase()
        } ?: ReasoningMode.NORMAL
    }

    // ---------------- session management ----------------

    suspend fun refreshSessions() {
        _availableSessions.value = sessionManager.listSessions()
    }

    suspend fun saveCurrentSession(title: String) {
        sessionManager.saveSession(_currentSessionId.value, title, _messages.value)
        refreshSessions()
    }

    private suspend fun autoSaveCurrentSession() {
        if (_messages.value.isEmpty()) return
        try {
            sessionManager.autoSave(_currentSessionId.value, _messages.value)
            refreshSessions()
        } catch (e: Exception) {
            Log.w(TAG, "Auto-save failed", e)
        }
    }

    suspend fun loadSession(sessionId: String) {
        try {
            val messages = sessionManager.loadSessionMessages(sessionId)
            _currentSessionId.value = sessionId
            _messages.value = messages
            _error.value = null
            _streamingText.value = ""
            _status.value = null
            audioPlayer.stop()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load session", e)
            _error.value = "Failed to load session: ${e.message}"
        }
    }

    suspend fun deleteSession(sessionId: String) {
        try {
            sessionManager.deleteSession(sessionId)
            refreshSessions()
            if (_currentSessionId.value == sessionId) {
                newConversation()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete session", e)
            _error.value = "Failed to delete session: ${e.message}"
        }
    }

    fun generateSessionTitle(): String {
        return sessionManager.generateTitle(_messages.value)
    }

    // ---------------- text input ----------------

    fun sendMessage(text: String) {
        if (text.isBlank() || _thinking.value) return
        val msg = ChatMessage(role = MessageRole.USER, text = text.trim())
        _messages.value = _messages.value + msg
        runTurn(msg, null)
    }

    // ---------------- voice input ----------------

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun onMicPress() {
        if (_thinking.value || _recording.value) return
        when (voiceInputMode()) {
            VoiceInputMode.HOLD_TO_RECORD -> startRecording()
            VoiceInputMode.DEVICE_LISTEN -> startDeviceListening()
        }
    }

    fun onMicRelease() {
        // Device recognizer decides for itself when the user stopped talking.
        if (voiceInputMode() == VoiceInputMode.HOLD_TO_RECORD) stopRecording()
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    private fun startRecording() {
        try {
            recorder.start()
            _recording.value = true
        } catch (e: Exception) {
            Log.e(TAG, "startRecording", e)
            _error.value = "Cannot start recording: ${e.message}. Check the microphone permission."
        }
    }

    private fun stopRecording() {
        if (!_recording.value) return
        _recording.value = false

        viewModelScope.launch(Dispatchers.IO) {
            var file: File? = null
            try {
                val f = File(getApplication<Application>().cacheDir, "rec_${System.currentTimeMillis()}.wav")
                file = f
                recorder.stop(f)
                val bytes = f.readBytes()
                // 44 bytes = header only, i.e. nothing captured.
                if (bytes.size <= 44 + 3200) {
                    _error.value = "That was too short. Hold the mic while you speak."
                    return@launch
                }
                handleRecordedAudio(bytes)
            } catch (e: Exception) {
                Log.e(TAG, "stopRecording", e)
                _error.value = "Recording failed: ${e.message}"
            } finally {
                file?.delete()
            }
        }
    }

    fun cancelRecording() {
        if (!_recording.value) return
        _recording.value = false
        recorder.cancel()
    }

    private fun startDeviceListening() {
        _recording.value = true
        viewModelScope.launch {
            try {
                val text = deviceAsr.recognize()
                _recording.value = false
                if (text.isBlank()) {
                    _error.value = "No speech detected."
                    return@launch
                }
                val msg = ChatMessage(role = MessageRole.USER, text = text)
                _messages.value = _messages.value + msg
                runTurn(msg, null)
            } catch (e: Exception) {
                _recording.value = false
                Log.w(TAG, "device ASR failed", e)
                _error.value = "Speech recognition failed: ${e.message}. Try switching ASR to SERVER in settings."
            }
        }
    }

    /**
     * Decide how the captured audio reaches the model:
     * native audio-in when supported, otherwise transcribe first.
     */
    private suspend fun handleRecordedAudio(wavBytes: ByteArray) {
        val s = settings.value
        val cap = s.resolvedCapability()

        if (cap.takesAudioIn) {
            // Send the audio itself. Optionally transcribe just so the user sees their words.
            val shown = if (s.transcribeMyVoice) {
                _status.value = "Transcribing…"
                transcribeWithServer(wavBytes, s).also { _status.value = null }
            } else ""
            val msg = ChatMessage(
                role = MessageRole.USER,
                text = shown,
                userAudio = wavBytes,
                spokeAudio = true,
            )
            _messages.value = _messages.value + msg
            runTurn(msg, wavBytes)
        } else {
            _status.value = "Transcribing…"
            val text = transcribeWithServer(wavBytes, s)
            _status.value = null
            if (text.isBlank()) {
                _error.value = "Could not transcribe that. Try again, or check the ASR model in settings."
                return
            }
            val msg = ChatMessage(
                role = MessageRole.USER,
                text = text,
                userAudio = wavBytes,
                spokeAudio = true,
            )
            _messages.value = _messages.value + msg
            runTurn(msg, null)
        }
    }

    private suspend fun transcribeWithServer(wavBytes: ByteArray, s: AppSettings): String {
        val file = File(getApplication<Application>().cacheDir, "asr_${System.currentTimeMillis()}.wav")
        return try {
            file.writeBytes(wavBytes)
            AsrClient.transcribe(s.effectiveAsrBaseUrl(), s.effectiveAsrKey(), s.asrModel, file)
        } catch (e: Exception) {
            Log.w(TAG, "ASR failed", e)
            _error.value = "Transcription failed: ${e.message}"
            ""
        } finally {
            file.delete()
        }
    }

    // ---------------- the turn ----------------

    private fun runTurn(userMsg: ChatMessage, userAudio: ByteArray?) {
        viewModelScope.launch(Dispatchers.IO) {
            _thinking.value = true
            _streamingText.value = ""
            _error.value = null

            try {
                val s = settings.value
                val cap = s.resolvedCapability()

                val history = buildHistory(s, userMsg, userAudio)

                val wantAudio = s.replyMode != ReplyMode.TEXT && cap.makesAudioOut

                val req = LlmRequest(
                    baseUrl = s.baseUrl,
                    apiKey = s.apiKey,
                    model = s.modelId,
                    messages = history,
                    temperature = s.temperature,
                    wantAudioOut = wantAudio,
                    voice = s.modelVoice,
                    audioFormat = "wav",
                    reasoningEffort = getCurrentReasoningMode().apiValue,
                )

                val result = callWithFallbacks(req, s, wantAudio, userAudio != null, userMsg)

                _streamingText.value = ""

                val nativeAudio = result.audio?.let { ensurePlayableAudio(it, s.modelPcmSampleRate) }
                val spokenText = result.displayText

                // No native voice but the user asked for one: synthesize.
                val replyAudio = nativeAudio ?: synthesizeIfNeeded(spokenText, s)

                val reply = ChatMessage(
                    role = MessageRole.ASSISTANT,
                    text = result.text,
                    transcript = result.transcript,
                    assistantAudio = replyAudio,
                )
                _messages.value = _messages.value + reply

                if (s.autoPlayReply && s.replyMode != ReplyMode.TEXT) {
                    if (replyAudio != null) {
                        audioPlayer.play(reply.id, replyAudio)
                    } else if (s.ttsProvider == TtsProvider.DEVICE && spokenText.isNotBlank()) {
                        // Device TTS plays straight through the engine; there are no bytes to keep.
                        runCatching { deviceTts.speak(spokenText) }
                            .onFailure { Log.w(TAG, "device TTS failed", it) }
                    }
                }

                val textForCoach = userMsg.text
                if (s.correctionsEnabled && textForCoach.isNotBlank()) {
                    launchCorrection(userMsg.id, textForCoach, s)
                }
                
                // Extract vocabulary from the conversation
                if (s.vocabularyEnabled && s.autoExtractVocabulary) {
                    extractVocabulary(userMsg.text, reply.text)
                }
            } catch (e: Exception) {
                Log.e(TAG, "runTurn", e)
                _error.value = friendlyError(e)
            } finally {
                _thinking.value = false
                _status.value = null
            }
        }
    }

    /**
     * Runs the request, and when the provider rejects audio, remembers that and retries
     * down the ASR/TTS path instead of failing the turn.
     */
    private suspend fun callWithFallbacks(
        req: LlmRequest,
        s: AppSettings,
        wantAudio: Boolean,
        sentAudioIn: Boolean,
        userMsg: ChatMessage,
    ): LlmResult {
        try {
            return LlmClient.stream(req) { delta -> _streamingText.value += delta }
        } catch (e: ApiException) {
            if (!e.looksLikeAudioUnsupported) throw e

            // Step 1: drop audio output.
            if (wantAudio) {
                Log.i(TAG, "audio-out rejected for ${s.modelId}; falling back to TTS")
                settingsRepo.update {
                    it.copy(learnedAudioOut = false, learnedForModel = it.modelId)
                }
                _streamingText.value = ""
                val retry = req.copy(wantAudioOut = false)
                try {
                    return LlmClient.stream(retry) { delta -> _streamingText.value += delta }
                } catch (e2: ApiException) {
                    if (!e2.looksLikeAudioUnsupported || !sentAudioIn) throw e2
                }
            }

            // Step 2: drop audio input too — transcribe and resend as text.
            if (!sentAudioIn) throw e
            Log.i(TAG, "audio-in rejected for ${s.modelId}; transcribing instead")
            settingsRepo.update {
                it.copy(learnedAudioIn = false, learnedForModel = it.modelId)
            }

            val audio = userMsg.userAudio ?: throw e
            _status.value = "Transcribing…"
            val text = transcribeWithServer(audio, s)
            _status.value = null
            if (text.isBlank()) throw e

            // Show the user what we ended up sending.
            _messages.value = _messages.value.map {
                if (it.id == userMsg.id) it.copy(text = text) else it
            }

            val textOnly = req.copy(
                wantAudioOut = false,
                messages = req.messages.map { m ->
                    if (m.audio != null) LlmMessage(m.role, text) else m
                },
            )
            _streamingText.value = ""
            return LlmClient.stream(textOnly) { delta -> _streamingText.value += delta }
        }
    }

    private fun buildHistory(
        s: AppSettings,
        currentUserMsg: ChatMessage,
        currentAudio: ByteArray?,
    ): List<LlmMessage> {
        val out = mutableListOf<LlmMessage>()
        out += LlmMessage(
            role = "system",
            text = buildSystemPrompt(s.level, s.scenario, s.persona, s.explainLanguage),
        )

        // Previous turns as text; the current turn may carry audio.
        val prior = _messages.value.filter { it.id != currentUserMsg.id }.takeLast(s.historyTurns)
        for (m in prior) {
            val text = m.text.ifBlank { m.transcript }
            if (text.isBlank()) continue
            out += LlmMessage(
                role = if (m.role == MessageRole.USER) "user" else "assistant",
                text = text,
            )
        }

        out += LlmMessage(
            role = "user",
            text = if (currentAudio != null) "" else currentUserMsg.text,
            audio = currentAudio,
            audioFormat = "wav",
        )
        return out
    }

    private suspend fun synthesizeIfNeeded(text: String, s: AppSettings): ByteArray? {
        if (s.replyMode == ReplyMode.TEXT) return null
        if (text.isBlank()) return null
        if (s.ttsProvider != TtsProvider.SERVER) return null

        return try {
            _status.value = "Generating speech…"
            TtsClient.synthesize(
                baseUrl = s.effectiveTtsBaseUrl(),
                apiKey = s.effectiveTtsKey(),
                model = s.ttsModel,
                voice = s.ttsVoice,
                input = text,
                speed = s.ttsSpeed,
                responseFormat = "wav",
            ).takeIf { it.isNotEmpty() }
        } catch (e: Exception) {
            Log.w(TAG, "TTS failed", e)
            _error.value = "Speech generation failed: ${e.message}"
            null
        } finally {
            _status.value = null
        }
    }

    /** Side call for gentle grammar feedback; never blocks the conversation. */
    private fun launchCorrection(messageId: String, userText: String, s: AppSettings) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val result = LlmClient.complete(
                    LlmRequest(
                        baseUrl = s.baseUrl,
                        apiKey = s.apiKey,
                        model = s.modelId,
                        messages = listOf(
                            LlmMessage("user", buildCorrectionPrompt(userText, s.level, s.explainLanguage))
                        ),
                        temperature = 0.2f,
                        maxTokens = 220,
                    )
                )
                val feedback = result.displayText.trim()
                if (feedback.isNotBlank()) {
                    _messages.value = _messages.value.map {
                        if (it.id == messageId) it.copy(correction = feedback) else it
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "correction failed", e)
            }
        }
    }
    
    /** Extract vocabulary from conversation and add to learning list. */
    private fun extractVocabulary(userText: String, assistantText: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val s = settings.value
                // Ask LLM to identify new vocabulary words for the user's level
                val prompt = """
                    Analyze this conversation and extract 1-3 key vocabulary words or phrases that a ${s.level.name.lowercase()} English learner should learn.
                    
                    User said: "$userText"
                    Assistant said: "$assistantText"
                    
                    For each word, provide:
                    1. The word/phrase
                    2. ${s.explainLanguage} translation
                    3. Simple English definition
                    4. An example sentence
                    
                    Format as JSON array:
                    [{"word": "...", "translation": "...", "definition": "...", "example": "..."}]
                    
                    Only include words that are:
                    - Appropriate for ${s.level.name.lowercase()} level
                    - Useful and practical
                    - New or challenging (not basic words like "the", "is", "and")
                    
                    If there are no suitable words to learn, return an empty array [].
                """.trimIndent()
                
                val result = LlmClient.complete(
                    LlmRequest(
                        baseUrl = s.baseUrl,
                        apiKey = s.apiKey,
                        model = s.modelId,
                        messages = listOf(LlmMessage("user", prompt)),
                        temperature = 0.3f,
                        maxTokens = 500,
                    )
                )
                
                val jsonText = result.displayText.trim()
                // Extract JSON array from response (might be wrapped in markdown code blocks)
                val json = if (jsonText.contains("```")) {
                    jsonText.substringAfter("```json").substringAfter("```").substringBefore("```").trim()
                } else {
                    jsonText
                }
                
                // Parse and add words (simple manual parsing to avoid adding kotlinx.serialization complexity)
                if (json.startsWith("[") && json.contains("word")) {
                    // Extract each word entry
                    val entries = json.split("},")
                    for (entry in entries) {
                        val word = entry.substringAfter("\"word\":").substringAfter("\"").substringBefore("\"")
                        val translation = entry.substringAfter("\"translation\":").substringAfter("\"").substringBefore("\"")
                        val definition = entry.substringAfter("\"definition\":").substringAfter("\"").substringBefore("\"")
                        val example = entry.substringAfter("\"example\":").substringAfter("\"").substringBefore("\"")
                        
                        if (word.isNotBlank() && word.length > 1) {
                            vocabularyManager.addWord(
                                word = word,
                                translation = translation,
                                definition = definition,
                                example = example,
                                sessionId = _currentSessionId.value,
                                contextSentence = userText.take(200)
                            )
                            Log.i(TAG, "Added vocabulary: $word")
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Vocabulary extraction failed", e)
            }
        }
    }

    private fun friendlyError(e: Exception): String = when {
        e is ApiException && e.status == 401 -> "Unauthorized (401). Check your API key."
        e is ApiException && e.status == 404 -> "Not found (404). Check the base URL and model id."
        e is ApiException && e.status == 429 -> "Rate limited (429). Wait a moment and try again."
        e is ApiException -> "Server error ${e.status}: ${e.body.take(200)}"
        else -> e.message ?: "Something went wrong."
    }

    fun newConversation() {
        audioPlayer.stop()
        _currentSessionId.value = java.util.UUID.randomUUID().toString()
        _messages.value = emptyList()
        _error.value = null
        _streamingText.value = ""
        _status.value = null
    }

    override fun onCleared() {
        super.onCleared()
        audioPlayer.stop()
        recorder.cancel()
        runCatching { deviceTts.shutdown() }
    }

    private companion object {
        const val TAG = "ChatViewModel"
    }
}
