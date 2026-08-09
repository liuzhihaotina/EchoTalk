package com.echotalk.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * One OpenAI-compatible endpoint pasted by the user.
 * Only the URL and the key are user supplied; model ids are fetched from /models.
 */
data class ApiEndpoint(
    val name: String,
    val baseUrl: String,
    val apiKey: String,
) {
    val keyPreview: String
        get() = if (apiKey.length <= 12) "••••••" else apiKey.take(6) + "…" + apiKey.takeLast(4)

    fun toJson(): JSONObject = JSONObject().apply {
        put("name", name)
        put("baseUrl", baseUrl)
        put("apiKey", apiKey)
    }

    companion object {
        fun fromJson(obj: JSONObject): ApiEndpoint? = runCatching {
            ApiEndpoint(
                name = obj.getString("name"),
                baseUrl = obj.getString("baseUrl"),
                apiKey = obj.getString("apiKey"),
            )
        }.getOrNull()
    }
}

/**
 * A saved configuration preset combining endpoint + model selection.
 * Allows switching between complete setups (e.g., "DeepSeek daily" vs "OpenAI work").
 */
data class ConfigPreset(
    val id: String,  // Unique identifier
    val name: String,  // User-facing label
    val endpoint: ApiEndpoint,
    val modelId: String,
    val capability: AudioCapability,
    val modelVoice: String?,
    val asrProvider: AsrProvider,
    val asrEndpoint: ApiEndpoint?,
    val asrModel: String?,
    val ttsProvider: TtsProvider,
    val ttsEndpoint: ApiEndpoint?,
    val ttsModel: String?,
    val ttsVoice: String?,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("endpoint", endpoint.toJson())
        put("modelId", modelId)
        put("capability", capability.name)
        modelVoice?.let { put("modelVoice", it) }
        put("asrProvider", asrProvider.name)
        asrEndpoint?.let { put("asrEndpoint", it.toJson()) }
        asrModel?.let { put("asrModel", it) }
        put("ttsProvider", ttsProvider.name)
        ttsEndpoint?.let { put("ttsEndpoint", it.toJson()) }
        ttsModel?.let { put("ttsModel", it) }
        ttsVoice?.let { put("ttsVoice", it) }
    }

    companion object {
        fun fromJson(obj: JSONObject): ConfigPreset? = runCatching {
            ConfigPreset(
                id = obj.getString("id"),
                name = obj.getString("name"),
                endpoint = ApiEndpoint.fromJson(obj.getJSONObject("endpoint"))!!,
                modelId = obj.getString("modelId"),
                capability = AudioCapability.valueOf(obj.getString("capability")),
                modelVoice = obj.optString("modelVoice").ifBlank { null },
                asrProvider = AsrProvider.valueOf(obj.getString("asrProvider")),
                asrEndpoint = obj.optJSONObject("asrEndpoint")?.let { ApiEndpoint.fromJson(it) },
                asrModel = obj.optString("asrModel").ifBlank { null },
                ttsProvider = TtsProvider.valueOf(obj.getString("ttsProvider")),
                ttsEndpoint = obj.optJSONObject("ttsEndpoint")?.let { ApiEndpoint.fromJson(it) },
                ttsModel = obj.optString("ttsModel").ifBlank { null },
                ttsVoice = obj.optString("ttsVoice").ifBlank { null },
            )
        }.getOrNull()

        fun listToJson(list: List<ConfigPreset>): String {
            val arr = JSONArray()
            list.forEach { arr.put(it.toJson()) }
            return arr.toString()
        }

        fun listFromJson(json: String): List<ConfigPreset> {
            if (json.isBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(json)
                (0 until arr.length()).mapNotNull { fromJson(arr.getJSONObject(it)) }
            }.getOrDefault(emptyList())
        }
    }
}

/** A model id together with the endpoint it came from. */
data class ModelRef(
    val endpointIndex: Int,
    val endpointName: String,
    val id: String,
) {
    val label: String get() = "$endpointName · $id"
}

