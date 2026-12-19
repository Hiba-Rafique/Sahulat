package com.example.sahulat.voice

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

internal class InlineRecognition(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var timeout: Runnable? = null
    val active get() = recognizer != null

    fun start(
        language: VoiceLanguage,
        automatic: Boolean,
        stage: (Boolean) -> Unit,
        result: (String, VoiceLanguage?) -> Unit,
        failed: (Int, Boolean) -> Unit,
    ) {
        cancel()
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            failed(SpeechRecognizer.ERROR_CLIENT, false)
            return
        }
        var ready = false
        var detected: VoiceLanguage? = null
        try {
            val voice = SpeechRecognizer.createSpeechRecognizer(context)
            recognizer = voice
            fun fail(code: Int) {
                if (recognizer !== voice) return
                cancel()
                failed(code, ready)
            }
            voice.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (recognizer !== voice) return
                    ready = true
                    stage(true)
                }
                override fun onBeginningOfSpeech() = Unit
                override fun onEndOfSpeech() { if (recognizer === voice) stage(false) }
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
                override fun onLanguageDetection(results: Bundle) {
                    if (recognizer === voice && Build.VERSION.SDK_INT >= 34) {
                        detected = recognitionLanguage(results.getString(SpeechRecognizer.DETECTED_LANGUAGE))
                    }
                }
                override fun onError(error: Int) = fail(error)
                override fun onResults(results: Bundle?) {
                    if (recognizer !== voice) return
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull { it.isNotBlank() }
                    if (text == null) {
                        fail(SpeechRecognizer.ERROR_NO_MATCH)
                    } else {
                        cancel()
                        result(text.trim().take(240), detected)
                    }
                }
            })
            stage(false)
            timeout = Runnable { fail(SpeechRecognizer.ERROR_SPEECH_TIMEOUT) }.also {
                handler.postDelayed(it, 15_000L)
            }
            voice.startListening(recognizerRequest(language, context, automatic))
        } catch (_: RuntimeException) {
            cancel()
            failed(SpeechRecognizer.ERROR_CLIENT, ready)
        }
    }

    fun cancel() {
        timeout?.let(handler::removeCallbacks)
        timeout = null
        val voice = recognizer
        recognizer = null
        voice?.cancel()
        voice?.destroy()
    }
}

internal fun recognitionLanguage(tag: String?) =
    VoiceLanguage.entries.firstOrNull { it.locale.language == tag?.substringBefore('-') }

internal fun recognizerRequest(
    language: VoiceLanguage,
    context: Context,
    automatic: Boolean,
) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.tag)
    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    if (context.getSystemService(ConnectivityManager::class.java).activeNetwork == null) {
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
    }
    if (automatic && Build.VERSION.SDK_INT >= 34) {
        putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
        putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES,
            arrayListOf(language.tag, language.other.tag))
        putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH, RecognizerIntent.LANGUAGE_SWITCH_BALANCED)
        putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES,
            arrayListOf(language.tag, language.other.tag))
    }
}
