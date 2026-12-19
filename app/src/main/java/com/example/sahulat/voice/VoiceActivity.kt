package com.example.sahulat.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.example.sahulat.R
import com.example.sahulat.assist.AssistSettings
import com.example.sahulat.assist.OnlineSettings
import com.example.sahulat.assist.localIntent
import com.example.sahulat.assist.mayShareQuery
import com.example.sahulat.ui.theme.SahulatTheme

class VoiceActivity : ComponentActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var stage by mutableStateOf(R.string.voice_ready)
    private var resumed = false
    private var startOnResume = false
    private var generation = 0
    private var isSuccessful = false
    private var textMode by mutableStateOf(false)
    private var reviewing by mutableStateOf(false)
    private var question by mutableStateOf("")
    private lateinit var assistSettings: AssistSettings
    private lateinit var language: VoiceLanguage
    private val timeout = Runnable { fail(R.string.voice_failed) }
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            if (resumed) listen() else startOnResume = true
        } else fail(R.string.voice_permission_denied)
    }
    @Suppress("DEPRECATION")
    private val receiver: ResultReceiver? get() = intent.getParcelableExtra(RETURN_RECEIVER)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(VoicePreferences(newBase).language.context(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val microphoneDialog = intent.getBooleanExtra(MIC_DIALOG, false)
        if (microphoneDialog) setTheme(R.style.Theme_Sahulat_Microphone)
        super.onCreate(savedInstanceState)
        if (microphoneDialog) {
            window.setGravity(Gravity.BOTTOM)
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, (resources.displayMetrics.density * 330).toInt())
        } else enableEdgeToEdge()
        assistSettings = AssistSettings(this)
        val preferences = VoicePreferences(this)
        language = recognitionLanguage(intent.getStringExtra(RECOGNITION_LANGUAGE)) ?: preferences.language
        val settingsOnly = intent.getBooleanExtra(OPEN_ONLINE_SETTINGS, false)
        textMode = intent.getBooleanExtra(OPEN_TEXT, false)
        question = intent.getStringExtra(OPEN_DRAFT).orEmpty().take(240)
        startOnResume = savedInstanceState == null && receiver != null && !textMode && !settingsOnly
        setContent {
            SahulatTheme {
                Scaffold { insets ->
                    Column(
                        Modifier.fillMaxSize().padding(insets).imePadding().padding(24.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        val title = when {
                            settingsOnly -> R.string.ai_consent_title
                            textMode || reviewing -> R.string.ai_ask
                            else -> R.string.voice_input
                        }
                        Text(stringResource(title), style = MaterialTheme.typography.headlineMedium)
                        if (settingsOnly) {
                            OnlineSettings(assistSettings, ::finish)
                        } else if (textMode || reviewing) {
                            val restricted = question.isNotBlank() && assistSettings.connection() != null &&
                                localIntent(question) == VoiceIntent.Unknown && !mayShareQuery(question)
                            val actionSize = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            OutlinedTextField(question, { question = it.take(240) },
                                label = { Text(stringResource(R.string.ai_question)) },
                                minLines = 2,
                                modifier = Modifier.fillMaxWidth())
                            if (restricted) Text(stringResource(R.string.ai_private))
                            Button(onClick = { submitQuestion() }, enabled = question.isNotBlank(),
                                modifier = actionSize) {
                                Text(stringResource(if (restricted) R.string.ai_local else R.string.ai_ask))
                            }
                        } else {
                            Text(
                                stringResource(stage), style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                            Text(stringResource(R.string.voice_provider_notice), style = MaterialTheme.typography.bodyMedium)
                            Button(
                                onClick = {
                                    if (stage == R.string.voice_listening) {
                                        stage = R.string.voice_processing
                                        recognizer?.stopListening()
                                    } else begin()
                                },
                                enabled = stage != R.string.voice_processing,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            ) {
                                Text(stringResource(if (stage == R.string.voice_listening) R.string.voice_done_speaking
                                    else R.string.voice_tap_speak))
                            }
                            if (receiver != null) OutlinedButton(onClick = {
                                disposeRecognizer()
                                textMode = true
                            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                Text(stringResource(R.string.ai_type))
                            }
                        }
                        if (!settingsOnly) {
                            OutlinedButton(onClick = ::finish, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                Text(stringResource(R.string.assistant_close))
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if (startOnResume) {
            startOnResume = false
            begin()
        }
    }

    override fun onPause() {
        resumed = false
        if (recognizer != null) {
            disposeRecognizer()
            stage = R.string.voice_ready
        }
        super.onPause()
    }

    override fun onDestroy() {
        disposeRecognizer()
        if (isFinishing && !isSuccessful) receiver?.send(RESULT_CANCELED, null)
        super.onDestroy()
    }

    private fun begin() {
        if (!resumed || recognizer != null) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            listen()
        } else permission.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun listen() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            fail(R.string.voice_recognizer_missing)
            return
        }
        stage = R.string.voice_processing
        val request = ++generation
        try {
            val service = SpeechRecognizer.createSpeechRecognizer(this)
            recognizer = service
            service.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (request != generation) return
                    stage = R.string.voice_listening
                    debug("recognizer ready ${language.tag}")
                }
                override fun onBeginningOfSpeech() { if (request == generation) debug("speech started ${language.tag}") }
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() { if (request == generation) stage = R.string.voice_processing }
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
                override fun onError(error: Int) {
                    if (request != generation) return
                    debug("recognizer error $error ${language.tag}")
                    fail(when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> R.string.voice_permission_denied
                        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                            R.string.voice_language_unavailable
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            R.string.voice_network_failed
                        else -> R.string.voice_failed
                    })
                }
                override fun onResults(results: Bundle?) {
                    if (request != generation) return
                    val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull { it.isNotBlank() }
                    disposeRecognizer()
                    if (heard == null) {
                        stage = R.string.voice_failed
                        return
                    }
                    val understood = LocalVoiceIntent.parse(heard) != VoiceIntent.Unknown
                    debug("recognizer result ${language.tag} understood=$understood")
                    if (receiver != null) submit(heard) else {
                        stage = if (understood) R.string.voice_response else R.string.voice_unknown
                    }
                }
            })
            service.startListening(recognizerRequest(language, this,
                VoicePreferences(this).languageMode == VoiceLanguageMode.AUTOMATIC))
            handler.postDelayed(timeout, 15_000L)
        } catch (_: RuntimeException) {
            fail(R.string.voice_failed)
        }
    }

    private fun submit(text: String) {
        question = text.trim().take(240)
        if (localIntent(question) == VoiceIntent.Unknown && assistSettings.connection() != null &&
            !mayShareQuery(question)) {
            reviewing = true
        } else {
            submitQuestion()
        }
    }

    private fun submitQuestion() {
        val online = assistSettings.connection() != null && mayShareQuery(question)
        deliver(online)
    }

    private fun deliver(share: Boolean) {
        if (isSuccessful || question.isBlank() || share && !mayShareQuery(question)) return
        isSuccessful = true
        if (textMode || reviewing) {
            WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.ime())
        }
        receiver?.send(RESULT_OK, Bundle().apply {
            putString(RESULT_TEXT, question)
            putBoolean(RESULT_SHARE, share)
        })
        finish()
    }

    private fun fail(message: Int) {
        disposeRecognizer()
        stage = message
    }

    private fun disposeRecognizer() {
        ++generation
        handler.removeCallbacks(timeout)
        recognizer?.let {
            it.cancel()
            it.destroy()
        }
        recognizer = null
    }

    private fun debug(message: String) {
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) Log.d("Sahulat", message)
    }

    companion object {
        internal const val RETURN_RECEIVER = "voice_receiver"
        internal const val RESULT_TEXT = "voice_result"
        internal const val RESULT_SHARE = "voice_share"
        internal const val OPEN_TEXT = "voice_open_text"
        internal const val OPEN_ONLINE_SETTINGS = "voice_online_settings"
        internal const val OPEN_DRAFT = "voice_open_draft"
        internal const val RECOGNITION_LANGUAGE = "voice_recognition_language"
        internal const val MIC_DIALOG = "voice_mic_dialog"
    }
}
