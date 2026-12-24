package com.echotalk.net

import android.util.Base64
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * WebSocket client for the Qwen-Omni-Realtime API (Bailian / DashScope).
 *
 * Protocol summary (see Aliyun "Qwen-Omni-Realtime" docs):
 *  - Connect to  wss://{host}/api-ws/v1/realtime?model={model}  with  Authorization: Bearer <key>.
 *  - Server sends `session.created`; client replies with `session.update`
 *    (modalities, instructions, voice, audio formats, VAD, input transcription).
 *  - Server sends `session.updated` once the session is ready.
 *  - Client streams mic audio as base64 PCM16 16 kHz mono via `input_audio_buffer.append`.
 *  - Server VAD detects turns, replies with `response.audio.delta` (base64 PCM16 24 kHz)
 *    plus `response.audio_transcript.delta/done` (what it said) and
 *    `conversation.item.input_audio_transcription.completed` (what the user said).
 *  - `input_audio_buffer.speech_started` means the user started talking — the client
 *    should drop locally queued playback (barge-in); the server interrupts the
 *    in-flight response itself (interrupt_response defaults to true).
 */
class RealtimeClient(private val listener: Listener) {

    interface Listener {
        /** session.updated received — safe to start streaming audio. */
        fun onReady()

        /** Final transcript of one user utterance. */
        fun onUserTranscript(text: String)

        /** Streaming text of the assistant's reply (what it is saying). */
        fun onAssistantDelta(delta: String)

        /** Full transcript of the assistant's finished reply. */
        fun onAssistantDone(text: String)

        /** A chunk of PCM16 mono 24 kHz audio from the model. */
        fun onAudio(pcm: ByteArray)

        /** User started speaking — flush any queued playback. */
        fun onSpeechStarted()

        fun onResponseStarted()

        fun onResponseDone()

        /** Connection closed (intentional or not). */
        fun onClosed(reason: String?)

        /** Protocol or transport error text to surface in the UI. */
        fun onError(message: String)
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private var socket: WebSocket? = null

    @Volatile private var voice: String = "Tina"
    @Volatile private var instructions: String = ""
    @Volatile private var silenceMs: Int = 2500
    @Volatile private var responding = false
    @Volatile private var interrupted = false

    fun connect(
        baseUrl: String,
        apiKey: String,
        model: String,
        voice: String,
        instructions: String,
        vadSilenceMs: Int = 2500,
    ) {
        val url = realtimeUrl(baseUrl, model)
        this.voice = voice.ifBlank { "Tina" }
        this.instructions = instructions
        this.silenceMs = vadSilenceMs.coerceIn(200, 6000)
        responding = false
        interrupted = false
        Log.i(TAG, "connecting $url (model=$model)")
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $apiKey")
            .build()
        socket = http.newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                handleEvent(text)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Log.i(TAG, "closed code=$code reason=$reason")
                if (socket === webSocket) socket = null
                listener.onClosed(reason.ifBlank { null })
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.w(TAG, "webSocket failure: ${t.javaClass.simpleName}: ${t.message}")
                if (socket === webSocket) socket = null
                listener.onClosed(t.message ?: t.javaClass.simpleName)
            }
        })
    }

    /** Stream one chunk of 16 kHz PCM16 mono mic audio. */
    fun appendAudio(pcm: ByteArray) {
        val b64 = Base64.encodeToString(pcm, Base64.NO_WRAP)
        send(JSONObject().put("type", "input_audio_buffer.append").put("audio", b64))
    }

    fun close() {
        runCatching { socket?.close(1000, "bye") }
        socket = null
    }

    private fun send(obj: JSONObject) {
        val ok = runCatching { socket?.send(obj.toString()) ?: false }.getOrDefault(false)
        if (!ok) Log.w(TAG, "send failed for type=${obj.optString("type")}")
    }

    private fun sendSessionUpdate() {
        val session = JSONObject()
            .put("modalities", JSONArray().put("text").put("audio"))
            .put("instructions", instructions)
            .put(
                "turn_detection",
                JSONObject()
                    .put("type", "semantic_vad")
                    .put("threshold", 0.5)
                    .put("silence_duration_ms", silenceMs),
            )
            .put(
                "audio",
                JSONObject()
                    .put(
                        "input",
                        JSONObject().put(
                            "format",
                            JSONObject().put("type", "pcm").put("sample_rate", 16000),
                        ),
                    )
                    .put(
                        "output",
                        JSONObject()
                            .put("format", JSONObject().put("type", "pcm").put("sample_rate", 24000))
                            .put("voice", voice),
                    ),
            )
            .put("input_audio_transcription", JSONObject().put("model", "qwen3-asr-flash-realtime"))
        send(JSONObject().put("type", "session.update").put("session", session))
    }

    private fun handleEvent(raw: String) {
        val ev = runCatching { JSONObject(raw) }.getOrNull() ?: return
        when (ev.optString("type")) {
            "session.created" -> sendSessionUpdate()

            "session.updated" -> listener.onReady()

            "error" -> {
                val err = ev.optJSONObject("error")
                val msg = err?.optString("message")?.takeIf { it.isNotBlank() }
                    ?: ev.optString("message").ifBlank { "Realtime API error" }
                Log.w(TAG, "server error event: $msg")
                listener.onError(msg)
            }

            "input_audio_buffer.speech_started" -> {
                // Barge-in: drop local playback; the server interrupts the response itself.
                interrupted = true
                listener.onSpeechStarted()
            }

            "conversation.item.input_audio_transcription.completed" -> {
                val transcript = ev.optString("transcript").trim()
                if (transcript.isNotEmpty()) listener.onUserTranscript(transcript)
            }

            "response.created" -> {
                responding = true
                interrupted = false
                listener.onResponseStarted()
            }

            "response.audio.delta" -> {
                if (interrupted) return
                val delta = ev.optString("delta")
                if (delta.isEmpty()) return
                val pcm = runCatching { Base64.decode(delta, Base64.DEFAULT) }.getOrNull()
                if (pcm != null && pcm.isNotEmpty()) listener.onAudio(pcm)
            }

            "response.audio_transcript.delta", "response.text.delta" -> {
                val delta = ev.optString("delta")
                if (delta.isNotEmpty()) listener.onAssistantDelta(delta)
            }

            "response.audio_transcript.done" -> {
                val transcript = ev.optString("transcript")
                listener.onAssistantDone(transcript)
            }

            "response.done" -> {
                responding = false
                interrupted = false
                listener.onResponseDone()
            }
        }
    }

    companion object {
        private const val TAG = "RealtimeClient"

        /**
         * Derives the Realtime WebSocket URL from the configured HTTP base URL:
         *   https://{host}/compatible-mode/v1   ->   wss://{host}/api-ws/v1/realtime?model=...
         * A wss:// URL is accepted as-is (model query ensured).
         */
        fun realtimeUrl(baseUrl: String, model: String): String {
            val raw = baseUrl.trim()
            val encoded = URLEncoder.encode(model, "UTF-8")
            if (raw.startsWith("wss://") || raw.startsWith("ws://")) {
                return if (raw.contains("model=")) raw else {
                    val sep = if (raw.contains("?")) "&" else "?"
                    "$raw${sep}model=$encoded"
                }
            }
            val url = normalizeBaseUrl(raw).toHttpUrlOrNull()
                ?: throw IllegalArgumentException("Invalid base URL: $baseUrl")
            return "wss://${url.host}/api-ws/v1/realtime?model=$encoded"
        }
    }
}
