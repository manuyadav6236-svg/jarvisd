package com.jarvis.assistant.ai

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class GeminiSerializationTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
    }

    @Test
    fun parseFunctionCallResponse_preservesCallAndThoughtSignature() {
        val raw = """
            {
              "candidates": [
                {
                  "content": {
                    "role": "model",
                    "parts": [
                      {
                        "functionCall": {
                          "name": "control_device",
                          "args": {
                            "action": "flashlight_on"
                          }
                        },
                        "thoughtSignature": "sig-123"
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val parsed = json.decodeFromString<GeminiResponse>(raw)
        val part = parsed.candidates.first().content?.parts?.first()
        assertNotNull(part?.functionCall)
        assertEquals("control_device", part?.functionCall?.name)
        assertEquals("sig-123", part?.thoughtSignature)

        val reEncoded = json.encodeToString(part)
        assert(reEncoded.contains("thoughtSignature"))
    }
}
