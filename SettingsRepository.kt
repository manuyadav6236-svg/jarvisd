package com.jarvis.assistant.data

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.jarvis.assistant.BuildConfig
import com.jarvis.assistant.R
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

private val Context.jarvisDataStore: DataStore<Preferences> by preferencesDataStore(name = "jarvis_settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val MODEL = stringPreferencesKey("gemini_model")
        val WAKE_WORD_ENABLED = booleanPreferencesKey("wake_word_enabled")
        val WAKE_PHRASE = stringPreferencesKey("wake_phrase")
        val TTS_ENABLED = booleanPreferencesKey("tts_enabled")
        val TTS_RATE = floatPreferencesKey("tts_rate")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val SYSTEM_PERSONA = stringPreferencesKey("system_persona")
    }

    private val securePrefs: SharedPreferences by lazy {
        try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                "jarvis_secure_prefs",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Exception) {
            // Fallback for devices/emulators where Android Keystore is unavailable
            context.getSharedPreferences("jarvis_secure_prefs_fallback", Context.MODE_PRIVATE)
        }
    }

    private val apiKeyFlow = MutableStateFlow(readStoredApiKey())

    val settingsFlow: Flow<JarvisSettings> = combine(
        context.jarvisDataStore.data,
        apiKeyFlow
    ) { prefs, userKey ->
        val defaultPersona = context.getString(R.string.default_system_persona)
        val rawWake = prefs[Keys.WAKE_PHRASE]?.takeIf { it.isNotBlank() }
            ?: "hey jarvis, jarvis, ok jarvis"
        val wakeList = rawWake.split(",")
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf("hey jarvis") }

        val effectiveKey = userKey.ifBlank { BuildConfig.DEFAULT_GEMINI_API_KEY }

        JarvisSettings(
            apiKey = effectiveKey.trim(),
            hasUserConfiguredKey = userKey.isNotBlank(),
            model = prefs[Keys.MODEL]?.takeIf { it.isNotBlank() } ?: JarvisSettings.DEFAULT_MODEL,
            wakeWordEnabled = prefs[Keys.WAKE_WORD_ENABLED] ?: false,
            wakePhrases = wakeList,
            wakePhraseRaw = rawWake,
            ttsEnabled = prefs[Keys.TTS_ENABLED] ?: true,
            ttsSpeechRate = prefs[Keys.TTS_RATE] ?: 1.05f,
            ttsPitch = prefs[Keys.TTS_PITCH] ?: 0.95f,
            systemPersona = prefs[Keys.SYSTEM_PERSONA]?.takeIf { it.isNotBlank() } ?: defaultPersona
        )
    }

    suspend fun getCurrentSettings(): JarvisSettings = settingsFlow.first()

    fun getUserEnteredApiKey(): String = readStoredApiKey()

    fun hasBuildConfigDefaultKey(): Boolean = BuildConfig.DEFAULT_GEMINI_API_KEY.isNotBlank()

    suspend fun saveSettings(
        apiKey: String,
        model: String,
        wakeWordEnabled: Boolean,
        wakePhraseRaw: String,
        ttsEnabled: Boolean,
        ttsSpeechRate: Float,
        ttsPitch: Float,
        systemPersona: String
    ) {
        val trimmedKey = apiKey.trim()
        securePrefs.edit().putString(PREF_GEMINI_API_KEY, trimmedKey).apply()
        apiKeyFlow.value = trimmedKey

        context.jarvisDataStore.edit { prefs ->
            prefs[Keys.MODEL] = model.trim().ifBlank { JarvisSettings.DEFAULT_MODEL }
            prefs[Keys.WAKE_WORD_ENABLED] = wakeWordEnabled
            prefs[Keys.WAKE_PHRASE] = wakePhraseRaw.trim().ifBlank { "hey jarvis, jarvis" }
            prefs[Keys.TTS_ENABLED] = ttsEnabled
            prefs[Keys.TTS_RATE] = ttsSpeechRate.coerceIn(0.6f, 1.8f)
            prefs[Keys.TTS_PITCH] = ttsPitch.coerceIn(0.6f, 1.5f)
            prefs[Keys.SYSTEM_PERSONA] = systemPersona.trim()
                .ifBlank { context.getString(R.string.default_system_persona) }
        }
    }

    suspend fun setWakeWordEnabled(enabled: Boolean) {
        context.jarvisDataStore.edit { prefs ->
            prefs[Keys.WAKE_WORD_ENABLED] = enabled
        }
    }

    private fun readStoredApiKey(): String {
        return securePrefs.getString(PREF_GEMINI_API_KEY, "") ?: ""
    }

    companion object {
        private const val PREF_GEMINI_API_KEY = "gemini_api_key"
    }
}
