package com.echotalk.memory

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Manages vocabulary learning and spaced repetition system.
 * 
 * Data storage locations (external cache to avoid filling internal storage):
 * - Vocabulary database: {externalCacheDir}/vocabulary/words.json
 * - Review history: {externalCacheDir}/vocabulary/reviews.json
 * - Backup: {externalCacheDir}/vocabulary/backup/
 */
class VocabularyManager(private val context: Context) {
    
    private val json = Json { 
        ignoreUnknownKeys = true
        prettyPrint = true
    }
    
    // Use external cache directory to minimize impact on internal storage
    private val vocabDir = (context.externalCacheDir ?: context.cacheDir)
        .resolve("vocabulary").apply { mkdirs() }
    
    private val wordsFile = File(vocabDir, "words.json")
    private val reviewsFile = File(vocabDir, "reviews.json")
    private val backupDir = File(vocabDir, "backup").apply { mkdirs() }
    
    private val _vocabulary = MutableStateFlow<List<VocabularyItem>>(emptyList())
    val vocabulary: StateFlow<List<VocabularyItem>> = _vocabulary.asStateFlow()
    
    private val _stats = MutableStateFlow(VocabularyStats())
    val stats: StateFlow<VocabularyStats> = _stats.asStateFlow()
    
    private val _reviewQueue = MutableStateFlow<List<VocabularyItem>>(emptyList())
    val reviewQueue: StateFlow<List<VocabularyItem>> = _reviewQueue.asStateFlow()
    
    init {
        Log.i(TAG, "Vocabulary data directory: ${vocabDir.absolutePath}")
    }
    
