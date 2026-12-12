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
import android.util.LruCache
import com.example.sahulat.assist.mayShareQuery
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
    private val onlineVoice: (suspend (String) -> ByteArray?)? = null,
    private val debugLog: (String) -> Unit,
) {
    private data class Message(
        val sample: Boolean,
        val render: (Context) -> String,
        val conversation: Boolean = false,
        val share: Boolean = true,
        val cache: Boolean = false,
        val automaticKey: Any? = null,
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
    private var cloudConversation = false
    private var cloudAutomaticKey: Any? = null
    private val replayAudio = mutableMapOf<String, ByteArray>()
    private var replayText: String? = null
    private val cache = object : LruCache<String, ByteArray>(2_000_000) {
        override fun sizeOf(key: String, value: ByteArray) = value.size
    }
    val conversationPlaying get() = conversationId != null || pending?.conversation == true ||
        cloudConversation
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

    fun automatic(key: Any?, onQueued: () -> Unit = {}, share: Boolean = true,
                  cache: Boolean = false, render: (Context) -> String) {
        cloudAutomaticKey?.takeIf { it != key }?.let { obsolete ->
            cancelCloud()
            if (lastAutomaticKey == obsolete) lastAutomaticKey = null
        }
        if (key == null || key == lastAutomaticKey || !preferences.enabled || !preferences.automatic || paused ||
            conversationPlaying) {
            cancelAutomatic()
            return
        }
        val message = Message(false, render, share = share, cache = cache, automaticKey = key) {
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

    fun say(automaticKey: Any? = null, resume: Boolean = false, share: Boolean = true, render: (Context) -> String) {
        if (resume) paused = false
        cancelAutomatic()
        speak(Message(false, render, share = share) {
            if (automaticKey != null) lastAutomaticKey = automaticKey
        })
    }

    fun preview(render: (Context) -> String) = speak(Message(true, render, cache = true))

    fun sayConversation(text: String, share: Boolean = true) {
        paused = false
        stop()
        speak(Message(false, { text }, conversation = true, share = share))
    }

    fun replay(share: Boolean = true, fallback: (Context) -> String) {
        paused = false
        speak(last ?: Message(false, fallback, share = share))
    }

    fun pauseOrReplay(share: Boolean = true, fallback: (Context) -> String) {
        if (paused) replay(share, fallback) else {
            paused = true
            stop()
        }
    }

    fun stop() {
        cancelAutomatic()
        cancelCloud()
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
        if (!cloudConversation) cancelCloud()
        pending = null
        last = null
        replayAudio.clear()
        replayText = null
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

    private suspend fun playCloud(bytes: ByteArray, ended: CompletableDeferred<Boolean>, started: Long): Boolean =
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
                        ended.complete(true)
                        debugLog("Aoede completed")
                    }
                }
                player.setOnErrorListener { _, _, _ ->
                    if (cloudPlayer === player) {
                        releaseCloudPlayer()
                        if (completion.isActive) completion.resume(false)
                        else ended.complete(false)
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

    private fun cancelCloud() {
        cloudJob?.cancel()
        cloudJob = null
        cloudConversation = false
        cloudAutomaticKey = null
        releaseCloudPlayer()
    }

    private fun speak(message: Message) {
        if (closed || (!message.sample && (!preferences.enabled || paused))) return
        val preferred = preferences.language
        val display = message.render(preferred.context(base))
        val language = speechLanguage(display, preferred)
        cancelCloud()
        if (onlineVoice == null || language != VoiceLanguage.URDU || !preferences.onlineUrdu ||
            !message.share || !mayShareQuery(display)) {
            speakLocal(message, language)
            return
        }
        pending = null
        engine?.stop()
        queuedSpeech = null
        conversationId = null
        cloudConversation = message.conversation
        cloudAutomaticKey = message.automaticKey
        if (!message.sample) last = message.copy(onQueued = {})
        if (replayText != display) replayAudio.clear()
        replayText = display
        val parts = urduSpeechParts(prepareUrduSpeech(display))
        val started = SystemClock.elapsedRealtime()
        message.onQueued()
        cloudJob = scope.launch {
            val remaining = playParts(parts, message.cache, started)
            cloudJob = null
            cloudConversation = false
            cloudAutomaticKey = null
            releaseCloudPlayer()
            if (remaining < parts.size) {
                debugLog("Aoede unavailable; using Android TTS")
                val unread = parts.drop(remaining).joinToString(" ")
                speakLocal(message.copy(render = { unread }, onQueued = {}), VoiceLanguage.URDU)
                if (!message.sample) last = message.copy(onQueued = {})
            }
        }
    }

    private suspend fun playParts(parts: List<String>, cacheable: Boolean, started: Long): Int = coroutineScope {
        fun fetch(part: String) = async {
            replayAudio[part] ?: cache[part] ?: withTimeoutOrNull(5_200) { onlineVoice?.invoke(part) }
        }
        var next = parts.firstOrNull()?.let(::fetch)
        for ((index, part) in parts.withIndex()) {
            val audio = next?.await() ?: return@coroutineScope index
            replayAudio[part] = audio
            next = parts.getOrNull(index + 1)?.let(::fetch)
            val ended = CompletableDeferred<Boolean>()
            val played = withTimeoutOrNull(1_000) { playCloud(audio, ended, started) } == true &&
                withTimeoutOrNull(30_000) { ended.await() } == true
            if (!played) {
                next?.cancel()
                replayAudio.remove(part)
                cache.remove(part)
                return@coroutineScope index
            }
            if (cacheable) cache.put(part, audio)
        }
        parts.size
    }

    private fun speakLocal(message: Message, playbackLanguage: VoiceLanguage) {
        if (_availability.value == SpeechAvailability.CHECKING) {
            pending = message.copy(share = false)
            return
        }
        val language = playbackLanguage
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
