package com.jarvis.assistant.assistant

import android.content.Context
import com.jarvis.assistant.ai.GeminiClient
import com.jarvis.assistant.data.AssistantState
import com.jarvis.assistant.data.ChatMessage
import com.jarvis.assistant.data.JarvisSettings
import com.jarvis.assistant.data.MessageRole
import com.jarvis.assistant.data.SettingsRepository
import com.jarvis.assistant.tools.DeviceControlManager
import com.jarvis.assistant.tools.ReminderManager
import com.jarvis.assistant.tools.ToolExecutor
import com.jarvis.assistant.tools.WebSearchManager
import com.jarvis.assistant.voice.AudioCuePlayer
import com.jarvis.assistant.voice.SpeechRecognizerManager
import com.jarvis.assistant.voice.VoiceSpeaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class JarvisCoordinator(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val settingsRepository = SettingsRepository(appContext)
    val deviceControlManager = DeviceControlManager(appContext)
    val reminderManager = ReminderManager(appContext)
    val webSearchManager = WebSearchManager(appContext)
    val toolExecutor = ToolExecutor(deviceControlManager, reminderManager, webSearchManager)
    val geminiClient = GeminiClient(toolExecutor)
    val voiceSpeaker = VoiceSpeaker(appContext)
    private val cuePlayer = AudioCuePlayer()

    private val _settings = MutableStateFlow(JarvisSettings())
    val settings: StateFlow<JarvisSettings> = _settings.asStateFlow()

    private val _assistantState = MutableStateFlow(AssistantState.IDLE)
    val assistantState: StateFlow<AssistantState> = _assistantState.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _rmsDb = MutableStateFlow(0f)
    val rmsDb: StateFlow<Float> = _rmsDb.asStateFlow()

    private val _messages = MutableStateFlow<List<ChatMessage>>(
        listOf(
            ChatMessage(
                role = MessageRole.ASSISTANT,
                text = "Systems online. Tap the microphone or say \"Hey Jarvis\" to begin."
            )
        )
    )
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _isServiceRunning = MutableStateFlow(false)
    val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()

    private val _isWakePaused = MutableStateFlow(false)
    val isWakePaused: StateFlow<Boolean> = _isWakePaused.asStateFlow()

    private var activeTurnJob: Job? = null

    private val speechCallback = object : SpeechRecognizerManager.Callback {
        override fun onModeChanged(mode: SpeechRecognizerManager.Mode) {
            if (activeTurnJob?.isActive == true) return
            _assistantState.value = when (mode) {
                SpeechRecognizerManager.Mode.OFF -> AssistantState.IDLE
                SpeechRecognizerManager.Mode.WAKE_WORD_PASSIVE -> AssistantState.WAKE_LISTENING
                SpeechRecognizerManager.Mode.COMMAND_ACTIVE -> AssistantState.LISTENING_COMMAND
            }
        }

        override fun onPartialTranscript(text: String) {
            _partialTranscript.value = text
        }

        override fun onRmsChanged(db: Float) {
            _rmsDb.value = db
        }

        override fun onWakePhraseDetected(trailingCommand: String?) {
            cuePlayer.playWakeChime()
            if (!trailingCommand.isNullOrBlank()) {
                _partialTranscript.value = trailingCommand
                processUserPrompt(trailingCommand)
            } else {
                _partialTranscript.value = ""
                speechRecognizer.startCommandCapture()
            }
        }

        override fun onCommandCaptured(text: String) {
            _partialTranscript.value = ""
            processUserPrompt(text)
        }

        override fun onRecognizerError(message: String, fatal: Boolean) {
            _partialTranscript.value = ""
            if (fatal) {
                _assistantState.value = AssistantState.ERROR
                appendMessage(MessageRole.ERROR, message)
            } else {
                resumeIdleOrWakeState()
            }
        }
    }

    val speechRecognizer = SpeechRecognizerManager(appContext, speechCallback)

    init {
        scope.launch {
            settingsRepository.settingsFlow.collect { updated ->
                _settings.value = updated
                voiceSpeaker.updateVoiceParams(updated.ttsSpeechRate, updated.ttsPitch)
                speechRecognizer.setWakePhrases(updated.wakePhrases)
            }
        }
    }

    fun setServiceRunning(running: Boolean) {
        _isServiceRunning.value = running
        if (!running) {
            _isWakePaused.value = false
            if (activeTurnJob?.isActive != true && _assistantState.value == AssistantState.WAKE_LISTENING) {
                speechRecognizer.stopAll()
            }
        }
    }

    fun startWakeWordLoop() {
        _isWakePaused.value = false
        if (activeTurnJob?.isActive == true) return
        speechRecognizer.startWakeWordLoop()
    }

    fun toggleWakeWordPause() {
        val nextPaused = !_isWakePaused.value
        _isWakePaused.value = nextPaused
        if (nextPaused) {
            speechRecognizer.stopAll()
            if (activeTurnJob?.isActive != true) {
                _assistantState.value = AssistantState.IDLE
            }
        } else {
            startWakeWordLoop()
        }
    }

    fun triggerManualListen() {
        if (_assistantState.value == AssistantState.LISTENING_COMMAND) {
            stopManualListen()
            return
        }
        activeTurnJob?.cancel()
        voiceSpeaker.stop()
        _partialTranscript.value = ""
        cuePlayer.playWakeChime()
        speechRecognizer.startCommandCapture()
    }

    fun stopManualListen() {
        cuePlayer.playStopChime()
        _partialTranscript.value = ""
        speechRecognizer.stopAll()
        resumeIdleOrWakeState()
    }

    fun submitTextQuery(rawText: String) {
        val query = rawText.trim()
        if (query.isEmpty()) return
        processUserPrompt(query)
    }

    fun clearConversation() {
        activeTurnJob?.cancel()
        voiceSpeaker.stop()
        geminiClient.clearHistory()
        _messages.value = listOf(
            ChatMessage(
                role = MessageRole.ASSISTANT,
                text = "Conversation cleared. Ready whenever you are."
            )
        )
        resumeIdleOrWakeState()
    }

    fun testVoiceOutput(rate: Float, pitch: Float) {
        scope.launch {
            speechRecognizer.pauseForTts()
            voiceSpeaker.updateVoiceParams(rate, pitch)
            voiceSpeaker.speakAndAwait("Jarvis voice synthesis online and calibrated.")
            resumeAfterTts()
        }
    }

    private fun processUserPrompt(prompt: String) {
        activeTurnJob?.cancel()
        activeTurnJob = scope.launch {
            voiceSpeaker.stop()
            speechRecognizer.pauseForTts()
            _partialTranscript.value = ""
            _rmsDb.value = 0f

            appendMessage(MessageRole.USER, prompt)
            _assistantState.value = AssistantState.THINKING

            val cfg = _settings.value
            val result = geminiClient.sendMessage(
                userText = prompt,
                apiKey = cfg.apiKey,
                model = cfg.model,
                systemPersona = cfg.systemPersona
            )

            result.fold(
                onSuccess = { reply ->
                    appendMessage(
                        role = MessageRole.ASSISTANT,
                        text = reply.text,
                        toolBadges = reply.toolBadges
                    )
                    if (cfg.ttsEnabled) {
                        _assistantState.value = AssistantState.SPEAKING
                        voiceSpeaker.speakAndAwait(reply.text)
                    }
                },
                onFailure = { err ->
                    val errText = err.message ?: "Unable to reach Gemini API."
                    appendMessage(MessageRole.ERROR, errText)
                    if (cfg.ttsEnabled) {
                        _assistantState.value = AssistantState.SPEAKING
                        voiceSpeaker.speakAndAwait(errText)
                    }
                }
            )

            resumeAfterTts()
        }
    }

    private fun resumeAfterTts() {
        val shouldWake = _isServiceRunning.value && !_isWakePaused.value
        speechRecognizer.resumeAfterTts(resumeWakeWord = shouldWake)
        _assistantState.value = if (shouldWake) AssistantState.WAKE_LISTENING else AssistantState.IDLE
    }

    private fun resumeIdleOrWakeState() {
        val shouldWake = _isServiceRunning.value && !_isWakePaused.value
        if (shouldWake) {
            speechRecognizer.startWakeWordLoop()
            _assistantState.value = AssistantState.WAKE_LISTENING
        } else {
            _assistantState.value = AssistantState.IDLE
        }
    }

    private fun appendMessage(
        role: MessageRole,
        text: String,
        toolBadges: List<String> = emptyList()
    ) {
        _messages.value = _messages.value + ChatMessage(
            role = role,
            text = text,
            toolBadges = toolBadges
        )
    }
}
