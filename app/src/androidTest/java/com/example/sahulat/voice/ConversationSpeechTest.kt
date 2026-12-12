package com.example.sahulat.voice

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ConversationSpeechTest {
    @Test fun installedVoicesCompleteAConversationUtterance() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        val settingsName = "conversation_speech_instrumentation"
        val preferences = VoicePreferences(object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String, mode: Int) =
                target.getSharedPreferences(settingsName, mode)
        })
        val events = LinkedBlockingQueue<String>()
        lateinit var speech: VoiceSpeech
        instrumentation.runOnMainSync {
            preferences.enabled = true
            speech = VoiceSpeech(target, preferences) { events.offer(it) }
        }
        try {
            val capability = events.poll(12, TimeUnit.SECONDS).orEmpty()
            assertTrue("Speech capability: $capability", capability.contains("localEnglish=true") ||
                capability.contains("localUrdu=true"))
            val samples = mapOf(
                VoiceLanguage.ENGLISH to "A driver can decline a lower offer.",
                VoiceLanguage.URDU to "ڈرائیور کم کرایے کی پیش کش رد کر سکتا ہے۔",
            )
            for ((language, text) in samples) {
                val capabilityKey = if (language == VoiceLanguage.ENGLISH) "localEnglish" else "localUrdu"
                if ("$capabilityKey=true" !in capability) continue
                instrumentation.runOnMainSync {
                    preferences.language = language
                    speech.sayConversation(text)
                }
                val completion = events.poll(12, TimeUnit.SECONDS).orEmpty()
                assertTrue(completion, completion.startsWith("TTS completed answer ${language.tag}"))
                android.util.Log.i("Sahulat", "Test conversation speech completed ${language.tag}")
            }
        } finally {
            instrumentation.runOnMainSync {
                speech.close()
                target.deleteSharedPreferences(settingsName)
            }
        }
    }
}
