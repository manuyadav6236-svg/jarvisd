package com.jarvis.assistant.voice

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper

class AudioCuePlayer {

    private val mainHandler = Handler(Looper.getMainLooper())

    fun playWakeChime() {
        emitTone(ToneGenerator.TONE_PROP_ACK, 120)
    }

    fun playStopChime() {
        emitTone(ToneGenerator.TONE_PROP_BEEP2, 90)
    }

    private fun emitTone(tone: Int, durationMs: Int) {
        runCatching {
            val generator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 60)
            generator.startTone(tone, durationMs)
            mainHandler.postDelayed(
                { runCatching { generator.release() } },
                (durationMs + 80).toLong()
            )
        }
    }
}
