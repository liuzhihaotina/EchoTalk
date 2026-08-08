package com.echotalk.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File

/** Calls /audio/transcriptions à la OpenAI Whisper, used when the chat model cannot take audio in. */
object AsrClient {
    suspend fun transcribe(
        baseUrl: String,
        apiKey: String,
        model: String,
        wavFile: File,
    ): String = withContext(Dispatchers.IO) {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("model", model)
            .addFormDataPart("file", wavFile.name, wavFile.asRequestBody("audio/wav".toMediaType()))
            .addFormDataPart("response_format", "json")
            .build()

        val req = Request.Builder()
            .url(normalizeBaseUrl(baseUrl) + "/audio/transcriptions")
            .header("Authorization", "Bearer $apiKey")
            .post(body)
            .build()

        Http.normal.newCall(req).execute().use { resp ->
            val respBody = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw ApiException(resp.code, respBody)
            val obj = JSONObject(respBody)
            obj.optString("text").trim()
        }
    }
}

/** Calls /audio/speech à la OpenAI TTS, used when the chat model cannot emit audio. */
object TtsClient {
    suspend fun synthesize(
        baseUrl: String,
        apiKey: String,
        model: String,
        voice: String,
        input: String,
        speed: Float = 1.0f,
        responseFormat: String = "wav",
    ): ByteArray = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("model", model)
            .put("voice", voice)
            .put("input", input)
            .put("speed", speed.toDouble())
            .put("response_format", responseFormat)

        val req = Request.Builder()
            .url(normalizeBaseUrl(baseUrl) + "/audio/speech")
            .header("Authorization", "Bearer $apiKey")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        Http.normal.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw ApiException(resp.code, resp.body?.string().orEmpty())
            }
            resp.body?.bytes() ?: byteArrayOf()
        }
    }
}
