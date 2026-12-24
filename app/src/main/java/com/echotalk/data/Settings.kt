package com.echotalk.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How the assistant should answer. */
enum class ReplyMode { TEXT, VOICE, BOTH }

/** Where speech-to-text comes from when the chat model cannot take audio in. */
enum class AsrProvider { SERVER, DEVICE }

/** Where text-to-speech comes from when the chat model cannot emit audio. */
enum class TtsProvider { SERVER, DEVICE }

/**
 * Whether the configured chat model can handle audio natively.
 * AUTO guesses from the model id and then learns from real API responses.
 */
enum class AudioCapability {
    AUTO,
    TEXT_ONLY,
    AUDIO_IN,
    AUDIO_OUT,
    AUDIO_IN_OUT;

    val takesAudioIn: Boolean get() = this == AUDIO_IN || this == AUDIO_IN_OUT
    val makesAudioOut: Boolean get() = this == AUDIO_OUT || this == AUDIO_IN_OUT
}

enum class Level { BEGINNER, INTERMEDIATE, ADVANCED }

data class AppSettings(
    // --- LLM endpoint ---
    val baseUrl: String = BAILIAN_REALTIME_BASE_URL,
    val apiKey: String = "",
    val modelId: String = BAILIAN_REALTIME_MODEL,
    val capability: AudioCapability = AudioCapability.AUTO,
    val temperature: Float = 0.7f,

    // --- native audio out (model's own voice) ---
    val modelVoice: String = BAILIAN_REALTIME_VOICE,
    /**
     * Sample rate to assume when the model streams bare PCM16 instead of a WAV container.
     * Qwen-Omni style endpoints use 24000. Wrong value = chipmunk or slow-motion voice.
     */
    val modelPcmSampleRate: Int = 24000,

    // --- fallback ASR ---
    val asrProvider: AsrProvider = AsrProvider.SERVER,
    val asrBaseUrl: String = "",          // blank -> reuse baseUrl
    val asrApiKey: String = "",           // blank -> reuse apiKey
    val asrModel: String = "FunAudioLLM/SenseVoiceSmall",

    // --- fallback TTS ---
    val ttsProvider: TtsProvider = TtsProvider.SERVER,
    val ttsBaseUrl: String = "",          // blank -> reuse baseUrl
    val ttsApiKey: String = "",           // blank -> reuse apiKey
    val ttsModel: String = "FunAudioLLM/CosyVoice2-0.5B",
    val ttsVoice: String = "FunAudioLLM/CosyVoice2-0.5B:alex",
    val ttsSpeed: Float = 1.0f,

    // --- learning ---
    val level: Level = Level.INTERMEDIATE,
    val scenario: String = "Free talk",
    val persona: String = "a friendly, patient English conversation partner named Ellie",
    val correctionsEnabled: Boolean = true,
    val explainLanguage: String = "Chinese",
    val historyTurns: Int = 12,

    // --- UX ---
    val replyMode: ReplyMode = ReplyMode.BOTH,
    val autoPlayReply: Boolean = true,
    val transcribeMyVoice: Boolean = true,
    val hideAssistantTextUntilTapped: Boolean = false,

    // --- updates ---
    val autoCheckUpdates: Boolean = true,

    // --- realtime voice ---
    /** How long the user must stay silent before the server treats the turn as finished. */
    val vadSilenceMs: Int = 2500,

    // --- learned at runtime, not user facing ---
    val learnedAudioIn: Boolean? = null,
    val learnedAudioOut: Boolean? = null,
    val learnedForModel: String = "",
) {
    val isConfigured: Boolean get() = apiKey.isNotBlank() && modelId.isNotBlank() && baseUrl.isNotBlank()

    /** Realtime models (e.g. qwen3.8-omni-flash-realtime) talk over the WebSocket Realtime API. */
    val usesRealtimeApi: Boolean get() = isRealtimeModel(modelId)

    fun effectiveAsrBaseUrl() = asrBaseUrl.ifBlank { baseUrl }
    fun effectiveAsrKey() = asrApiKey.ifBlank { apiKey }
    fun effectiveTtsBaseUrl() = ttsBaseUrl.ifBlank { baseUrl }
    fun effectiveTtsKey() = ttsApiKey.ifBlank { apiKey }

    /** Resolved capability: manual override > learned > heuristic. */
    fun resolvedCapability(): AudioCapability {
        if (capability != AudioCapability.AUTO) return capability
        val guess = guessCapability(modelId)
        if (learnedForModel != modelId) return guess
        val inOk = learnedAudioIn ?: guess.takesAudioIn
        val outOk = learnedAudioOut ?: guess.makesAudioOut
        return when {
            inOk && outOk -> AudioCapability.AUDIO_IN_OUT
            inOk -> AudioCapability.AUDIO_IN
            outOk -> AudioCapability.AUDIO_OUT
            else -> AudioCapability.TEXT_ONLY
        }
    }

    companion object {
        /** Default endpoint: Alibaba Bailian workspace-scoped compatible-mode URL. */
        const val BAILIAN_REALTIME_BASE_URL =
            "https://ws-lvpecbcqo3dp5bjg.cn-beijing.maas.aliyuncs.com/compatible-mode/v1"
        const val BAILIAN_REALTIME_MODEL = "qwen3.8-omni-flash-realtime"
        const val BAILIAN_REALTIME_VOICE = "Tina"

        fun isRealtimeModel(modelId: String): Boolean =
            modelId.contains("realtime", ignoreCase = true)

        /**
         * Best-effort guess from the model id. Anything wrong here self-corrects:
         * the first failed audio request flips the learned flag.
         */
        fun guessCapability(modelId: String): AudioCapability {
            val m = modelId.lowercase()
            val inOut = listOf("omni", "realtime", "audio-preview", "gpt-4o-audio", "step-1o", "glm-4-voice")
            val inOnly = listOf("qwen2-audio", "qwen-audio", "audio-instruct", "voxtral", "gemini-2.0-flash-exp")
            return when {
                inOut.any { m.contains(it) } -> AudioCapability.AUDIO_IN_OUT
                inOnly.any { m.contains(it) } -> AudioCapability.AUDIO_IN
                else -> AudioCapability.TEXT_ONLY
            }
        }
    }
}

class SettingsRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("echotalk_settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        save(next)
        _settings.value = next
    }

    private fun load(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            baseUrl = prefs.getString(K_BASE_URL, d.baseUrl)!!,
            apiKey = prefs.getString(K_API_KEY, d.apiKey)!!,
            modelId = prefs.getString(K_MODEL_ID, d.modelId)!!,
            capability = prefs.enum(K_CAPABILITY, d.capability),
            temperature = prefs.getFloat(K_TEMPERATURE, d.temperature),
            modelVoice = prefs.getString(K_MODEL_VOICE, d.modelVoice)!!,
            modelPcmSampleRate = prefs.getInt(K_MODEL_PCM_RATE, d.modelPcmSampleRate),
            asrProvider = prefs.enum(K_ASR_PROVIDER, d.asrProvider),
            asrBaseUrl = prefs.getString(K_ASR_BASE_URL, d.asrBaseUrl)!!,
            asrApiKey = prefs.getString(K_ASR_API_KEY, d.asrApiKey)!!,
            asrModel = prefs.getString(K_ASR_MODEL, d.asrModel)!!,
            ttsProvider = prefs.enum(K_TTS_PROVIDER, d.ttsProvider),
            ttsBaseUrl = prefs.getString(K_TTS_BASE_URL, d.ttsBaseUrl)!!,
            ttsApiKey = prefs.getString(K_TTS_API_KEY, d.ttsApiKey)!!,
            ttsModel = prefs.getString(K_TTS_MODEL, d.ttsModel)!!,
            ttsVoice = prefs.getString(K_TTS_VOICE, d.ttsVoice)!!,
            ttsSpeed = prefs.getFloat(K_TTS_SPEED, d.ttsSpeed),
            level = prefs.enum(K_LEVEL, d.level),
            scenario = prefs.getString(K_SCENARIO, d.scenario)!!,
            persona = prefs.getString(K_PERSONA, d.persona)!!,
            correctionsEnabled = prefs.getBoolean(K_CORRECTIONS, d.correctionsEnabled),
            explainLanguage = prefs.getString(K_EXPLAIN_LANG, d.explainLanguage)!!,
            historyTurns = prefs.getInt(K_HISTORY_TURNS, d.historyTurns),
            replyMode = prefs.enum(K_REPLY_MODE, d.replyMode),
            autoPlayReply = prefs.getBoolean(K_AUTO_PLAY, d.autoPlayReply),
            transcribeMyVoice = prefs.getBoolean(K_TRANSCRIBE_MINE, d.transcribeMyVoice),
            hideAssistantTextUntilTapped = prefs.getBoolean(K_HIDE_TEXT, d.hideAssistantTextUntilTapped),
            autoCheckUpdates = prefs.getBoolean(K_AUTO_CHECK_UPDATES, d.autoCheckUpdates),
            vadSilenceMs = prefs.getInt(K_VAD_SILENCE_MS, d.vadSilenceMs),
            learnedAudioIn = prefs.nullableBool(K_LEARNED_IN),
            learnedAudioOut = prefs.nullableBool(K_LEARNED_OUT),
            learnedForModel = prefs.getString(K_LEARNED_MODEL, d.learnedForModel)!!,
        )
    }

    private fun save(s: AppSettings) {
        prefs.edit().apply {
            putString(K_BASE_URL, s.baseUrl)
            putString(K_API_KEY, s.apiKey)
            putString(K_MODEL_ID, s.modelId)
            putString(K_CAPABILITY, s.capability.name)
            putFloat(K_TEMPERATURE, s.temperature)
            putString(K_MODEL_VOICE, s.modelVoice)
            putInt(K_MODEL_PCM_RATE, s.modelPcmSampleRate)
            putString(K_ASR_PROVIDER, s.asrProvider.name)
            putString(K_ASR_BASE_URL, s.asrBaseUrl)
            putString(K_ASR_API_KEY, s.asrApiKey)
            putString(K_ASR_MODEL, s.asrModel)
            putString(K_TTS_PROVIDER, s.ttsProvider.name)
            putString(K_TTS_BASE_URL, s.ttsBaseUrl)
            putString(K_TTS_API_KEY, s.ttsApiKey)
            putString(K_TTS_MODEL, s.ttsModel)
            putString(K_TTS_VOICE, s.ttsVoice)
            putFloat(K_TTS_SPEED, s.ttsSpeed)
            putString(K_LEVEL, s.level.name)
            putString(K_SCENARIO, s.scenario)
            putString(K_PERSONA, s.persona)
            putBoolean(K_CORRECTIONS, s.correctionsEnabled)
            putString(K_EXPLAIN_LANG, s.explainLanguage)
            putInt(K_HISTORY_TURNS, s.historyTurns)
            putString(K_REPLY_MODE, s.replyMode.name)
            putBoolean(K_AUTO_PLAY, s.autoPlayReply)
            putBoolean(K_TRANSCRIBE_MINE, s.transcribeMyVoice)
            putBoolean(K_HIDE_TEXT, s.hideAssistantTextUntilTapped)
            putBoolean(K_AUTO_CHECK_UPDATES, s.autoCheckUpdates)
            putInt(K_VAD_SILENCE_MS, s.vadSilenceMs)
            if (s.learnedAudioIn == null) remove(K_LEARNED_IN) else putBoolean(K_LEARNED_IN, s.learnedAudioIn)
            if (s.learnedAudioOut == null) remove(K_LEARNED_OUT) else putBoolean(K_LEARNED_OUT, s.learnedAudioOut)
            putString(K_LEARNED_MODEL, s.learnedForModel)
        }.apply()
    }

    private inline fun <reified T : Enum<T>> SharedPreferences.enum(key: String, fallback: T): T {
        val raw = getString(key, null) ?: return fallback
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
    }

    private fun SharedPreferences.nullableBool(key: String): Boolean? =
        if (contains(key)) getBoolean(key, false) else null

    private companion object {
        const val K_BASE_URL = "base_url"
        const val K_API_KEY = "api_key"
        const val K_MODEL_ID = "model_id"
        const val K_CAPABILITY = "capability"
        const val K_TEMPERATURE = "temperature"
        const val K_MODEL_VOICE = "model_voice"
        const val K_MODEL_PCM_RATE = "model_pcm_rate"
        const val K_ASR_PROVIDER = "asr_provider"
        const val K_ASR_BASE_URL = "asr_base_url"
        const val K_ASR_API_KEY = "asr_api_key"
        const val K_ASR_MODEL = "asr_model"
        const val K_TTS_PROVIDER = "tts_provider"
        const val K_TTS_BASE_URL = "tts_base_url"
        const val K_TTS_API_KEY = "tts_api_key"
        const val K_TTS_MODEL = "tts_model"
        const val K_TTS_VOICE = "tts_voice"
        const val K_TTS_SPEED = "tts_speed"
        const val K_LEVEL = "level"
        const val K_SCENARIO = "scenario"
        const val K_PERSONA = "persona"
        const val K_CORRECTIONS = "corrections"
        const val K_EXPLAIN_LANG = "explain_lang"
        const val K_HISTORY_TURNS = "history_turns"
        const val K_REPLY_MODE = "reply_mode"
        const val K_AUTO_PLAY = "auto_play"
        const val K_TRANSCRIBE_MINE = "transcribe_mine"
        const val K_HIDE_TEXT = "hide_text"
        const val K_AUTO_CHECK_UPDATES = "auto_check_updates"
        const val K_VAD_SILENCE_MS = "vad_silence_ms"
        const val K_LEARNED_IN = "learned_in"
        const val K_LEARNED_OUT = "learned_out"
        const val K_LEARNED_MODEL = "learned_model"
    }
}
