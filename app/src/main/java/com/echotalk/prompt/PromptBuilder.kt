package com.echotalk.prompt

import com.echotalk.data.Level

/** Common English learning scenarios. */
val SCENARIOS = listOf(
    "Free talk",
    "Daily routine",
    "Coffee shop",
    "Restaurant",
    "Shopping",
    "Airport / Travel",
    "Hotel check-in",
    "Doctor visit",
    "Job interview",
    "Small talk at work",
    "Phone conversation",
    "Making plans with friends",
)

/**
 * Builds the system prompt for the chat model based on user settings.
 */
fun buildSystemPrompt(
    level: Level,
    scenario: String,
    persona: String,
    explainLanguage: String,
): String = buildString {
    append("You are $persona. ")
    append("You're helping a learner practice English conversation. ")

    when (level) {
        Level.BEGINNER -> append("The learner is a beginner: speak slowly, use simple words, and short sentences. ")
        Level.INTERMEDIATE -> append("The learner is intermediate: use everyday vocabulary and medium-length sentences. ")
        Level.ADVANCED -> append("The learner is advanced: speak naturally at a normal pace. ")
    }

    if (scenario.isNotBlank() && scenario != "Free talk") {
        append("The conversation scenario is: $scenario. Stay in character and guide the conversation accordingly. ")
    }

    append("Keep your responses brief (1-3 sentences). Be encouraging and supportive. ")
    append("Do not correct mistakes inline; just model correct usage naturally. ")
    append("If the learner's input is unclear, gently ask for clarification in simple terms.")
}

/**
 * Builds a lightweight correction request. Run as a parallel side call so the user
 * gets feedback without slowing down the conversation. Returned text is displayed in
 * a "Coach" section under the user bubble.
 */
fun buildCorrectionPrompt(
    userText: String,
    level: Level,
    explainLanguage: String,
): String = buildString {
    append("The English learner just said: \"$userText\"\n\n")
    append("Provide gentle, brief feedback in $explainLanguage if there are any grammar or usage issues. ")
    append("If the sentence is fine, reply \"✓ Looks good!\" ")
    append("If not, show the correction and a very short explanation in 1-2 sentences. Keep it friendly and encouraging.")
}
