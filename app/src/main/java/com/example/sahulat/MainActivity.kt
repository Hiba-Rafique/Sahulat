package com.example.sahulat

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.util.Log
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import com.example.sahulat.accessibility.SahulatAccessibilityService
import com.example.sahulat.voice.VoiceActivity
import com.example.sahulat.voice.VoicePreferences
import com.example.sahulat.voice.VoiceSettings
import com.example.sahulat.voice.VoiceSpeech
import com.example.sahulat.ui.theme.SahulatTheme

class MainActivity : ComponentActivity() {
    private var isServiceEnabled by mutableStateOf(false)
    private var startAfterAccessibility = false
    private lateinit var voicePreferences: VoicePreferences
    private lateinit var voice: VoiceSpeech

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(VoicePreferences(newBase).language.context(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startAfterAccessibility = savedInstanceState?.getBoolean("startAfterAccessibility") == true
        voicePreferences = VoicePreferences(this)
        voice = VoiceSpeech(this, voicePreferences) { message ->
            if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) Log.d("Sahulat", message)
        }
        enableEdgeToEdge()
        setContent {
            val serviceStatus by SahulatAccessibilityService.status.collectAsState()
            SahulatTheme {
                SahulatDashboard(
                    ready = isServiceEnabled || serviceStatus.isConnected,
                    startAssistance = {
                        if (isServiceEnabled || serviceStatus.isConnected) openInDrive() else {
                            startAfterAccessibility = true
                            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }
                    },
                    voiceSettings = {
                        com.example.sahulat.voice.WakePhraseSettings(this)
                        OutlinedButton(
                            onClick = {
                                startActivity(Intent(this, VoiceActivity::class.java)
                                    .putExtra(VoiceActivity.OPEN_ONLINE_SETTINGS, true))
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.ai_settings)) }
                        VoiceSettings(voicePreferences, voice, ::recreate, ::openVoiceDownloads) {
                            startActivity(Intent(this, VoiceActivity::class.java))
                        }
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        voice.refreshVoices()
        val service = ComponentName(this, SahulatAccessibilityService::class.java)
        val manager = getSystemService(AccessibilityManager::class.java)
        isServiceEnabled = manager
            .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { ComponentName.unflattenFromString(it.id) == service }
        if (startAfterAccessibility) {
            startAfterAccessibility = false
            if (isServiceEnabled) openInDrive()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("startAfterAccessibility", startAfterAccessibility)
        super.onSaveInstanceState(outState)
    }

    private fun openInDrive() {
        try {
            val launch = packageManager.getLaunchIntentForPackage("sinet.startup.inDriver")
                ?: throw ActivityNotFoundException()
            startActivity(launch)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.dashboard_indrive_missing, Toast.LENGTH_LONG).show()
        }
    }

    private fun openVoiceDownloads() {
        voice.stop()
        val installer = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)
        voice.enginePackage?.let(installer::setPackage)
        try {
            startActivity(installer)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.voice_install_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    override fun onStop() {
        voice.stop()
        super.onStop()
    }

    override fun onDestroy() {
        voice.close()
        super.onDestroy()
    }
}

private enum class HomePage { HOME, HELP, SETTINGS }

@Composable
private fun SahulatDashboard(
    ready: Boolean,
    startAssistance: () -> Unit,
    voiceSettings: @Composable () -> Unit,
) {
    var page by rememberSaveable { mutableStateOf(HomePage.HOME) }
    BackHandler(enabled = page != HomePage.HOME) { page = HomePage.HOME }
    Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
        Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (page != HomePage.HOME) {
                    TextButton(onClick = { page = HomePage.HOME }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.panel_back))
                    }
                }
                when (page) {
                    HomePage.HOME -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Surface(color = MaterialTheme.colorScheme.primary, shape = CircleShape) {
                                Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                                    Text(stringResource(R.string.assistant_icon), color = MaterialTheme.colorScheme.onPrimary,
                                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                                }
                            }
                            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
                        }
                        Text(stringResource(R.string.home_purpose), style = MaterialTheme.typography.bodyLarge)
                        if (!ready) Text(stringResource(R.string.home_accessibility_explanation),
                            style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = startAssistance, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                            Text(stringResource(R.string.home_start_assistance))
                        }
                        OutlinedButton(onClick = { page = HomePage.HELP }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.home_how_to_use))
                        }
                        TextButton(onClick = { page = HomePage.SETTINGS }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.home_settings))
                        }
                    }
                    HomePage.HELP -> {
                        Text(stringResource(R.string.home_how_to_use), style = MaterialTheme.typography.headlineMedium,
                            modifier = Modifier.semantics { heading() })
                        Text(stringResource(R.string.home_help_start))
                        Text(stringResource(R.string.home_help_input))
                        Text(stringResource(R.string.home_help_privacy))
                    }
                    HomePage.SETTINGS -> voiceSettings()
                }
            }
        }
    }
}
