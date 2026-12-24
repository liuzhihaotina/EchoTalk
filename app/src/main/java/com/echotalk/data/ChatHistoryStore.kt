package com.echotalk.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Persists the current conversation so the chat continues after the app is
 * closed. Only the text parts are stored — audio stays in memory for the
 * current run.
 */
class ChatHistoryStore(context: Context) {

    private val file = File(context.applicationContext.filesDir, "current_chat.json")

    suspend fun load(): List<ChatMessage> = withContext(Dispatchers.IO) {
        try {
            if (!file.exists()) return@withContext emptyList()
            val arr = JSONArray(file.readText())
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                ChatMessage(
                    role = if (o.optString("role") == "user") MessageRole.USER else MessageRole.ASSISTANT,
                    text = o.optString("text"),
                    transcript = o.optString("transcript"),
                    correction = o.optString("correction"),
                    spokeAudio = o.optBoolean("spokeAudio", false),
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "could not load chat history", e)
            emptyList()
        }
    }

    suspend fun save(messages: List<ChatMessage>) = withContext(Dispatchers.IO) {
        try {
            val arr = JSONArray()
            for (m in messages) {
                if (m.text.isBlank() && m.transcript.isBlank() && !m.spokeAudio) continue
                arr.put(JSONObject().apply {
                    put("role", if (m.role == MessageRole.USER) "user" else "assistant")
                    put("text", m.text)
                    put("transcript", m.transcript)
                    put("correction", m.correction)
                    put("spokeAudio", m.spokeAudio)
                })
            }
            file.writeText(arr.toString())
        } catch (e: Exception) {
            Log.w(TAG, "could not save chat history", e)
        }
    }

    private companion object {
        const val TAG = "ChatHistoryStore"
    }
}
