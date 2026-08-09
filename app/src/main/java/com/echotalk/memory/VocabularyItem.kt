package com.echotalk.memory

import kotlinx.serialization.Serializable

/**
 * Represents a vocabulary item (word/phrase) that the user is learning.
 */
@Serializable
data class VocabularyItem(
    val id: String,
    val word: String,
    val definition: String = "",
    val example: String = "",
    val translation: String = "",
    val addedAt: Long = System.currentTimeMillis(),
    val lastReviewedAt: Long = System.currentTimeMillis(),
    val nextReviewAt: Long = System.currentTimeMillis(),
    val reviewCount: Int = 0,
    val correctCount: Int = 0,
    val incorrectCount: Int = 0,
    val masteryLevel: Int = 0, // 0-5: 0=new, 5=mastered
    val sessionId: String = "", // Which conversation it came from
    val contextSentence: String = "", // The sentence where user encountered it
    val notes: String = "",
) {
    /**
     * Success rate for this word.
     */
    fun successRate(): Float {
        if (reviewCount == 0) return 0f
        return correctCount.toFloat() / reviewCount
    }
    
    /**
     * Whether this word needs review now.
     */
    fun needsReview(): Boolean {
        return System.currentTimeMillis() >= nextReviewAt
    }
    
    /**
     * Whether this word is considered mastered.
     * Criteria: level 5, at least 8 reviews, 90%+ success rate
     */
    fun isMastered(): Boolean {
        return masteryLevel >= 5 && reviewCount >= 8 && successRate() >= 0.9f
    }
    
    /**
     * Days until next review.
     */
    fun daysUntilReview(): Int {
        val diff = nextReviewAt - System.currentTimeMillis()
        return (diff / 86400_000).toInt().coerceAtLeast(0)
    }
}

/**
 * Result of a vocabulary review/quiz.
 */
@Serializable
data class ReviewResult(
    val wordId: String,
    val timestamp: Long = System.currentTimeMillis(),
    val correct: Boolean,
    val responseTime: Long = 0, // milliseconds
    val userResponse: String = "",
)

/**
 * Statistics for vocabulary learning progress.
 */
@Serializable
data class VocabularyStats(
    val totalWords: Int = 0,
    val newWords: Int = 0,
    val learningWords: Int = 0,
    val masteredWords: Int = 0,
    val wordsNeedingReview: Int = 0,
    val totalReviews: Int = 0,
    val overallSuccessRate: Float = 0f,
    val streakDays: Int = 0,
    val lastReviewDate: Long = 0,
)
