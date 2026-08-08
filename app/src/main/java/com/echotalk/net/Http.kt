package com.echotalk.net

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Shared OkHttp clients. Streaming needs no read timeout, everything else does. */
object Http {
    val normal: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val streaming: OkHttpClient = normal.newBuilder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .callTimeout(10, TimeUnit.MINUTES)
        .build()
}

/** Non-2xx response from an OpenAI-compatible endpoint. */
class ApiException(
    val status: Int,
    val body: String,
    message: String = "HTTP $status: ${body.take(400)}",
) : Exception(message) {

    /**
     * True when the server rejected the request specifically because we asked for
     * something audio related that the model does not support. Used to fall back
     * from native model audio to the ASR/TTS pipeline.
     */
    val looksLikeAudioUnsupported: Boolean
        get() {
            if (status != 400 && status != 404 && status != 422 && status != 500) return false
            val b = body.lowercase()
            val audioWords = listOf("audio", "modalit", "input_audio", "voice", "multimodal")
            val failWords = listOf(
                "not support", "unsupported", "invalid", "unknown", "unexpected",
                "cannot", "can not", "no such", "not allow", "unrecognized", "extra"
            )
            return audioWords.any { b.contains(it) } && failWords.any { b.contains(it) }
        }
}

/** Normalises a user-typed base url into something we can append paths to. */
fun normalizeBaseUrl(raw: String): String {
    var s = raw.trim().trimEnd('/')
    if (s.isEmpty()) return s
    if (!s.startsWith("http://") && !s.startsWith("https://")) s = "https://$s"
    // Tolerate people pasting the full endpoint.
    for (suffix in listOf("/chat/completions", "/audio/speech", "/audio/transcriptions", "/models")) {
        if (s.endsWith(suffix)) s = s.dropLast(suffix.length)
    }
    return s.trimEnd('/')
}
