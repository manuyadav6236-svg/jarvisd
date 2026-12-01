package com.jarvis.assistant.data

import java.util.UUID

enum class AssistantState {
    IDLE,
    WAKE_LISTENING,
    LISTENING_COMMAND,
    THINKING,
    SPEAKING,
    ERROR
}

enum class MessageRole {
    USER,
    ASSISTANT,
    ERROR
}

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: MessageRole,
    val text: String,
    val toolBadges: List<String> = emptyList(),
    val timestampMillis: Long = System.currentTimeMillis()
)

data class JarvisSettings(
    val apiKey: String = "",
    val hasUserConfiguredKey: Boolean = false,
    val model: String = DEFAULT_MODEL,
    val wakeWordEnabled: Boolean = false,
    val wakePhrases: List<String> = listOf("hey jarvis", "jarvis", "ok jarvis"),
    val wakePhraseRaw: String = "hey jarvis, jarvis, ok jarvis",
    val ttsEnabled: Boolean = true,
    val ttsSpeechRate: Float = 1.05f,
    val ttsPitch: Float = 0.95f,
    val systemPersona: String = ""
) {
    companion object {
        const val DEFAULT_MODEL = "gemini-2.5-flash"
        val SUPPORTED_MODELS = listOf(
            "gemini-2.5-flash",
            "gemini-2.5-pro",
            "gemini-2.0-flash"
        )
    }
}
