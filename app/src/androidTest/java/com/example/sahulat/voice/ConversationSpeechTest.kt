package com.example.sahulat.voice

import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.example.sahulat.assist.AssistDecision
import com.example.sahulat.assist.AssistIntent
import com.example.sahulat.assist.AssistMemory
import com.example.sahulat.assist.answer
import com.example.sahulat.guidance.AssistanceMode
import com.example.sahulat.guidance.Fare
import com.example.sahulat.guidance.FareKind
import com.example.sahulat.guidance.SemanticScreen
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationSpeechTest {
    @Test fun englishAnswerAndReplayProduceAudio() = speaks(VoiceLanguage.ENGLISH)
    @Test fun urduAnswerAndReplayProduceAudio() = speaks(VoiceLanguage.URDU)

    private fun speaks(language: VoiceLanguage) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        val fare = Fare(1250.toBigDecimal(), "PKR", FareKind.CURRENT)
        val response = answer(AssistDecision(AssistIntent.FARE),
            SemanticScreen(emptyMap(), currentFare = fare), AssistMemory(), AssistanceMode.ASSIST,
            next = { error("Fare answers should not navigate") },
            review = { error("Fare answers should not start a review") },
        ).text(language.context(target))
        if (InstrumentationRegistry.getArguments().getString("requireOffline") == "true") {
            assertTrue(target.getSystemService(ConnectivityManager::class.java).activeNetwork == null)
        }
        val name = "conversation_speech_instrumentation"
        val preferences = VoicePreferences(object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String, mode: Int) =
                target.getSharedPreferences("conversation_speech_instrumentation", mode)
        })
        val events = LinkedBlockingQueue<String>()
        fun awaitEvent(matches: (String) -> Boolean): String {
            val stop = android.os.SystemClock.elapsedRealtime() + 12_000
            while (android.os.SystemClock.elapsedRealtime() < stop) {
                val event = events.poll(500, TimeUnit.MILLISECONDS) ?: continue
                if (matches(event)) return event
            }
            return ""
        }
        lateinit var speech: VoiceSpeech
        instrumentation.runOnMainSync {
            preferences.enabled = true
            preferences.language = language
            speech = VoiceSpeech(target, preferences) {
                Log.i("Sahulat", "Voice probe $it")
                events.offer(it)
            }
        }
        try {
            val capability = awaitEvent { it.startsWith("TTS capability") }
            val key = if (language == VoiceLanguage.ENGLISH) "localEnglish" else "localUrdu"
            assertTrue(capability, "$key=true" in capability)
            if (InstrumentationRegistry.getArguments().getString("warmVoice") == "true") {
                instrumentation.runOnMainSync { speech.prepareVoice() }
                assertTrue("Voice warmup did not complete", awaitEvent { it.startsWith("TTS warmup completed") }.isNotEmpty())
            }
            repeat(2) { attempt ->
                instrumentation.runOnMainSync {
                    if (attempt == 0) speech.sayConversation(response)
                    else speech.replay { error("The replay should use the displayed answer") }
                }
                val observed = mutableListOf<String>()
                do {
                    val event = events.poll(12, TimeUnit.SECONDS) ?: break
                    observed += event
                } while (!event.startsWith("TTS completed") && !event.startsWith("TTS failed") && observed.size < 12)
                assertTrue(observed.toString(), observed.any { it.startsWith("TTS audio answer ${language.tag}") })
                assertTrue(observed.toString(), observed.any { it.startsWith("TTS completed answer ${language.tag}") })
                Log.i("Sahulat", "Voice test ${language.tag} replay=${attempt != 0} " +
                    observed.first { it.startsWith("TTS started") }.substringAfter("latency_ms=") + "ms")
            }
        } finally {
            instrumentation.runOnMainSync {
                speech.close()
                target.deleteSharedPreferences(name)
            }
        }
    }
}