/** Result of asking one endpoint for its model list. */
data class EndpointModels(
    val endpoint: ApiEndpoint,
    val models: List<String> = emptyList(),
    val error: String? = null,
)

/** Where speech in / speech out comes from for an imported combination. */
sealed interface AudioSource {
    /** The main chat model handles it natively (audio LLM). */
    data object Native : AudioSource

    /** The phone's own recognizer / TTS engine. */
    data object Device : AudioSource

    /** A dedicated server side ASR or TTS model. */
    data class Server(val model: ModelRef) : AudioSource
}

/** What the user picked in the import dialog. */
data class ImportSelection(
    val main: ModelRef,
    val asr: AudioSource,
    val tts: AudioSource,
)

/**
 * Parses pasted endpoints. Deliberately forgiving: people paste in many shapes.
 *
 * Accepted, mixed freely:
 * ```
 * # SiliconFlow            <- optional label
 * https://api.siliconflow.cn/v1
 * sk-xxx
 *
 * https://api.deepseek.com/v1  sk-yyy      <- url and key on one line
 * https://api.openai.com/v1, sk-zzz        <- comma / pipe / semicolon separated
 * baseUrl=https://foo/v1                   <- key=value form
 * apiKey=sk-aaa
 * ```
 * A JSON array of `{name, baseUrl, apiKey}` also works.
 */
object ApiEndpointParser {

    private val URL_LIKE = Regex("""^[\w.-]+\.[a-zA-Z]{2,}(?::\d+)?(?:/.*)?$""")
    private val SPLITTERS = Regex("""[\s,;|]+""")

    fun parse(raw: String): List<ApiEndpoint> {
        val text = raw.trim().removePrefix("\uFEFF")
        if (text.isEmpty()) return emptyList()
        if (text.startsWith("[") || text.startsWith("{")) {
            parseJson(text)?.let { return it }
        }
        return parseLines(text)
    }

    private fun parseJson(text: String): List<ApiEndpoint>? = runCatching {
        val arr = if (text.startsWith("[")) JSONArray(text) else JSONArray().put(JSONObject(text))
        val out = mutableListOf<ApiEndpoint>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = firstNonBlank(o, "baseUrl", "base_url", "url", "endpoint")
            val key = firstNonBlank(o, "apiKey", "api_key", "key", "token")
            if (url.isBlank() || key.isBlank()) continue
            val name = firstNonBlank(o, "name", "provider", "label")
            out.add(ApiEndpoint(name.ifBlank { hostLabel(url) }, cleanUrl(url), key.trim()))
        }
        out.dedup()
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    private fun firstNonBlank(o: JSONObject, vararg keys: String): String {
        for (k in keys) {
            val v = o.optString(k)
            if (v.isNotBlank()) return v
        }
        return ""
    }

    private fun parseLines(text: String): List<ApiEndpoint> {
        val out = mutableListOf<ApiEndpoint>()
        var pendingName: String? = null
        var pendingUrl: String? = null

        fun emit(url: String, key: String) {
            out.add(ApiEndpoint(pendingName?.takeIf { it.isNotBlank() } ?: hostLabel(url), cleanUrl(url), key))
            pendingName = null
            pendingUrl = null
        }

        for (rawLine in text.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            if (line.startsWith("#") || line.startsWith("//")) {
                val label = line.trimStart('#', '/').trim()
                // A commented-out url is treated as disabled, not as a label.
                if (label.isNotEmpty() && !looksLikeUrl(label.split(SPLITTERS).first())) {
                    pendingName = label
                }
                continue
            }

            val tokens = line.split(SPLITTERS)
                .map { it.trim().trim(',', ';', '|', '"', '\'') }
                .filter { it.isNotEmpty() }
                .map { stripAssignment(it) }

            val url = tokens.firstOrNull { looksLikeUrl(it) }
            val key = tokens.firstOrNull { !looksLikeUrl(it) && looksLikeKey(it) }

            when {
                url != null && key != null -> emit(url, key)
                url != null -> {
                    // Two urls in a row: the first one had no key, drop it.
                    pendingUrl = url
                }
                key != null && pendingUrl != null -> emit(pendingUrl!!, key)
                else -> {
                    // Unrecognised line: could be a bare label above a url.
                    if (pendingUrl == null && tokens.size <= 4) pendingName = line
                }
            }
        }
        return out.dedup()
    }

