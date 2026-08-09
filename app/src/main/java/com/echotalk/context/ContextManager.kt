package com.echotalk.context

import android.util.Log
import com.echotalk.data.ChatMessage
import com.echotalk.data.MessageRole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Token counting and context compression.
 * Uses a simple heuristic: ~4 chars per token for English, ~2 for Chinese.
 */
class ContextManager {

    /**
     * Estimate tokens for a piece of text.
     * Heuristic: split on whitespace & punctuation, multiply by 1.3 for subword overhead.
     */
    fun estimateTokens(text: String): Int {
        if (text.isBlank()) return 0
        // Simple tokenization: split by whitespace and common punctuation
        val words = text.split(Regex("[\\s,.!?;:()\\[\\]{}\"']+")).filter { it.isNotBlank() }
        return (words.size * 1.3).toInt().coerceAtLeast(1)
    }

    /**
     * Count tokens for a conversation history (messages only, not system prompt).
     */
    fun countHistoryTokens(messages: List<ChatMessage>): Int {
        return messages.sumOf { msg ->
            val textTokens = estimateTokens(msg.text)
            val transcriptTokens = if (msg.transcript.isNotBlank()) estimateTokens(msg.transcript) else 0
            val correctionTokens = if (msg.correction.isNotBlank()) estimateTokens(msg.correction) else 0
            // Audio in multimodal models typically counts as ~100-400 tokens per turn
            val audioTokens = if (msg.userAudio != null || msg.assistantAudio != null) 200 else 0
            textTokens + transcriptTokens + correctionTokens + audioTokens + 4 // 4 for role overhead
        }
    }

    /**
     * Estimate system prompt tokens (roughly).
     */
    fun estimateSystemPromptTokens(systemPrompt: String): Int {
        return estimateTokens(systemPrompt) + 10 // overhead for role wrapper
    }

    /**
     * Compress conversation history by removing older messages while preserving structure.
     * Strategies:
     * 1. Keep the most recent N messages
     * 2. Summarize removed portion (optional, future enhancement)
     * 3. Always preserve the first user message (context setter)
     */
    suspend fun compressHistory(
        messages: List<ChatMessage>,
        targetTokens: Int,
    ): List<ChatMessage> = withContext(Dispatchers.Default) {
        if (messages.isEmpty()) return@withContext messages

        var current = messages.toList()
        var currentTokens = countHistoryTokens(current)

        if (currentTokens <= targetTokens) {
            Log.d(TAG, "No compression needed: $currentTokens <= $targetTokens")
            return@withContext current
        }

        // Strategy: keep most recent messages until we fit
        while (current.size > 2 && currentTokens > targetTokens) {
            // Remove the second-oldest message (preserve the very first if possible)
            current = if (current.size > 3) {
                listOf(current.first()) + current.drop(2)
            } else {
                current.drop(1)
            }
            currentTokens = countHistoryTokens(current)
        }

        Log.i(TAG, "Compressed from ${messages.size} to ${current.size} messages, " +
                "${countHistoryTokens(messages)} -> $currentTokens tokens")
        return@withContext current
    }

    /**
     * Create a text summary of removed messages (for future enhancement).
     */
    fun createSummary(messages: List<ChatMessage>): String {
        if (messages.isEmpty()) return ""
        val topics = messages.mapNotNull { 
            if (it.text.length > 20) it.text.take(50) else null 
        }.take(3)
        return if (topics.isNotEmpty()) {
            "[Earlier conversation about: ${topics.joinToString(", ")}...]"
        } else {
            "[${messages.size} earlier messages]"
        }
    }

    companion object {
        private const val TAG = "ContextManager"
    }
}

/**
 * Model capability definition: context window size and reasoning mode support.
 */
