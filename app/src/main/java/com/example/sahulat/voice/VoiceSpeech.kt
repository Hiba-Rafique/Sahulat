package com.example.sahulat.voice

import android.content.Context
import android.media.AudioAttributes
import android.os.Handler
import android.os.Looper
import android.os.Bundle
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.io.File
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
        val language: VoiceLanguage,
        val conversation: Boolean = false,
        val automaticKey: Any? = null,
        val waitForSpeech: Boolean = false,
        val valid: () -> Boolean = { true },
        val onQueued: () -> Unit = {},
    )

    private val handler = Handler(Looper.getMainLooper())
    private val _availability = MutableStateFlow(SpeechAvailability.CHECKING)
    val availability = _availability.asStateFlow()
    private var engine: TextToSpeech? = null
    private var engineReady = false
    var responseLanguage = preferences.language
    private val initializedAt = SystemClock.elapsedRealtime()
    private var voices = emptyMap<VoiceLanguage, Voice>()
    private var configuredVoice: String? = null
    private var configuredRate: Float? = null
    private var warmedVoice: String? = null
    private var warmupRequested = false
    private data class Warmup(val id: String, val voice: String, val file: File, val started: Long)
    private var warmup: Warmup? = null
    private var pending: Pair<Message, VoiceLanguage>? = null
    private var last: Message? = null
    private var lastAutomaticKey: Any? = null
    private var scheduledKey: Any? = null
    private var scheduledMessage: Message? = null
    private val playScheduled = Runnable { playAutomatic() }

    private fun playAutomatic() {
        val message = scheduledMessage
        if (message?.waitForSpeech == true && message.valid() && queuedSpeech != null) {
            handler.postDelayed(playScheduled, 180L)
            return
        }
        cancelAutomatic()
        if (message != null && !conversationPlaying && preferences.automatic) speak(message)
    }
    private var nextId = 0
    private var queuedSpeech: Pair<String, Long>? = null
    val hasPendingAudio get() = queuedSpeech != null || pending != null || engine?.isSpeaking == true
    private var conversationId: String? = null
    private var playingStep: Any? = null
    val conversationPlaying get() = conversationId != null || pending?.first?.conversation == true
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
        debugLog("TTS engine ready=$engineReady init_ms=${SystemClock.elapsedRealtime() - initializedAt}")
        if (engineReady) {
            tts.setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onBeginSynthesis(id: String, rate: Int, format: Int, channels: Int) {
                    val started = SystemClock.elapsedRealtime()
                    handler.post {
                        val queued = queuedSpeech?.takeIf { it.first == id } ?: return@post
                        debugLog("TTS synthesis $id latency_ms=${(started - queued.second).coerceAtLeast(0)}")
                    }
                }
                override fun onStart(utteranceId: String) {
                    val started = SystemClock.elapsedRealtime()
                    handler.post {
                        val queued = queuedSpeech?.takeIf { it.first == utteranceId } ?: return@post
                        debugLog("TTS started $utteranceId latency_ms=${(started - queued.second).coerceAtLeast(0)}")
                    }
                }
                override fun onAudioAvailable(utteranceId: String, audio: ByteArray) {
                    if (utteranceId.startsWith("warmup ")) return
                    val produced = SystemClock.elapsedRealtime()
                    if (reportedAudio != utteranceId && audio.any { it != 0.toByte() }) handler.post {
                        if (queuedSpeech?.first == utteranceId && reportedAudio != utteranceId) {
                            reportedAudio = utteranceId
                            val queued = checkNotNull(queuedSpeech)
                            debugLog("TTS audio $utteranceId latency_ms=${(produced - queued.second).coerceAtLeast(0)}")
                        }
                    }
                }
                override fun onDone(utteranceId: String) = finished(utteranceId, "completed")
                @Deprecated("Android speech callback")
                override fun onError(utteranceId: String) = finished(utteranceId, "failed")
                override fun onStop(utteranceId: String, interrupted: Boolean) = finished(utteranceId, "stopped")

                private fun finished(id: String, result: String) {
                    handler.post {
                        if (id.startsWith("warmup ")) {
                            val warming = warmup?.takeIf { it.id == id } ?: return@post
                            warmup = null
                            warming.file.delete()
                            if (result == "completed") warmedVoice = warming.voice
                            debugLog("TTS warmup $result latency_ms=${SystemClock.elapsedRealtime() - warming.started}")
                            return@post
                        }
                        if (conversationId == id) conversationId = null
                        if (queuedSpeech?.first == id) {
                            if (result == "completed") warmedVoice = configuredVoice
                            queuedSpeech = null
                            playingStep = null
                        }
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
        if (next != null) speakLocal(next.first, next.second)
        else if (warmupRequested) prepareVoice()
    }

    val enginePackage: String? get() = engine?.defaultEngine
    @Volatile private var reportedAudio: String? = null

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

    fun prepareVoice() {
        if (closed || !preferences.enabled || paused || queuedSpeech != null || warmup != null) return
        if (_availability.value == SpeechAvailability.CHECKING) {
            warmupRequested = true
            return
        }
        val tts = engine ?: return
        val language = responseLanguage
        val voice = voices[language] ?: return
        if (warmedVoice == voice.name || !configure(tts, voice)) return
        val file = runCatching { File.createTempFile("tts-warmup-", ".wav", base.cacheDir) }.getOrNull() ?: return
        val id = "warmup ${language.tag} #${++nextId}"
        warmup = Warmup(id, voice.name, file, SystemClock.elapsedRealtime())
        val sample = if (language == VoiceLanguage.URDU) "تیار۔" else "Ready."
        if (tts.synthesizeToFile(sample, Bundle(), file, id) != TextToSpeech.SUCCESS) clearWarmup()
    }

    private fun configure(tts: TextToSpeech, voice: Voice): Boolean {
        val start = SystemClock.elapsedRealtime()
        val changed = configuredVoice != voice.name
        if (changed) {
            if (tts.setVoice(voice) != TextToSpeech.SUCCESS) return false
            configuredVoice = voice.name
            warmedVoice = null
        }
        val speed = preferences.speed
        val rateChanged = configuredRate != speed
        if (rateChanged && tts.setSpeechRate(speed) == TextToSpeech.SUCCESS) configuredRate = speed
        if (changed || rateChanged) {
            debugLog("TTS configured voice_change=$changed rate_change=$rateChanged configure_ms=${SystemClock.elapsedRealtime() - start}")
        }
        return true
    }

    private fun clearWarmup() {
        warmup?.file?.delete()
        warmup = null
        warmupRequested = false
    }

    fun automatic(
        key: Any?, onQueued: () -> Unit = {}, waitForSpeech: Boolean = false,
        valid: () -> Boolean = { true }, render: (Context) -> String,
    ) {
        if (!waitForSpeech && playingStep != null && playingStep != key) stop()
        if (key == null || key == lastAutomaticKey || !preferences.enabled || !preferences.automatic || paused ||
            conversationPlaying && !waitForSpeech) {
            cancelAutomatic()
            return
        }
        val language = responseLanguage
        val displayed = render(language.context(base))
        val message = Message(false, { displayed }, language, automaticKey = key, waitForSpeech = waitForSpeech, valid = valid) {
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
        speak(Message(false, render, responseLanguage, automaticKey = automaticKey) {
            if (automaticKey != null) lastAutomaticKey = automaticKey
        })
    }

    fun preview(render: (Context) -> String) = speak(Message(true, render, preferences.language))

    fun sayConversation(text: String, language: VoiceLanguage = responseLanguage) {
        paused = false
        stop()
        speak(Message(false, { text }, language, conversation = true))
    }

    fun replay(fallback: (Context) -> String) {
        paused = false
        speak(last ?: Message(false, fallback, responseLanguage))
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
        queuedSpeech = null
        playingStep = null
        engine?.stop()
        clearWarmup()
    }

    fun clear() {
        stop()
        invalidateReplay()
        lastAutomaticKey = null
    }

    fun invalidateReplay() {
        cancelAutomatic()
        if (!conversationPlaying) stop()
        last = null
    }

    fun cancelAutomatic() {
        handler.removeCallbacks(playScheduled)
        scheduledKey = null
        scheduledMessage = null
    }

    fun stopAutomatic(key: Any) {
        if (playingStep == key) stop()
    }

    fun close() {
        closed = true
        clear()
        engine?.shutdown()
        engine = null
    }

    private fun speak(message: Message) {
        if (closed || !message.valid() || (!message.sample && (!preferences.enabled || paused))) return
        val displayed = message.render(message.language.context(base))
        speakLocal(message.copy(render = { displayed }), message.language)
    }

    private fun speakLocal(message: Message, playbackLanguage: VoiceLanguage) {
        if (!message.valid()) return
        if (_availability.value == SpeechAvailability.CHECKING) {
            pending = message to playbackLanguage
            return
        }
        val language = playbackLanguage
        val voice = voices[language] ?: return
        val tts = engine ?: return
        if (!configure(tts, voice)) return
        val displayed = message.render(language.context(base))
        val text = (if (language == VoiceLanguage.URDU) prepareUrduSpeech(displayed) else displayed)
            .take(TextToSpeech.getMaxSpeechInputLength())
        if (text.isBlank()) return
        val kind = when {
            message.sample -> "preview"
            message.conversation -> "answer"
            else -> "guidance"
        }
        val id = "$kind ${language.tag} #${++nextId}"
        queuedSpeech = id to SystemClock.elapsedRealtime()
        if (message.sample) debugLog("TTS preview voice ${voice.locale.toLanguageTag()}")
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS) {
            clearWarmup()
            playingStep = message.automaticKey
            conversationId = id.takeIf { message.conversation }
            if (!message.sample && !message.waitForSpeech) last = message.copy(onQueued = {})
            message.onQueued()
        } else {
            queuedSpeech = null
            debugLog("TTS rejected $id")
        }
    }
}
