package com.echotalk.data

import java.util.UUID

enum class MessageRole { USER, ASSISTANT }

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: MessageRole,
    val text: String,
    /** User's spoken audio (WAV bytes), so they can replay and hear themselves. */
    val userAudio: ByteArray? = null,
    /** Assistant's spoken audio (WAV bytes), for replay. */
    val assistantAudio: ByteArray? = null,
    /** When the model spoke, this is the transcript of what it said. */
    val transcript: String = "",
    /** Grammar / usage feedback attached to a user message. Shown in a collapsible card. */
    val correction: String = "",
    /** True when this user turn came from the mic rather than the keyboard. */
    val spokeAudio: Boolean = false,
) {
    override fun equals(other: Any?) = this === other
    override fun hashCode() = System.identityHashCode(this)
}
