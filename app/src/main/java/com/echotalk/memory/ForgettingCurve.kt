package com.echotalk.memory

import kotlin.math.pow

/**
 * Implements spaced repetition algorithm based on the forgetting curve.
 * Uses a modified SM-2 (SuperMemo 2) algorithm.
 */
object ForgettingCurve {
    
    /**
     * Base intervals for each mastery level (in milliseconds).
     * Level 0: 10 minutes
     * Level 1: 1 day
     * Level 2: 3 days
     * Level 3: 7 days
     * Level 4: 15 days
     * Level 5: 30 days
     */
    private val BASE_INTERVALS = longArrayOf(
        10 * 60 * 1000,      // 10 minutes
        1 * 24 * 60 * 60 * 1000,   // 1 day
        3 * 24 * 60 * 60 * 1000,   // 3 days
        7 * 24 * 60 * 60 * 1000,   // 7 days
        15 * 24 * 60 * 60 * 1000,  // 15 days
        30 * 24 * 60 * 60 * 1000,  // 30 days
    )
    
    /**
     * Calculate next review time based on current mastery and review result.
     * 
     * @param currentLevel Current mastery level (0-5)
     * @param correct Whether the review was correct
     * @param reviewCount Number of times reviewed
     * @return Pair of (new mastery level, next review timestamp)
     */
    fun calculateNextReview(
        currentLevel: Int,
        correct: Boolean,
        reviewCount: Int,
    ): Pair<Int, Long> {
        val now = System.currentTimeMillis()
        
        // Adjust mastery level
        val newLevel = when {
            correct && currentLevel < 5 -> {
                // Move up if answered correctly
                if (reviewCount % 2 == 1) currentLevel + 1 else currentLevel
            }
            !correct && currentLevel > 0 -> {
                // Move down if answered incorrectly
                (currentLevel - 1).coerceAtLeast(0)
            }
            else -> currentLevel
        }
        
        // Calculate interval with some randomization to avoid clustering
        val baseInterval = BASE_INTERVALS[newLevel.coerceIn(0, 5)]
        val multiplier = if (correct) {
            // If correct, slightly increase interval based on success streak
            1.0 + (reviewCount / 10.0).coerceAtMost(0.5)
        } else {
            // If incorrect, use shorter interval
            0.5
        }
        
        // Add ±10% randomization to avoid all reviews on same day
        val randomFactor = 0.9 + (Math.random() * 0.2)
        val interval = (baseInterval * multiplier * randomFactor).toLong()
        
        val nextReview = now + interval
        
        return Pair(newLevel, nextReview)
    }
    
    /**
     * Calculate priority score for review scheduling.
     * Higher score = more urgent to review.
     */
    fun calculatePriority(item: VocabularyItem): Double {
        val now = System.currentTimeMillis()
        val overdue = (now - item.nextReviewAt).toDouble()
        val dayInMillis = 24 * 60 * 60 * 1000.0
        
        // Base priority on how overdue the review is
        var priority = when {
            overdue > dayInMillis * 7 -> 10.0  // Very overdue
            overdue > dayInMillis * 3 -> 7.0   // Quite overdue
            overdue > dayInMillis -> 5.0       // Overdue
            overdue > 0 -> 3.0                 // Due now
            else -> (overdue / dayInMillis).coerceAtLeast(-2.0) // Not yet due
        }
        
        // Boost priority for words with low mastery
        priority += (5 - item.masteryLevel) * 0.5
        
        // Boost priority for words with poor success rate
        if (item.reviewCount >= 3) {
            val successRate = item.successRate()
            if (successRate < 0.7) {
                priority += (0.7 - successRate) * 5
            }
        }
        
        return priority
    }
    
    /**
     * Get recommended daily review count based on total vocabulary size.
     */
    fun recommendedDailyReviews(totalWords: Int): Int {
        return when {
            totalWords < 20 -> totalWords
            totalWords < 50 -> 20
            totalWords < 100 -> 30
            totalWords < 200 -> 40
            else -> 50
        }
    }
}
