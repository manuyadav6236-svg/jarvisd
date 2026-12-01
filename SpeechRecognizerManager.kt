package com.jarvis.assistant.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale

class SpeechRecognizerManager(
    private val context: Context,
    private val listener: Callback
) {

    enum class Mode {
        OFF,
        WAKE_WORD_PASSIVE,
        COMMAND_ACTIVE
    }

    interface Callback {
        fun onModeChanged(mode: Mode)
        fun onPartialTranscript(text: String)
        fun onRmsChanged(db: Float)
        fun onWakePhraseDetected(trailingCommand: String?)
        fun onCommandCaptured(text: String)
        fun onRecognizerError(message: String, fatal: Boolean)
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var recognizer: SpeechRecognizer? = null
    private var currentMode: Mode = Mode.OFF
    private var wakePhrases: List<String> = listOf("hey jarvis", "jarvis")
    private var pausedForSpeech: Boolean = false
    private var pendingRestartRunnable: Runnable? = null

    fun setWakePhrases(phrases: List<String>) {
        wakePhrases = phrases.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            .ifEmpty { listOf("hey jarvis") }
    }

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(appContext)

    fun startWakeWordLoop() {
        mainHandler.post {
            if (!isAvailable()) {
                listener.onRecognizerError(
                    "Speech recognition service is unavailable on this device.",
                    fatal = true
                )
                return@post
            }
            pausedForSpeech = false
            currentMode = Mode.WAKE_WORD_PASSIVE
            listener.onModeChanged(currentMode)
            beginSession()
        }
    }

    fun startCommandCapture() {
        mainHandler.post {
            if (!isAvailable()) {
                listener.onRecognizerError(
                    "Speech recognition service is unavailable on this device.",
                    fatal = true
                )
                return@post
            }
            cancelPendingRestart()
            pausedForSpeech = false
            currentMode = Mode.COMMAND_ACTIVE
            listener.onModeChanged(currentMode)
            destroyRecognizer()
            beginSession()
        }
    }

    fun pauseForTts() {
        mainHandler.post {
            pausedForSpeech = true
            cancelPendingRestart()
            destroyRecognizer()
        }
    }

    fun resumeAfterTts(resumeWakeWord: Boolean) {
        mainHandler.post {
            pausedForSpeech = false
            if (resumeWakeWord) {
                currentMode = Mode.WAKE_WORD_PASSIVE
                listener.onModeChanged(currentMode)
                scheduleRestart(250L)
            } else if (currentMode != Mode.COMMAND_ACTIVE) {
                currentMode = Mode.OFF
                listener.onModeChanged(currentMode)
            }
        }
    }

    fun stopAll() {
        mainHandler.post {
            pausedForSpeech = false
            currentMode = Mode.OFF
            cancelPendingRestart()
            destroyRecognizer()
            listener.onModeChanged(currentMode)
            listener.onRmsChanged(0f)
        }
    }

    private fun beginSession() {
        if (currentMode == Mode.OFF || pausedForSpeech) return
        cancelPendingRestart()

        val instance = recognizer ?: SpeechRecognizer.createSpeechRecognizer(appContext).also {
            it.setRecognitionListener(SessionListener())
            recognizer = it
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            if (currentMode == Mode.WAKE_WORD_PASSIVE) {
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
            } else {
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
            }
        }

        runCatching {
            instance.startListening(intent)
        }.onFailure { err ->
            destroyRecognizer()
            if (currentMode == Mode.WAKE_WORD_PASSIVE) {
                scheduleRestart(1500L)
            } else {
                currentMode = Mode.OFF
                listener.onModeChanged(currentMode)
                listener.onRecognizerError("Failed to start microphone: ${err.message}", fatal = false)
            }
        }
    }

    private fun destroyRecognizer() {
        recognizer?.let {
            runCatching { it.cancel() }
            runCatching { it.destroy() }
        }
        recognizer = null
    }

    private fun scheduleRestart(delayMs: Long) {
        cancelPendingRestart()
        if (currentMode != Mode.WAKE_WORD_PASSIVE || pausedForSpeech) return
        val runnable = Runnable {
            if (currentMode == Mode.WAKE_WORD_PASSIVE && !pausedForSpeech) {
                beginSession()
            }
        }
        pendingRestartRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun cancelPendingRestart() {
        pendingRestartRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRestartRunnable = null
    }

    private fun extractWakeMatch(candidates: List<String>): Pair<Boolean, String?> {
        for (raw in candidates) {
            val lower = raw.lowercase(Locale.getDefault()).trim()
            for (phrase in wakePhrases) {
                val idx = lower.indexOf(phrase)
                if (idx >= 0) {
                    val afterStart = idx + phrase.length
                    val trailing = raw.substring(afterStart)
                        .trimStart(',', '.', ' ', ':', ';', '!')
                        .trim()
                    return true to trailing.ifBlank { null }
                }
            }
        }
        return false to null
    }

    private inner class SessionListener : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}

        override fun onRmsChanged(rmsdB: Float) {
            listener.onRmsChanged(rmsdB.coerceAtLeast(0f))
        }

        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {
            listener.onRmsChanged(0f)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val lines = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?: return
            val top = lines.firstOrNull()?.trim().orEmpty()
            if (top.isEmpty()) return

            if (currentMode == Mode.COMMAND_ACTIVE) {
                listener.onPartialTranscript(top)
            } else if (currentMode == Mode.WAKE_WORD_PASSIVE) {
                val (matched, trailing) = extractWakeMatch(lines)
                if (matched && !trailing.isNullOrBlank()) {
                    listener.onPartialTranscript(trailing)
                }
            }
        }

        override fun onResults(results: Bundle?) {
            val lines = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                .orEmpty()
                .filter { it.isNotBlank() }

            val top = lines.firstOrNull()?.trim().orEmpty()
            listener.onRmsChanged(0f)

            when (currentMode) {
                Mode.WAKE_WORD_PASSIVE -> {
                    val (matched, trailing) = extractWakeMatch(lines)
                    if (matched) {
                        listener.onWakePhraseDetected(trailing)
                    } else {
                        scheduleRestart(350L)
                    }
                }

                Mode.COMMAND_ACTIVE -> {
                    currentMode = Mode.OFF
                    listener.onModeChanged(currentMode)
                    if (top.isNotEmpty()) {
                        listener.onCommandCaptured(top)
                    } else {
                        listener.onRecognizerError("Didn't catch that. Please try again.", fatal = false)
                    }
                }

                Mode.OFF -> Unit
            }
        }

        override fun onError(error: Int) {
            listener.onRmsChanged(0f)
            if (pausedForSpeech || currentMode == Mode.OFF) return

            if (currentMode == Mode.WAKE_WORD_PASSIVE) {
                val backoffMs = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 400L
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 1000L
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                        currentMode = Mode.OFF
                        listener.onModeChanged(currentMode)
                        listener.onRecognizerError("Microphone permission denied.", fatal = true)
                        return
                    }
                    else -> 1800L
                }
                destroyRecognizer()
                scheduleRestart(backoffMs)
                return
            }

            // COMMAND_ACTIVE error handling
            currentMode = Mode.OFF
            listener.onModeChanged(currentMode)
            destroyRecognizer()
            val msg = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected."
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required."
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech recognition network error."
                else -> "Speech recognizer error ($error)."
            }
            listener.onRecognizerError(
                msg,
                fatal = error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS
            )
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }
}