    /** Turns `baseUrl=https://x` or `key: sk-1` into just the value. */
    private fun stripAssignment(token: String): String {
        val idx = token.indexOfFirst { it == '=' || it == ':' }
        if (idx <= 0) return token
        val head = token.take(idx).lowercase()
        val known = listOf("baseurl", "base_url", "url", "endpoint", "apikey", "api_key", "key", "token")
        if (head !in known) return token
        return token.drop(idx + 1).trim()
    }

    private fun looksLikeUrl(t: String): Boolean {
        val s = t.trim()
        if (s.startsWith("http://") || s.startsWith("https://")) return true
        if (s.startsWith("sk-") || s.startsWith("sk_")) return false
        return URL_LIKE.matches(s) && s.contains('.')
    }

    private fun looksLikeKey(t: String): Boolean =
        t.length >= 8 && !t.contains(' ') && t.any { it.isLetterOrDigit() }

    private fun cleanUrl(raw: String): String {
        var s = raw.trim().trimEnd('/')
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "https://$s"
        return s
    }

    private fun hostLabel(url: String): String {
        val host = url.removePrefix("https://").removePrefix("http://").substringBefore('/')
        val parts = host.split('.').filter { it.isNotEmpty() && it != "www" && it != "api" }
        val name = parts.firstOrNull { it.length > 2 } ?: host
        return name.replaceFirstChar(Char::titlecase)
    }

    private fun List<ApiEndpoint>.dedup(): List<ApiEndpoint> =
        distinctBy { it.baseUrl.trimEnd('/') + "|" + it.apiKey }
}

/**
 * Guesses what a model id is good for. Endpoints list everything they host
 * (chat, embeddings, images, ASR, TTS) in one flat array, so this decides
 * which dropdown each id belongs in.
 */
object ModelClassifier {

    private val AUDIO_IN_OUT = listOf(
        "omni", "realtime", "audio-preview", "gpt-4o-audio", "gpt-audio",
        "step-1o", "glm-4-voice", "gemini-live", "gemini-2.5-flash-preview-native-audio",
    )
    private val AUDIO_IN_ONLY = listOf(
        "qwen2-audio", "qwen-audio", "audio-instruct", "voxtral",
        "gemini-2.0-flash-exp", "audio-flash",
    )
    private val ASR_WORDS = listOf(
        "whisper", "sensevoice", "paraformer", "funasr", "gummy", "fun-asr",
        "-asr", "asr-", "speech-to-text", "stt", "transcrib", "distil-whisper",
    )
    private val TTS_WORDS = listOf(
        "cosyvoice", "chattts", "fish-speech", "fishaudio", "sambert", "kokoro",
        "gpt-sovits", "sovits", "-tts", "tts-", "speech-02", "speech-01",
        "text-to-speech", "melotts", "indextts", "f5-tts", "spark-tts",
    )
    private val NOT_CHAT = listOf(
        "embedding", "embed", "bge-", "gte-", "m3e", "text2vec", "jina-clip",
        "rerank", "reranker", "moderation", "guardrail",
        "stable-diffusion", "sd3", "sdxl", "flux", "kolors", "playground-v2",
        "-image", "image-", "dall-e", "photomaker", "instantid", "ip-adapter",
        "wan-", "cogvideo", "hunyuanvideo", "ltx-video", "-video", "video-",
        "ocr", "upscal", "background-removal", "codegeex-4-nano-embedding",
    )

