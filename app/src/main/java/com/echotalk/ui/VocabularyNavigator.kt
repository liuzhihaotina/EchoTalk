package com.echotalk.ui

import androidx.compose.runtime.*
import kotlinx.coroutines.launch

/**
 * Navigator for vocabulary module screens.
 */
@Composable
fun VocabularyNavigator(
    vm: ChatViewModel,
    onDismiss: () -> Unit,
) {
    val vocabulary by vm.vocabularyManager.vocabulary.collectAsState()
    val stats by vm.vocabularyManager.stats.collectAsState()
    val reviewQueue by vm.vocabularyManager.reviewQueue.collectAsState()
    val storageInfo = remember { vm.vocabularyManager.getStorageInfo() }
    
    var currentScreen by remember { mutableStateOf<VocabScreen>(VocabScreen.List) }
    var selectedWord by remember { mutableStateOf<com.echotalk.memory.VocabularyItem?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showDetailDialog by remember { mutableStateOf(false) }
    var reviewWords by remember { mutableStateOf<List<com.echotalk.memory.VocabularyItem>>(emptyList()) }
    var currentReviewIndex by remember { mutableStateOf(0) }
    var showAnswer by remember { mutableStateOf(false) }
    
    val scope = rememberCoroutineScope()
    
    when (currentScreen) {
        VocabScreen.List -> {
            VocabularyScreen(
                stats = stats,
                vocabulary = vocabulary,
                reviewQueue = reviewQueue,
                storageInfo = storageInfo,
                onStartReview = {
                    scope.launch {
                        reviewWords = vm.vocabularyManager.getWordsForReview(20)
                        if (reviewWords.isNotEmpty()) {
                            currentReviewIndex = 0
                            showAnswer = false
                            currentScreen = VocabScreen.Review
                        }
                    }
                },
                onAddWord = {
                    showAddDialog = true
                },
                onWordClick = { word ->
                    selectedWord = word
                    showDetailDialog = true
                },
                onBack = onDismiss
            )
        }
        
        VocabScreen.Review -> {
            VocabularyReviewScreen(
                currentWord = reviewWords.getOrNull(currentReviewIndex),
                currentIndex = currentReviewIndex,
                totalWords = reviewWords.size,
                showAnswer = showAnswer,
                onShowAnswer = {
                    showAnswer = true
                },
                onCorrect = {
                    scope.launch {
                        reviewWords.getOrNull(currentReviewIndex)?.let { word ->
                            vm.vocabularyManager.recordReview(word.id, correct = true)
                        }
                        // Move to next word
                        if (currentReviewIndex < reviewWords.size - 1) {
                            currentReviewIndex++
                            showAnswer = false
                        } else {
                            currentScreen = VocabScreen.List
                        }
                    }
                },
                onIncorrect = {
                    scope.launch {
                        reviewWords.getOrNull(currentReviewIndex)?.let { word ->
                            vm.vocabularyManager.recordReview(word.id, correct = false)
                        }
                        // Move to next word
                        if (currentReviewIndex < reviewWords.size - 1) {
                            currentReviewIndex++
                            showAnswer = false
                        } else {
                            currentScreen = VocabScreen.List
                        }
                    }
                },
                onSkip = {
                    // Skip without recording
                    if (currentReviewIndex < reviewWords.size - 1) {
                        currentReviewIndex++
                        showAnswer = false
                    } else {
                        currentScreen = VocabScreen.List
                    }
                },
                onBack = {
                    currentScreen = VocabScreen.List
                }
            )
        }
    }
    
    // Add word dialog
    if (showAddDialog) {
        AddWordDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { word, translation, definition, example ->
                scope.launch {
                    vm.vocabularyManager.addWord(
                        word = word,
                        translation = translation,
                        definition = definition,
                        example = example
                    )
                }
            }
        )
    }
    
    // Word detail dialog
    if (showDetailDialog && selectedWord != null) {
        WordDetailDialog(
            word = selectedWord!!,
            onDismiss = { showDetailDialog = false },
            onMarkMastered = {
                scope.launch {
                    vm.vocabularyManager.markAsMastered(selectedWord!!.id)
                }
            },
            onRemove = {
                scope.launch {
                    vm.vocabularyManager.removeWord(selectedWord!!.id)
                }
            }
        )
    }
}

private sealed class VocabScreen {
    object List : VocabScreen()
    object Review : VocabScreen()
}
