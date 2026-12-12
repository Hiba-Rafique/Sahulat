package com.example.sahulat.voice

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ConversationSpeechTest {
    @Test fun onlineAudioStartsReplaysAndFallsBackWhenUnavailable() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        val settingsName = "conversation_online_speech_instrumentation"
        val preferences = VoicePreferences(object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String, mode: Int) =
                target.getSharedPreferences(settingsName, mode)
        })
        val events = LinkedBlockingQueue<String>()
        val sample = File(target.cacheDir, "sahulat-aoede-test.wav").takeIf(File::isFile)?.readBytes() ?: sampleWave()
        lateinit var speech: VoiceSpeech
        instrumentation.runOnMainSync {
            preferences.enabled = true
            preferences.language = VoiceLanguage.URDU
            preferences.onlineUrdu = true
            speech = VoiceSpeech(target, preferences) { events.offer(it) }
        }
        fun expect(prefix: String) {
            val line = events.poll(15, TimeUnit.SECONDS).orEmpty()
            assertTrue(line, line.startsWith(prefix))
            if (line.startsWith("Aoede")) android.util.Log.i("Sahulat", line)
        }
        try {
            val capability = events.poll(12, TimeUnit.SECONDS).orEmpty()
            org.junit.Assume.assumeTrue(capability.contains("localUrdu=true"))
            val text = "یہ گاڑی چھ سو روپے کی ہے۔"
            instrumentation.runOnMainSync { speech.sayConversation(text) { sample } }
            expect("Aoede started")
            expect("Aoede completed")
            instrumentation.runOnMainSync { speech.sayConversation(text) }
            expect("Aoede started")
            expect("Aoede completed")
            instrumentation.runOnMainSync { speech.sayConversation("ڈرائیور منع کر سکتا ہے۔") { null } }
            expect("Aoede unavailable")
            expect("TTS started answer ur-PK")
            expect("TTS completed answer ur-PK")
        } finally {
            instrumentation.runOnMainSync {
                speech.close()
                target.deleteSharedPreferences(settingsName)
            }
        }
    }

    private fun sampleWave(): ByteArray {
        val rate = 24_000
        val audioBytes = rate
        return ByteBuffer.allocate(44 + audioBytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + audioBytes)
            put("WAVEfmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(rate)
            putInt(rate * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray())
            putInt(audioBytes)
        }.array()
    }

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
                VoiceLanguage.URDU to "یہ گاڑی PKR 600 کی ہے۔ اس میں AC ہے۔",
            )
            for ((language, text) in samples) {
                val capabilityKey = if (language == VoiceLanguage.ENGLISH) "localEnglish" else "localUrdu"
                if ("$capabilityKey=true" !in capability) continue
                instrumentation.runOnMainSync {
                    preferences.language = language
                    speech.sayConversation(text)
                }
                val started = events.poll(12, TimeUnit.SECONDS).orEmpty()
                assertTrue(started, started.startsWith("TTS started answer ${language.tag}"))
                val completion = events.poll(15, TimeUnit.SECONDS).orEmpty()
                assertTrue(completion, completion.startsWith("TTS completed answer ${language.tag}"))
                android.util.Log.i("Sahulat", "Test speech ${language.tag} latency_ms=${started.substringAfter("latency_ms=")}")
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
