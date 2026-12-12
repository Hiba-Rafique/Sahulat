package com.example.sahulat.voice

import android.content.Context
import android.media.AudioAttributes
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class SpeechAvailability { CHECKING, ENGLISH_AND_URDU, ENGLISH_ONLY, URDU_ONLY, UNAVAILABLE }

internal class VoiceSpeech(
    private val base: Context,
    private val preferences: VoicePreferences,
    private val debugLog: (String) -> Unit,
) {
    private data class Message(
        val sample: Boolean,
        val render: (Context) -> String,
        val conversation: Boolean = false,
        val onQueued: () -> Unit = {},
    )

    private val handler = Handler(Looper.getMainLooper())
    private val _availability = MutableStateFlow(SpeechAvailability.CHECKING)
    val availability = _availability.asStateFlow()
    private var engine: TextToSpeech? = null
    private var engineReady = false
    private var voices = emptyMap<VoiceLanguage, Voice>()
    private var pending: Message? = null
    private var last: Message? = null
    private var lastAutomaticKey: Any? = null
    private var scheduledKey: Any? = null
    private var scheduledMessage: Message? = null
    private val playScheduled = Runnable {
        val message = scheduledMessage
        cancelAutomatic()
        if (message != null && preferences.automatic) speak(message)
    }
    private var nextId = 0
    private var conversationId: String? = null
    val conversationPlaying get() = conversationId != null || pending?.conversation == true
    var paused = false
        private set
    private var closed = false

    init {
        engine = TextToSpeech(base.applicationContext) { status -> handler.post { initialize(status) } }
    }

    private fun initialize(status: Int) {
        val tts = engine ?: return
        if (closed) return
        engineReady = status == TextToSpeech.SUCCESS
        if (engineReady) {
            tts.setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String) = Unit
                override fun onDone(utteranceId: String) = finished(utteranceId, "completed")
                @Deprecated("Android speech callback")
                override fun onError(utteranceId: String) = finished(utteranceId, "failed")
                override fun onStop(utteranceId: String, interrupted: Boolean) = finished(utteranceId, "stopped")

                private fun finished(id: String, result: String) {
                    handler.post {
                        if (conversationId == id) conversationId = null
                        debugLog("TTS $result $id")
                    }
                }
            })
            refreshVoices()
        } else {
            _availability.value = SpeechAvailability.UNAVAILABLE
            debugLog("TTS initialization failed ($status)")
        }
        val next = pending
        pending = null
        if (next != null) speak(next)
    }

    val enginePackage: String? get() = engine?.defaultEngine

    fun refreshVoices() {
        val tts = engine?.takeIf { engineReady } ?: return
        val installed = tts.voices.orEmpty().filter {
            !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
        }
        voices = VoiceLanguage.entries.mapNotNull { language ->
            val match = installed.filter { it.locale.language == language.locale.language }
                .maxWithOrNull(compareBy<Voice> { it.locale.country == language.locale.country }.thenBy { it.quality })
            match?.let { language to it }
        }.toMap()
        val english = VoiceLanguage.ENGLISH in voices
        val urdu = VoiceLanguage.URDU in voices
        val updated = when {
            english && urdu -> SpeechAvailability.ENGLISH_AND_URDU
            english -> SpeechAvailability.ENGLISH_ONLY
            urdu -> SpeechAvailability.URDU_ONLY
            else -> SpeechAvailability.UNAVAILABLE
        }
        if (_availability.value != updated) {
            val urduPlatform = tts.isLanguageAvailable(VoiceLanguage.URDU.locale)
            debugLog("TTS capability localEnglish=$english localUrdu=$urdu urduPlatform=$urduPlatform")
            _availability.value = updated
        }
    }

    fun automatic(key: Any?, onQueued: () -> Unit = {}, render: (Context) -> String) {
        if (key == null || key == lastAutomaticKey || !preferences.enabled || !preferences.automatic || paused ||
            conversationPlaying) {
            cancelAutomatic()
            return
        }
        val message = Message(false, render) {
            lastAutomaticKey = key
            onQueued()
        }
        if (key != scheduledKey) {
            cancelAutomatic()
            scheduledKey = key
            handler.postDelayed(playScheduled, 450L)
        }
        scheduledMessage = message
    }

    fun say(automaticKey: Any? = null, resume: Boolean = false, render: (Context) -> String) {
        if (resume) paused = false
        cancelAutomatic()
        speak(Message(false, render) {
            if (automaticKey != null) lastAutomaticKey = automaticKey
        })
    }

    fun preview(render: (Context) -> String) = speak(Message(true, render))

    fun sayConversation(text: String) {
        paused = false
        cancelAutomatic()
        speak(Message(false, { text }, conversation = true))
    }

    fun replay(fallback: (Context) -> String) {
        paused = false
        speak(last ?: Message(false, fallback))
    }

    fun pauseOrReplay(fallback: (Context) -> String) {
        if (paused) replay(fallback) else {
            paused = true
            stop()
        }
    }

    fun stop() {
        cancelAutomatic()
        pending = null
        conversationId = null
        engine?.stop()
    }

    fun clear() {
        stop()
        invalidateReplay()
        lastAutomaticKey = null
    }

    fun invalidateReplay() {
        cancelAutomatic()
        pending = null
        last = null
    }

    fun cancelAutomatic() {
        handler.removeCallbacks(playScheduled)
        scheduledKey = null
        scheduledMessage = null
    }

    fun close() {
        closed = true
        clear()
        engine?.shutdown()
        engine = null
    }

    private fun speak(message: Message) {
        if (closed || (!message.sample && (!preferences.enabled || paused))) return
        if (_availability.value == SpeechAvailability.CHECKING) {
            pending = message
            return
        }
        val requested = preferences.language
        val language = if (requested in voices || message.conversation) requested else VoiceLanguage.ENGLISH
        val voice = voices[language] ?: return
        val tts = engine ?: return
        if (tts.setVoice(voice) != TextToSpeech.SUCCESS) return
        tts.setSpeechRate(preferences.speed)
        // Format the entire message in the voice's language, including any English fallback.
        val text = message.render(language.context(base)).take(TextToSpeech.getMaxSpeechInputLength())
        if (text.isBlank()) return
        val kind = when {
            message.sample -> "preview"
            message.conversation -> "answer"
            else -> "guidance"
        }
        val id = "$kind ${language.tag} #${++nextId}"
        if (message.sample) debugLog("TTS preview voice ${voice.locale.toLanguageTag()}")
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS) {
            conversationId = id.takeIf { message.conversation }
            if (!message.sample) last = message.copy(onQueued = {})
            message.onQueued()
        } else {
            debugLog("TTS rejected $id")
        }
    }
}