    fun audioIn(id: String): Boolean {
        val m = id.lowercase()
        return AUDIO_IN_OUT.any { m.contains(it) } || AUDIO_IN_ONLY.any { m.contains(it) }
    }

    fun audioOut(id: String): Boolean {
        val m = id.lowercase()
        return AUDIO_IN_OUT.any { m.contains(it) }
    }

    fun isAsr(id: String): Boolean {
        val m = id.lowercase()
        return ASR_WORDS.any { m.contains(it) } && !isTts(id)
    }

    fun isTts(id: String): Boolean {
        val m = id.lowercase()
        return TTS_WORDS.any { m.contains(it) }
    }

    /** Can hold a conversation. Audio LLMs count; embeddings and image models do not. */
    fun isChat(id: String): Boolean {
        val m = id.lowercase()
        if (audioIn(m) || audioOut(m)) return true
        if (isAsr(m) || isTts(m)) return false
        return NOT_CHAT.none { m.contains(it) }
    }

    /** Best guess voice string for a freshly picked TTS model. */
    fun defaultTtsVoice(id: String): String? {
        val m = id.lowercase()
        return when {
            m.contains("cosyvoice") -> "$id:alex"
            m.contains("fish-speech") || m.contains("fishaudio") -> "$id:alex"
            m.contains("kokoro") -> "$id:alex"
            m.startsWith("tts-") || m.contains("gpt-4o-mini-tts") -> "alloy"
            else -> null
        }
    }

    /** Voice for a model that speaks with its own voice. */
    fun defaultModelVoice(id: String): String? {
        val m = id.lowercase()
        return when {
            m.contains("qwen") && m.contains("omni") -> "Chelsie"
            m.contains("gpt-4o-audio") || m.contains("gpt-audio") -> "alloy"
            else -> null
        }
    }

    /** Sorts likely-useful chat models to the top of a long list. */
    fun chatRank(id: String): Int {
        val m = id.lowercase()
        return when {
            audioOut(m) -> 0
            audioIn(m) -> 1
            m.contains("chat") || m.contains("instruct") -> 2
            else -> 3
        }
    }
}