data class ModelCapability(
    val maxContextTokens: Int,
    val supportedReasoningModes: List<ReasoningMode> = listOf(ReasoningMode.NORMAL),
) {
    companion object {
        /**
         * Detect model capabilities from model ID.
         * Falls back to conservative defaults.
         */
        fun detect(modelId: String): ModelCapability {
            val m = modelId.lowercase()
            return when {
                // OpenAI models
                m.contains("gpt-4o") -> ModelCapability(128_000, listOf(ReasoningMode.NORMAL, ReasoningMode.EXTENDED))
                m.contains("gpt-4-turbo") -> ModelCapability(128_000)
                m.contains("gpt-4") -> ModelCapability(8_192)
                m.contains("gpt-3.5") -> ModelCapability(16_385)
                
                // OpenAI reasoning models
                m.contains("o1") || m.contains("o3") -> ModelCapability(
                    maxContextTokens = 200_000,
                    supportedReasoningModes = listOf(
                        ReasoningMode.LOW,
                        ReasoningMode.MEDIUM,
                        ReasoningMode.HIGH
                    )
                )
                
                // Anthropic Claude
                m.contains("claude-3") || m.contains("claude-3.5") -> ModelCapability(200_000)
                m.contains("claude-2") -> ModelCapability(100_000)
                m.contains("claude") -> ModelCapability(200_000) // Generic Claude fallback
                
                // Qwen
                m.contains("qwen2.5") -> ModelCapability(32_768)
                m.contains("qwen2") -> ModelCapability(32_768)
                m.contains("qwen-max") -> ModelCapability(8_192)
                m.contains("qwen-turbo") -> ModelCapability(8_192)
                m.contains("qwen") -> ModelCapability(32_768) // Generic Qwen fallback
                
                // DeepSeek
                m.contains("deepseek-r1") || m.contains("deepseek-reasoner") -> ModelCapability(
                    maxContextTokens = 64_000,
                    supportedReasoningModes = listOf(ReasoningMode.LOW, ReasoningMode.MEDIUM, ReasoningMode.HIGH)
                )
                m.contains("deepseek-v3") || m.contains("deepseek-v2.5") -> ModelCapability(64_000)
                m.contains("deepseek") -> ModelCapability(64_000) // Generic DeepSeek fallback
                
                // Gemini
                m.contains("gemini-2.0") -> ModelCapability(1_000_000)
                m.contains("gemini-1.5-pro") -> ModelCapability(2_000_000)
                m.contains("gemini-1.5-flash") -> ModelCapability(1_000_000)
                m.contains("gemini-pro") -> ModelCapability(32_768)
                m.contains("gemini") -> ModelCapability(1_000_000) // Generic Gemini fallback
                
                // Yi
                m.contains("yi-large") -> ModelCapability(32_768)
                m.contains("yi-medium") -> ModelCapability(16_384)
                m.contains("yi") -> ModelCapability(32_768) // Generic Yi fallback
                
                // Mistral / Mixtral
                m.contains("mixtral") -> ModelCapability(32_768)
                m.contains("mistral-large") -> ModelCapability(128_000)
                m.contains("mistral-medium") -> ModelCapability(32_768)
                m.contains("mistral") -> ModelCapability(32_768) // Generic Mistral fallback
                
                // Llama
                m.contains("llama-3.3") || m.contains("llama-3.2") -> ModelCapability(128_000)
                m.contains("llama-3.1") -> ModelCapability(128_000)
                m.contains("llama-3") || m.contains("llama3") -> ModelCapability(8_192)
                m.contains("llama-2") || m.contains("llama2") -> ModelCapability(4_096)
                m.contains("llama") -> ModelCapability(128_000) // Generic Llama fallback (assume modern)
                
                // Conservative fallback
                else -> {
                    Log.w("ModelCapability", "Unknown model: $modelId, using default 32K context")
                    ModelCapability(32_768) // Changed from 8K to 32K for better UX
                }
            }
        }
    }
}

/**
 * Reasoning/thinking intensity modes for models that support explicit reasoning.
 */
enum class ReasoningMode(val displayName: String, val apiValue: String?) {
    /** Default mode - no explicit reasoning control */
    NORMAL("Normal", null),
    
    /** Low reasoning effort (faster, cheaper) */
    LOW("Low Thinking", "low"),
    
    /** Medium reasoning effort (balanced) */
    MEDIUM("Medium Thinking", "medium"),
    
    /** High reasoning effort (thorough, slower) */
    HIGH("High Thinking", "high"),
    
    /** Extended reasoning for complex problems */
    EXTENDED("Extended Thinking", "extended");
    
    companion object {
        fun fromApiValue(value: String?): ReasoningMode {
            return values().firstOrNull { it.apiValue == value } ?: NORMAL
        }
    }
}
