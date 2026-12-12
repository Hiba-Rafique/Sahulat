package com.example.sahulat.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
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
    private var queuedSpeech: Pair<String, Long>? = null
    private var conversationId: String? = null
    private var cloudJob: Job? = null
    private var cloudPlayer: MediaPlayer? = null
    private var cachedSpeech: Pair<String, ByteArray>? = null
    val conversationPlaying get() = conversationId != null || pending?.conversation == true ||
        cloudJob != null || cloudPlayer != null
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
                override fun onStart(utteranceId: String) {
                    val started = SystemClock.elapsedRealtime()
                    handler.post {
                        val queued = queuedSpeech?.takeIf { it.first == utteranceId } ?: return@post
                        debugLog("TTS started $utteranceId latency_ms=${(started - queued.second).coerceAtLeast(0)}")
                    }
                }
                override fun onDone(utteranceId: String) = finished(utteranceId, "completed")
                @Deprecated("Android speech callback")
                override fun onError(utteranceId: String) = finished(utteranceId, "failed")
                override fun onStop(utteranceId: String, interrupted: Boolean) = finished(utteranceId, "stopped")

                private fun finished(id: String, result: String) {
                    handler.post {
                        if (conversationId == id) conversationId = null
                        if (queuedSpeech?.first == id) queuedSpeech = null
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

    fun sayConversation(text: String, download: (suspend () -> ByteArray?)? = null) {
        paused = false
        stop()
        val message = Message(false, { text }, conversation = true)
        if (!preferences.enabled || closed) return
        val cached = cachedSpeech?.takeIf { it.first == text }?.second
        if (preferences.language != VoiceLanguage.URDU || !preferences.onlineUrdu ||
            (download == null && cached == null)) {
            speak(message)
            return
        }
        val started = SystemClock.elapsedRealtime()
        cloudJob = scope.launch {
            val audio = cached ?: withTimeoutOrNull(5_200) { download?.invoke() }
            val played = audio != null && withTimeoutOrNull(1_000) {
                playCloud(audio, message, started)
            } == true
            cloudJob = null
            if (played) {
                cachedSpeech = text to requireNotNull(audio)
                last = message
            } else {
                releaseCloudPlayer()
                cachedSpeech = null
                debugLog("Aoede unavailable; using Android TTS")
                speak(message)
            }
        }
    }

    fun replay(fallback: (Context) -> String) {
        paused = false
        val previous = last
        if (previous?.conversation == true) sayConversation(previous.render(preferences.language.context(base)))
        else speak(previous ?: Message(false, fallback))
    }

    fun pauseOrReplay(fallback: (Context) -> String) {
        if (paused) replay(fallback) else {
            paused = true
            stop()
        }
    }

    fun stop() {
        cancelAutomatic()
        cloudJob?.cancel()
        cloudJob = null
        releaseCloudPlayer()
        pending = null
        conversationId = null
        queuedSpeech = null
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
        cachedSpeech = null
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
        scope.cancel()
    }

    private suspend fun playCloud(bytes: ByteArray, message: Message, started: Long): Boolean =
        suspendCancellableCoroutine { completion ->
            val player = try {
                MediaPlayer()
            } catch (_: RuntimeException) {
                completion.resume(false)
                return@suspendCancellableCoroutine
            }
            cloudPlayer = player
            completion.invokeOnCancellation { if (cloudPlayer === player) releaseCloudPlayer() }
            try {
                player.setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                player.setDataSource(object : MediaDataSource() {
                    override fun getSize() = bytes.size.toLong()
                    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                        if (position >= bytes.size) return -1
                        val count = minOf(size, bytes.size - position.toInt())
                        bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
                        return count
                    }
                    override fun close() = Unit
                })
                player.setOnPreparedListener {
                    if (!completion.isActive || cloudPlayer !== player) return@setOnPreparedListener
                    try {
                        player.playbackParams = player.playbackParams.setSpeed(preferences.speed)
                        player.start()
                        debugLog("Aoede started latency_ms=${SystemClock.elapsedRealtime() - started}")
                        completion.resume(true)
                    } catch (_: RuntimeException) {
                        releaseCloudPlayer()
                        completion.resume(false)
                    }
                }
                player.setOnCompletionListener {
                    if (cloudPlayer === player) {
                        releaseCloudPlayer()
                        debugLog("Aoede completed")
                    }
                }
                player.setOnErrorListener { _, _, _ ->
                    if (cloudPlayer === player) {
                        releaseCloudPlayer()
                        if (completion.isActive) completion.resume(false)
                        else if (!closed) {
                            cachedSpeech = null
                            debugLog("Aoede playback failed; using Android TTS")
                            speak(message)
                        }
                    }
                    true
                }
                player.prepareAsync()
            } catch (_: Exception) {
                if (cloudPlayer === player) releaseCloudPlayer()
                if (completion.isActive) completion.resume(false)
            }
        }

    private fun releaseCloudPlayer() {
        val player = cloudPlayer
        cloudPlayer = null
        player?.release()
    }

    private fun speak(message: Message) {
        if (closed || (!message.sample && (!preferences.enabled || paused))) return
        if (cloudJob != null || cloudPlayer != null) {
            cloudJob?.cancel()
            cloudJob = null
            releaseCloudPlayer()
        }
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
            conversationId = id.takeIf { message.conversation }
            if (!message.sample) last = message.copy(onQueued = {})
            message.onQueued()
        } else {
            queuedSpeech = null
            debugLog("TTS rejected $id")
        }
    }
}
