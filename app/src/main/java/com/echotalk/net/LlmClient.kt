package com.echotalk.net

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import kotlin.coroutines.coroutineContext

/** One turn in the conversation as sent to the model. */
data class LlmMessage(
    val role: String,                 // "system" | "user" | "assistant"
    val text: String = "",
    val audio: ByteArray? = null,     // user audio, sent as input_audio
    val audioFormat: String = "wav",
) {
    override fun equals(other: Any?) = this === other
    override fun hashCode() = System.identityHashCode(this)
}

data class LlmRequest(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val messages: List<LlmMessage>,
    val temperature: Float = 0.7f,
    val maxTokens: Int? = null,
    val wantAudioOut: Boolean = false,
    val voice: String = "Chelsie",
    val audioFormat: String = "wav",
    val reasoningEffort: String? = null, // "low" | "medium" | "high" for o1/o3/deepseek-r1
)

data class LlmResult(
    val text: String,
    /** Transcript of the model's own speech, when it returns one. */
    val transcript: String = "",
    /** Raw audio bytes: either a complete container (RIFF/ID3) or raw PCM16. */
    val audio: ByteArray? = null,
) {
    /** Text to show: prefer content, fall back to the spoken transcript. */
    val displayText: String get() = text.ifBlank { transcript }
}

object LlmClient {

    private val JSON = "application/json; charset=utf-8".toMediaType()

