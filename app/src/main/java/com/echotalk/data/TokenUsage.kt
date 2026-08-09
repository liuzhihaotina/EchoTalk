package com.echotalk.data

/**
 * Token usage statistics for the current conversation.
 */
data class TokenUsage(
    val currentTokens: Int = 0,
    val maxTokens: Int = 0,
    val usagePercent: Float = 0f,
    val messageCount: Int = 0,
    val systemPromptTokens: Int = 0,
    val historyTokens: Int = 0,
) {
    fun formatUsage(): String {
        return if (maxTokens > 0) {
            "$currentTokens / ${formatNumber(maxTokens)} tokens (${(usagePercent * 100).toInt()}%)"
        } else {
            "$currentTokens tokens"
        }
    }
    
    fun formatShort(): String {
        return if (maxTokens > 0) {
            "${(usagePercent * 100).toInt()}% (${formatNumber(currentTokens)}/${formatNumber(maxTokens)})"
        } else {
            "${formatNumber(currentTokens)} tokens"
        }
    }
    
    private fun formatNumber(n: Int): String = when {
        n >= 1_000_000 -> "%.1fM".format(n / 1_000_000f)
        n >= 1_000 -> "%.1fK".format(n / 1_000f)
        else -> n.toString()
    }
    
    fun needsCompression(threshold: Float): Boolean {
        return usagePercent >= threshold && maxTokens > 0
    }
    
    fun getWarningLevel(): WarningLevel = when {
        usagePercent >= 0.9f -> WarningLevel.CRITICAL
        usagePercent >= 0.8f -> WarningLevel.HIGH
        usagePercent >= 0.6f -> WarningLevel.MEDIUM
        else -> WarningLevel.NORMAL
    }
}

enum class WarningLevel {
    NORMAL,
    MEDIUM,
    HIGH,
    CRITICAL
}
