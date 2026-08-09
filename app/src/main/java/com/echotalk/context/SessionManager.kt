package com.echotalk.context

import android.content.Context
import android.util.Log
import com.echotalk.data.ChatMessage
import com.echotalk.data.MessageRole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * A conversation session with its metadata and messages.
 */
@Serializable
data class ConversationSession(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val createdAt: Long = System.currentTimeMillis(),
    val lastMessageAt: Long = System.currentTimeMillis(),
    val messageCount: Int = 0,
    val estimatedTokens: Int = 0,
) {
    fun displayTitle(): String = title.ifBlank { "Untitled Conversation" }
    
    fun displayTime(): String {
        val now = System.currentTimeMillis()
        val diff = now - lastMessageAt
        return when {
            diff < 60_000 -> "Just now"
            diff < 3600_000 -> "${diff / 60_000}m ago"
            diff < 86400_000 -> "${diff / 3600_000}h ago"
            diff < 604800_000 -> "${diff / 86400_000}d ago"
            else -> "${diff / 604800_000}w ago"
        }
    }
}

/**
 * Persisted message format for storage.
 */
@Serializable
data class StoredMessage(
    val id: String,
    val role: String, // "user" or "assistant"
    val text: String,
    val transcript: String = "",
    val correction: String = "",
    val spokeAudio: Boolean = false,
    val hasUserAudio: Boolean = false,
    val hasAssistantAudio: Boolean = false,
)

/**
 * Manages multiple conversation sessions with persistence.
 */
class SessionManager(private val context: Context) {
    
    private val json = Json { 
        ignoreUnknownKeys = true
        prettyPrint = true
    }
    
    private val sessionsDir = File(context.filesDir, "sessions").apply { mkdirs() }
    private val metadataFile = File(context.filesDir, "sessions_metadata.json")
    
    private val contextManager = ContextManager()
    
    /**
     * List all available sessions, sorted by most recent first.
     */
    suspend fun listSessions(): List<ConversationSession> = withContext(Dispatchers.IO) {
        try {
            if (!metadataFile.exists()) return@withContext emptyList()
            
            val jsonText = metadataFile.readText()
            val sessions = json.decodeFromString<List<ConversationSession>>(jsonText)
            sessions.sortedByDescending { it.lastMessageAt }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to list sessions", e)
            emptyList()
        }
    }
    
    /**
     * Save current conversation as a session.
     */
    suspend fun saveSession(
        sessionId: String,
        title: String,
        messages: List<ChatMessage>,
    ): ConversationSession = withContext(Dispatchers.IO) {
        try {
            val estimatedTokens = contextManager.countHistoryTokens(messages)
            
            val session = ConversationSession(
                id = sessionId,
                title = title,
                createdAt = loadSession(sessionId)?.createdAt ?: System.currentTimeMillis(),
                lastMessageAt = System.currentTimeMillis(),
                messageCount = messages.size,
                estimatedTokens = estimatedTokens,
            )
            
            // Save messages
            val messagesFile = File(sessionsDir, "$sessionId.json")
            val storedMessages = messages.map { it.toStored() }
            messagesFile.writeText(json.encodeToString(storedMessages))
            
            // Save audio files
            messages.forEach { msg ->
                msg.userAudio?.let { saveAudioFile(sessionId, msg.id, "user", it) }
                msg.assistantAudio?.let { saveAudioFile(sessionId, msg.id, "assistant", it) }
            }
            
            // Update metadata
            val sessions = listSessions().toMutableList()
            sessions.removeIf { it.id == sessionId }
            sessions.add(session)
            metadataFile.writeText(json.encodeToString(sessions))
            
            Log.i(TAG, "Saved session $sessionId with ${messages.size} messages")
            session
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save session", e)
            throw e
        }
    }
    
    /**
     * Load a session's messages.
     */
    suspend fun loadSessionMessages(sessionId: String): List<ChatMessage> = withContext(Dispatchers.IO) {
        try {
            val messagesFile = File(sessionsDir, "$sessionId.json")
            if (!messagesFile.exists()) return@withContext emptyList()
            
            val jsonText = messagesFile.readText()
            val stored = json.decodeFromString<List<StoredMessage>>(jsonText)
            
            stored.map { it.toChatMessage(sessionId) }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load session messages", e)
            emptyList()
        }
    }
    
    /**
     * Load session metadata.
     */
    suspend fun loadSession(sessionId: String): ConversationSession? = withContext(Dispatchers.IO) {
        listSessions().firstOrNull { it.id == sessionId }
    }
    
    /**
     * Delete a session and all its data.
     */
    suspend fun deleteSession(sessionId: String) = withContext(Dispatchers.IO) {
        try {
            // Delete messages file
            File(sessionsDir, "$sessionId.json").delete()
            
            // Delete audio files
            val audioDir = File(sessionsDir, sessionId)
            audioDir.deleteRecursively()
            
            // Update metadata
            val sessions = listSessions().filter { it.id != sessionId }
            metadataFile.writeText(json.encodeToString(sessions))
            
            Log.i(TAG, "Deleted session $sessionId")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete session", e)
            throw e
        }
    }
    
    /**
     * Generate a title for a conversation from its first few messages.
     */
    fun generateTitle(messages: List<ChatMessage>): String {
        if (messages.isEmpty()) return "New Conversation"
        
        val firstUserMsg = messages.firstOrNull { it.role == MessageRole.USER }?.text ?: ""
        if (firstUserMsg.isBlank()) return "Voice Conversation"
        
        // Take first sentence or first 40 chars
        val title = firstUserMsg.lines().first().take(40)
        return if (title.length < firstUserMsg.length) "$title..." else title
    }
    
    /**
     * Auto-save current session (called periodically).
     */
    suspend fun autoSave(sessionId: String, messages: List<ChatMessage>): ConversationSession {
        val title = loadSession(sessionId)?.title ?: generateTitle(messages)
        return saveSession(sessionId, title, messages)
    }
    
    private fun saveAudioFile(sessionId: String, messageId: String, type: String, audio: ByteArray) {
        val audioDir = File(sessionsDir, sessionId).apply { mkdirs() }
        val audioFile = File(audioDir, "${messageId}_$type.wav")
        audioFile.writeBytes(audio)
    }
    
    private fun loadAudioFile(sessionId: String, messageId: String, type: String): ByteArray? {
        val audioFile = File(sessionsDir, "$sessionId/${messageId}_$type.wav")
        return if (audioFile.exists()) audioFile.readBytes() else null
    }
    
    private fun ChatMessage.toStored() = StoredMessage(
        id = id,
        role = role.name.lowercase(),
        text = text,
        transcript = transcript,
        correction = correction,
        spokeAudio = spokeAudio,
        hasUserAudio = userAudio != null,
        hasAssistantAudio = assistantAudio != null,
    )
    
    private fun StoredMessage.toChatMessage(sessionId: String) = ChatMessage(
        id = id,
        role = if (role == "user") MessageRole.USER else MessageRole.ASSISTANT,
        text = text,
        userAudio = if (hasUserAudio) loadAudioFile(sessionId, id, "user") else null,
        assistantAudio = if (hasAssistantAudio) loadAudioFile(sessionId, id, "assistant") else null,
        transcript = transcript,
        correction = correction,
        spokeAudio = spokeAudio,
    )
    
    companion object {
        private const val TAG = "SessionManager"
    }
}