/** Applies an imported combination on top of the current settings and saves as a preset. */
fun AppSettings.applying(
    selection: ImportSelection,
    endpoints: List<ApiEndpoint>,
    presetName: String? = null,
    importText: String = "",
): AppSettings {
    val mainEp = endpoints.getOrNull(selection.main.endpointIndex) ?: return this
    val mainId = selection.main.id

    val wantNativeIn = selection.asr is AudioSource.Native
    val wantNativeOut = selection.tts is AudioSource.Native
    val capability = when {
        wantNativeIn && wantNativeOut -> AudioCapability.AUDIO_IN_OUT
        wantNativeIn -> AudioCapability.AUDIO_IN
        wantNativeOut -> AudioCapability.AUDIO_OUT
        else -> AudioCapability.TEXT_ONLY
    }

    val asrEp = when (val asr = selection.asr) {
        is AudioSource.Server -> endpoints.getOrNull(asr.model.endpointIndex)
        else -> null
    }
    val asrMdl = (selection.asr as? AudioSource.Server)?.model?.id

    val ttsEp = when (val tts = selection.tts) {
        is AudioSource.Server -> endpoints.getOrNull(tts.model.endpointIndex)
        else -> null
    }
    val ttsMdl = (selection.tts as? AudioSource.Server)?.model?.id

    // Create a new preset from this selection
    val newPreset = ConfigPreset(
        id = System.currentTimeMillis().toString(),
        name = presetName ?: "${mainEp.name} · ${mainId.substringAfterLast('/')}",
        endpoint = mainEp,
        modelId = mainId,
        capability = capability,
        modelVoice = ModelClassifier.defaultModelVoice(mainId),
        asrProvider = when (selection.asr) {
            AudioSource.Device -> AsrProvider.DEVICE
            else -> AsrProvider.SERVER
        },
        asrEndpoint = asrEp,
        asrModel = asrMdl,
        ttsProvider = when (selection.tts) {
            AudioSource.Device -> TtsProvider.DEVICE
            else -> TtsProvider.SERVER
        },
        ttsEndpoint = ttsEp,
        ttsModel = ttsMdl,
        ttsVoice = ttsMdl?.let { ModelClassifier.defaultTtsVoice(it) },
    )

    // Load existing presets and add/update this one
    val existingPresets = ConfigPreset.listFromJson(savedPresets).toMutableList()
    val existingIndex = existingPresets.indexOfFirst {
        it.endpoint.baseUrl.trimEnd('/') == mainEp.baseUrl.trimEnd('/') &&
        it.modelId == mainId
    }
    if (existingIndex >= 0) {
        existingPresets[existingIndex] = newPreset  // Update existing
    } else {
        existingPresets.add(newPreset)  // Add new
    }

    return copy(
        baseUrl = mainEp.baseUrl,
        apiKey = mainEp.apiKey,
        modelId = mainId,
        capability = capability,
        modelVoice = ModelClassifier.defaultModelVoice(mainId) ?: modelVoice,
        savedPresets = ConfigPreset.listToJson(existingPresets),
        lastImportText = importText,  // Save for re-editing
        asrProvider = newPreset.asrProvider,
        asrBaseUrl = asrEp?.baseUrl ?: "",
        asrApiKey = asrEp?.apiKey ?: "",
        asrModel = asrMdl ?: asrModel,
        ttsProvider = newPreset.ttsProvider,
        ttsBaseUrl = ttsEp?.baseUrl ?: "",
        ttsApiKey = ttsEp?.apiKey ?: "",
        ttsModel = ttsMdl ?: ttsModel,
        ttsVoice = newPreset.ttsVoice ?: ttsVoice,
        // A new model invalidates anything learned about the old one.
        learnedAudioIn = null,
        learnedAudioOut = null,
        learnedForModel = "",
    )
}

/** Applies a saved preset to current settings. */
fun AppSettings.applyingPreset(preset: ConfigPreset): AppSettings = copy(
    baseUrl = preset.endpoint.baseUrl,
    apiKey = preset.endpoint.apiKey,
    modelId = preset.modelId,
    capability = preset.capability,
    modelVoice = preset.modelVoice ?: modelVoice,
    asrProvider = preset.asrProvider,
    asrBaseUrl = preset.asrEndpoint?.baseUrl ?: "",
    asrApiKey = preset.asrEndpoint?.apiKey ?: "",
    asrModel = preset.asrModel ?: asrModel,
    ttsProvider = preset.ttsProvider,
    ttsBaseUrl = preset.ttsEndpoint?.baseUrl ?: "",
    ttsApiKey = preset.ttsEndpoint?.apiKey ?: "",
    ttsModel = preset.ttsModel ?: ttsModel,
    ttsVoice = preset.ttsVoice ?: ttsVoice,
    // A new model invalidates anything learned about the old one.
    learnedAudioIn = null,
    learnedAudioOut = null,
    learnedForModel = "",
)

/** Paste template shown in the dialog. */
object ApiConfigTemplate {

    val template: String = """
        # 硅基流动
        https://api.siliconflow.cn/v1
        sk-你的硅基流动密钥

        # DeepSeek
        https://api.deepseek.com/v1
        sk-你的DeepSeek密钥
    """.trimIndent()

    val instructions: String = """
        每个服务商两行：第一行 Base URL，第二行 API Key。
        用 # 开头的行给它起个名字（可省略）。
        也可以写成一行：https://api.deepseek.com/v1  sk-xxx

        粘贴后点「获取模型」，APP 会自动读取每个地址下的可用模型，
        并按主脑 / 语音识别 / 语音合成分类，你只需要在下拉框里挑。
    """.trimIndent()
}