    /**
     * Load all vocabulary from disk.
     */
    suspend fun load() = withContext(Dispatchers.IO) {
        try {
            if (wordsFile.exists()) {
                val jsonText = wordsFile.readText()
                val words = json.decodeFromString<List<VocabularyItem>>(jsonText)
                _vocabulary.value = words
                updateStats()
                updateReviewQueue()
                Log.i(TAG, "Loaded ${words.size} vocabulary items")
            } else {
                Log.i(TAG, "No vocabulary file found, starting fresh")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load vocabulary", e)
        }
    }
    
    /**
     * Save all vocabulary to disk.
     */
    suspend fun save() = withContext(Dispatchers.IO) {
        try {
            val jsonText = json.encodeToString(_vocabulary.value)
            wordsFile.writeText(jsonText)
            Log.i(TAG, "Saved ${_vocabulary.value.size} vocabulary items")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save vocabulary", e)
        }
    }
    
    /**
     * Create a backup of current vocabulary.
     */
    suspend fun backup() = withContext(Dispatchers.IO) {
        try {
            val timestamp = System.currentTimeMillis()
            val backupFile = File(backupDir, "words_$timestamp.json")
            wordsFile.copyTo(backupFile, overwrite = true)
            
            // Keep only last 5 backups
            val backups = backupDir.listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList()
            backups.drop(5).forEach { it.delete() }
            
            Log.i(TAG, "Created backup: ${backupFile.name}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create backup", e)
        }
    }
    
    /**
     * Add a new word to the vocabulary.
     */
    suspend fun addWord(
        word: String,
        definition: String = "",
        example: String = "",
        translation: String = "",
        sessionId: String = "",
        contextSentence: String = "",
    ): VocabularyItem = withContext(Dispatchers.IO) {
        // Check if word already exists
        val existing = _vocabulary.value.find { 
            it.word.equals(word, ignoreCase = true) 
        }
        
        if (existing != null) {
            Log.i(TAG, "Word '$word' already exists")
            return@withContext existing
        }
        
        val now = System.currentTimeMillis()
        val newWord = VocabularyItem(
            id = UUID.randomUUID().toString(),
            word = word,
            definition = definition,
            example = example,
            translation = translation,
            addedAt = now,
            lastReviewedAt = now,
            nextReviewAt = now + (10 * 60 * 1000), // First review in 10 minutes
            sessionId = sessionId,
            contextSentence = contextSentence,
        )
        
        _vocabulary.value = _vocabulary.value + newWord
        save()
        updateStats()
        updateReviewQueue()
        
        Log.i(TAG, "Added new word: $word")
        newWord
    }
    
    /**
     * Update an existing word.
     */
    suspend fun updateWord(wordId: String, update: (VocabularyItem) -> VocabularyItem) {
        _vocabulary.value = _vocabulary.value.map { 
            if (it.id == wordId) update(it) else it 
        }
        save()
        updateStats()
        updateReviewQueue()
    }
    
    /**
     * Remove a word from vocabulary (when user marks as mastered or wants to remove).
     */
    suspend fun removeWord(wordId: String) {
        _vocabulary.value = _vocabulary.value.filter { it.id != wordId }
        save()
        updateStats()
        updateReviewQueue()
        Log.i(TAG, "Removed word: $wordId")
    }
    
    /**
     * Record a review result and update the word's schedule.
     */
    suspend fun recordReview(
        wordId: String,
        correct: Boolean,
        userResponse: String = "",
        responseTime: Long = 0,
    ) = withContext(Dispatchers.IO) {
        val word = _vocabulary.value.find { it.id == wordId } ?: return@withContext
        
        val (newLevel, nextReview) = ForgettingCurve.calculateNextReview(
            currentLevel = word.masteryLevel,
            correct = correct,
            reviewCount = word.reviewCount + 1,
        )
        
        val updatedWord = word.copy(
            lastReviewedAt = System.currentTimeMillis(),
            nextReviewAt = nextReview,
            reviewCount = word.reviewCount + 1,
            correctCount = if (correct) word.correctCount + 1 else word.correctCount,
            incorrectCount = if (!correct) word.incorrectCount + 1 else word.incorrectCount,
            masteryLevel = newLevel,
        )
        
        _vocabulary.value = _vocabulary.value.map { 
            if (it.id == wordId) updatedWord else it 
        }
        
        // Save review result
        saveReviewResult(ReviewResult(
            wordId = wordId,
            correct = correct,
            responseTime = responseTime,
            userResponse = userResponse,
        ))
        
        save()
        updateStats()
        updateReviewQueue()
        
        Log.i(TAG, "Review recorded: $wordId, correct=$correct, newLevel=$newLevel, nextReview in ${updatedWord.daysUntilReview()} days")
    }
    
    /**
     * Get words that need review now, sorted by priority.
     */
    suspend fun getWordsForReview(maxCount: Int = 20): List<VocabularyItem> {
        return _vocabulary.value
            .filter { it.needsReview() }
            .sortedByDescending { ForgettingCurve.calculatePriority(it) }
            .take(maxCount)
    }
    
    /**
     * Mark a word as mastered (user self-assessment).
     */
    suspend fun markAsMastered(wordId: String) {
        updateWord(wordId) { word ->
            word.copy(
                masteryLevel = 5,
                correctCount = word.correctCount + 3, // Boost success rate
            )
        }
        Log.i(TAG, "Word marked as mastered: $wordId")
    }
    
    /**
     * Get storage information for display.
     */
    fun getStorageInfo(): StorageInfo {
        val vocabSize = if (wordsFile.exists()) wordsFile.length() else 0
        val reviewsSize = if (reviewsFile.exists()) reviewsFile.length() else 0
        val backupSize = backupDir.listFiles()?.sumOf { it.length() } ?: 0
        val totalSize = vocabSize + reviewsSize + backupSize
        
        return StorageInfo(
            vocabularyPath = wordsFile.absolutePath,
            reviewsPath = reviewsFile.absolutePath,
            backupPath = backupDir.absolutePath,
            vocabularySize = vocabSize,
            reviewsSize = reviewsSize,
            backupSize = backupSize,
            totalSize = totalSize,
        )
    }
    
    /**
     * Clear all vocabulary data (for reset/cleanup).
     */
    suspend fun clearAll() = withContext(Dispatchers.IO) {
        _vocabulary.value = emptyList()
        wordsFile.delete()
        reviewsFile.delete()
        backupDir.deleteRecursively()
        backupDir.mkdirs()
        updateStats()
        updateReviewQueue()
        Log.i(TAG, "Cleared all vocabulary data")
    }
    
    private fun updateStats() {
        val words = _vocabulary.value
        val now = System.currentTimeMillis()
        val oneDayAgo = now - (24 * 60 * 60 * 1000)
        
        val stats = VocabularyStats(
            totalWords = words.size,
            newWords = words.count { it.reviewCount == 0 },
            learningWords = words.count { it.masteryLevel in 1..4 },
            masteredWords = words.count { it.isMastered() },
            wordsNeedingReview = words.count { it.needsReview() },
            totalReviews = words.sumOf { it.reviewCount },
            overallSuccessRate = if (words.isEmpty()) 0f else {
                val totalCorrect = words.sumOf { it.correctCount }
                val totalReviews = words.sumOf { it.reviewCount }
                if (totalReviews == 0) 0f else totalCorrect.toFloat() / totalReviews
            },
            streakDays = calculateStreak(),
            lastReviewDate = words.maxOfOrNull { it.lastReviewedAt } ?: 0,
        )
        
        _stats.value = stats
    }
    
    private fun updateReviewQueue() {
        _reviewQueue.value = _vocabulary.value
            .filter { it.needsReview() }
            .sortedByDescending { ForgettingCurve.calculatePriority(it) }
    }
    
    private suspend fun saveReviewResult(result: ReviewResult) {
        try {
            val reviews = if (reviewsFile.exists()) {
                val jsonText = reviewsFile.readText()
                json.decodeFromString<MutableList<ReviewResult>>(jsonText)
            } else {
                mutableListOf()
            }
            
            reviews.add(result)
            
            // Keep only last 1000 reviews to avoid file bloat
            if (reviews.size > 1000) {
                reviews.subList(0, reviews.size - 1000).clear()
            }
            
            reviewsFile.writeText(json.encodeToString(reviews))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save review result", e)
        }
    }
    
    private fun calculateStreak(): Int {
        // Simple implementation: count consecutive days with reviews
        val reviews = _vocabulary.value.flatMap { word ->
            List(word.reviewCount) { word.lastReviewedAt }
        }.sortedDescending()
        
        if (reviews.isEmpty()) return 0
        
        val oneDayMillis = 24 * 60 * 60 * 1000
        val today = System.currentTimeMillis() / oneDayMillis
        var streak = 0
        var currentDay = today
        
        for (reviewTime in reviews) {
            val reviewDay = reviewTime / oneDayMillis
            if (reviewDay == currentDay || reviewDay == currentDay - 1) {
                if (reviewDay < currentDay) {
                    streak++
                    currentDay = reviewDay
                }
            } else {
                break
            }
        }
        
        return streak
    }
    
    companion object {
        private const val TAG = "VocabularyManager"
    }
}

/**
 * Storage information for vocabulary data.
 */
data class StorageInfo(
    val vocabularyPath: String,
    val reviewsPath: String,
    val backupPath: String,
    val vocabularySize: Long,
    val reviewsSize: Long,
    val backupSize: Long,
    val totalSize: Long,
) {
    fun totalSizeMB(): String = "%.2f MB".format(totalSize / 1024.0 / 1024.0)
    fun vocabularySizeKB(): String = "%.1f KB".format(vocabularySize / 1024.0)
    fun reviewsSizeKB(): String = "%.1f KB".format(reviewsSize / 1024.0)
    fun backupSizeKB(): String = "%.1f KB".format(backupSize / 1024.0)
}
