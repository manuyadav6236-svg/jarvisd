# J.A.R.V.I.S. Android Voice Assistant

A Kotlin + XML Views Android voice-activated assistant powered by the **Google Gemini API** (with native function calling), Android **SpeechRecognizer** (real-time partial transcripts + persistent `"Hey Jarvis"` foreground wake-word service), and **TextToSpeech** vocal responses.

## Key Features

- **Real-Time Speech Recognition**:
  - Live partial transcripts and audio RMS-reactive custom `VoiceOrbView`.
  - **Persistent Foreground Wake-Word Service** (`JarvisForegroundService`, `foregroundServiceType="microphone"`): listens continuously for `"Hey Jarvis"` (customizable aliases), supports single-breath commands like *"Hey Jarvis, turn on the flashlight"*, and includes persistent notification controls (**Talk Now**, **Pause/Resume**, **Stop**).
  - Automatic microphone pause while Jarvis speaks to prevent self-triggering.
- **Google Gemini Integration (`ai/GeminiClient.kt`)**:
  - Direct Gemini `v1beta/models/{model}:generateContent` REST client using OkHttp + `kotlinx.serialization`.
  - Multi-turn conversational memory and up to 5 autonomous tool-calling rounds per turn.
  - Supports `gemini-2.5-flash`, `gemini-2.5-pro`, `gemini-2.0-flash`, or custom model names.
- **Text-to-Speech (`voice/VoiceSpeaker.kt`)**:
  - Speaks replies naturally (strips markdown formatting) with configurable speech rate, pitch, and voice test in Settings.
- **Device Controls (`tools/DeviceControlManager.kt`)**:
  - Flashlight on/off/toggle (`CameraManager`).
  - Media volume percentage, volume up/down, mute/unmute (`AudioManager`).
  - Battery percentage, charging state, and temperature (`BatteryManager`).
  - Open Wi-Fi panel, Bluetooth, Sound, Display, or main Settings.
  - Launch installed apps by name.
  - Set Clock alarms and countdown timers (`AlarmClock`).
- **Reminders (`tools/ReminderManager.kt`, `ReminderReceiver.kt`, `BootReceiver.kt`)**:
  - Schedule local reminders by relative minutes (`"in 15 minutes"`) or 24h clock time (`"at 17:30"`).
  - List or cancel active reminders.
  - Reschedules pending reminders automatically after device reboot.
- **Web Search (`tools/WebSearchManager.kt`)**:
  - Queries DuckDuckGo Instant Answer + Wikipedia snippets so Gemini can answer vocally.
  - Can also open Google / system web search in the browser on request.

## Setup

1. Open the `jarvis-android` folder in **Android Studio** (AGP 8.7.3, Kotlin 2.0.21, `compileSdk = 35`, `minSdk = 26`).
2. *(Optional)* Copy `local.properties.example` to `local.properties` and set:
   ```properties
   GEMINI_API_KEY=your_google_ai_studio_api_key
   ```
3. Build and run on a physical Android device (recommended for microphone, SpeechRecognizer, TTS, and camera flash).
4. Tap the **Settings** gear icon in the app to enter/override your Gemini API key (stored with `EncryptedSharedPreferences`), test the connection, and customize voice or wake-word settings.

## Notes on Android Wake-Word & Permissions

- **Microphone & Notifications**: Required at runtime for voice capture, foreground service notification, and reminder delivery (`RECORD_AUDIO`, `POST_NOTIFICATIONS` on Android 13+).
- **SpeechRecognizer Service**: Android's built-in `SpeechRecognizer` relies on the system speech recognition provider (e.g., Google app / Speech Recognition & Synthesis from Google). Because `SpeechRecognizer` restarts sessions periodically in passive wake-word mode, battery usage is higher when wake-word listening is active; use the notification **Pause** or **Stop** actions or the top-bar chip whenever you want to turn it off.
