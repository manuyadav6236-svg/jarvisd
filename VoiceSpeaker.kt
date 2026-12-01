package com.jarvis.assistant.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

class VoiceSpeaker(context: Context) {

    private var ttsEngine: TextToSpeech? = null
    private var ready = false

    private var rate = 1.05f
    private var pitch = 0.95f

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    @Volatile
    private var cancelled = false

    init {
        ttsEngine = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                ttsEngine?.language = Locale.getDefault()
                ttsEngine?.setSpeechRate(rate)
                ttsEngine?.setPitch(pitch)
            }
        }
    }

    fun updateVoiceParams(newRate: Float, newPitch: Float) {
        rate = newRate.coerceIn(0.6f, 1.8f)
        pitch = newPitch.coerceIn(0.6f, 1.5f)
        ttsEngine?.setSpeechRate(rate)
        ttsEngine?.setPitch(pitch)
    }

    suspend fun speakAndAwait(text: String) {
        val cleanText = normalizeText(text)
        val engine = ttsEngine
        if (!ready || engine == null || cleanText.isEmpty()) return

        cancelled = false
        engine.setSpeechRate(rate)
        engine.setPitch(pitch)

        val utteranceKey = "jarvis_${System.nanoTime()}"
        val outcome = engine.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, utteranceKey)
        if (outcome != TextToSpeech.SUCCESS) {
            _isSpeaking.value = false
            return
        }

        _isSpeaking.value = true
        // Allow engine brief warm-up to report isSpeaking = true
        var warmupMs = 0L
        while (!cancelled && !engine.isSpeaking && warmupMs < 600L) {
            delay(60L)
            warmupMs += 60L
        }

        val maxDurationMs = (cleanText.length * 120L).coerceIn(6_000L, 60_000L)
        var elapsedMs = 0L
        while (!cancelled && engine.isSpeaking && elapsedMs < maxDurationMs) {
            delay(90L)
            elapsedMs += 90L
        }
        _isSpeaking.value = false
    }

    fun stop() {
        cancelled = true
        runCatching { ttsEngine?.stop() }
        _isSpeaking.value = false
    }

    fun shutdown() {
        stop()
        runCatching { ttsEngine?.shutdown() }
        ttsEngine = null
        ready = false
    }

    private fun normalizeText(raw: String): String {
        return raw
            .replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1")
            .replace(Regex("[*_`~#>]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