    suspend fun listModels(baseUrl: String, apiKey: String): List<String> = withContext(Dispatchers.IO) {
        val url = normalizeBaseUrl(baseUrl) + "/models"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $apiKey")
            .header("Accept", "application/json")
            .get()
            .build()

        Http.normal.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw ApiException(resp.code, body)
            val root = JSONObject(body)
            val arr: JSONArray = when {
                root.has("data") -> root.getJSONArray("data")
                root.has("models") -> root.getJSONArray("models")
                else -> JSONArray()
            }
            (0 until arr.length())
                .mapNotNull { i ->
                    when (val item = arr.opt(i)) {
                        is JSONObject -> item.optString("id").ifBlank { item.optString("name") }
                        is String -> item
                        else -> null
                    }
                }
                .filter { it.isNotBlank() }
                .distinct()
                .sorted()
        }
    }

    /** Plain non-streaming call. Used for short side tasks like grammar feedback. */
    suspend fun complete(req: LlmRequest): LlmResult = withContext(Dispatchers.IO) {
        val payload = buildPayload(req, stream = false)
        val http = Request.Builder()
            .url(normalizeBaseUrl(req.baseUrl) + "/chat/completions")
            .header("Authorization", "Bearer ${req.apiKey}")
            .post(payload.toString().toRequestBody(JSON))
            .build()

        Http.normal.newCall(http).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw ApiException(resp.code, body)
            parseNonStreaming(body)
        }
    }

    /**
     * Streaming call. Emits text deltas through [onText] and returns the full result,
     * including audio when the model speaks.
     */
    suspend fun stream(
        req: LlmRequest,
        onText: (String) -> Unit = {},
    ): LlmResult = withContext(Dispatchers.IO) {
        val payload = buildPayload(req, stream = true)
        val http = Request.Builder()
            .url(normalizeBaseUrl(req.baseUrl) + "/chat/completions")
            .header("Authorization", "Bearer ${req.apiKey}")
            .header("Accept", "text/event-stream")
            .post(payload.toString().toRequestBody(JSON))
            .build()

        val call = Http.streaming.newCall(http)
        call.execute().use { resp ->
            if (!resp.isSuccessful) {
                throw ApiException(resp.code, resp.body?.string().orEmpty())
            }
            val source = resp.body?.source() ?: throw ApiException(resp.code, "empty body")

            val text = StringBuilder()
            val transcript = StringBuilder()
            val audio = Base64Accumulator()

            while (true) {
                if (!coroutineContext.isActive) {
                    call.cancel()
                    break
                }
                val line = source.readUtf8Line() ?: break
                if (line.isBlank()) continue
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data == "[DONE]") break

                val obj = runCatching { JSONObject(data) }.getOrNull() ?: continue
                obj.optJSONObject("error")?.let { err ->
                    throw ApiException(200, err.toString())
                }
                val delta = obj.optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("delta") ?: continue

                extractText(delta.opt("content"))?.let {
                    if (it.isNotEmpty()) {
                        text.append(it)
                        onText(it)
                    }
                }
                delta.optJSONObject("audio")?.let { a ->
                    a.optString("data").takeIf { it.isNotBlank() }?.let { audio.add(it) }
                    a.optString("transcript").takeIf { it.isNotBlank() }?.let { transcript.append(it) }
                }
            }

            LlmResult(
                text = text.toString().trim(),
                transcript = transcript.toString().trim(),
                audio = audio.finish().takeIf { it.isNotEmpty() },
            )
        }
    }

    // --- payload ---

    private fun buildPayload(req: LlmRequest, stream: Boolean): JSONObject {
        val messages = JSONArray()
        for (m in req.messages) {
            val obj = JSONObject().put("role", m.role)
            if (m.role == "user" && m.audio != null) {
                val parts = JSONArray()
                if (m.text.isNotBlank()) {
                    parts.put(JSONObject().put("type", "text").put("text", m.text))
                }
                parts.put(
                    JSONObject()
                        .put("type", "input_audio")
                        .put(
                            "input_audio",
                            JSONObject()
                                .put("data", Base64.encodeToString(m.audio, Base64.NO_WRAP))
                                .put("format", m.audioFormat)
                        )
                )
                obj.put("content", parts)
            } else {
                // Assistant turns go back as plain text; providers reject audio echoes.
                obj.put("content", m.text)
            }
            messages.put(obj)
        }

        val payload = JSONObject()
            .put("model", req.model)
            .put("messages", messages)
            .put("temperature", req.temperature.toDouble())
            .put("stream", stream)

        req.maxTokens?.let { payload.put("max_tokens", it) }
        req.reasoningEffort?.let { payload.put("reasoning_effort", it) }

        if (req.wantAudioOut) {
            payload.put("modalities", JSONArray().put("text").put("audio"))
            payload.put(
                "audio",
                JSONObject().put("voice", req.voice).put("format", req.audioFormat)
            )
        }
        return payload
    }

    // --- response parsing ---

    private fun parseNonStreaming(body: String): LlmResult {
        val root = JSONObject(body)
        root.optJSONObject("error")?.let { throw ApiException(200, it.toString()) }
        val message = root.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
            ?: return LlmResult("")

        val text = extractText(message.opt("content")).orEmpty()
        val audioObj = message.optJSONObject("audio")
        val audioBytes = audioObj?.optString("data")?.takeIf { it.isNotBlank() }?.let {
            runCatching { Base64.decode(it, Base64.DEFAULT) }.getOrNull()
        }
        val transcript = audioObj?.optString("transcript").orEmpty()
        return LlmResult(text.trim(), transcript.trim(), audioBytes)
    }

    /** Content can be a string or an array of parts, depending on the provider. */
    private fun extractText(content: Any?): String? = when (content) {
        null, JSONObject.NULL -> null
        is String -> content
        is JSONArray -> buildString {
            for (i in 0 until content.length()) {
                val part = content.optJSONObject(i) ?: continue
                when (part.optString("type")) {
                    "text", "" -> append(part.optString("text"))
                    else -> {}
                }
            }
        }
        is JSONObject -> content.optString("text").ifBlank { null }
        else -> null
    }

    /**
     * Streamed audio arrives as a sequence of base64 chunks. Chunk boundaries do not
     * always land on 4-character groups, so buffer the remainder between chunks.
     */
    private class Base64Accumulator {
        private val pending = StringBuilder()
        private val out = ByteArrayOutputStream()

        fun add(chunk: String) {
            pending.append(chunk.filterNot { it.isWhitespace() })
            val usable = (pending.length / 4) * 4
            if (usable == 0) return
            val part = pending.substring(0, usable)
            pending.delete(0, usable)
            decodeInto(part)
        }

        fun finish(): ByteArray {
            if (pending.isNotEmpty()) {
                decodeInto(pending.toString())
                pending.clear()
            }
            return out.toByteArray()
        }

        private fun decodeInto(part: String) {
            val whole = runCatching { Base64.decode(part, Base64.DEFAULT) }.getOrNull()
            if (whole != null) {
                out.write(whole)
                return
            }
            // Padding in the middle of the stream: decode group by group.
            var i = 0
            while (i + 4 <= part.length) {
                runCatching { Base64.decode(part.substring(i, i + 4), Base64.DEFAULT) }
                    .getOrNull()?.let { out.write(it) }
                i += 4
            }
        }
    }
}
