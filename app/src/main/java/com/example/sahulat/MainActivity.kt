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
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.viewinterop.AndroidView
import com.example.sahulat.accessibility.InDriveDetection
import com.example.sahulat.accessibility.LiveAccessibilityStatus
import com.example.sahulat.accessibility.SahulatAccessibilityService
import com.example.sahulat.assist.AssistClient
import com.example.sahulat.assist.AssistSettings
import com.example.sahulat.ui.AssistantIcon
import com.example.sahulat.voice.VoiceActivity
import com.example.sahulat.voice.VoicePreferences
import com.example.sahulat.voice.VoiceSettings
import com.example.sahulat.voice.VoiceSpeech
import com.example.sahulat.ui.theme.SahulatTheme

class MainActivity : ComponentActivity() {
    private var isServiceEnabled by mutableStateOf(false)
    private lateinit var voicePreferences: VoicePreferences
    private lateinit var voice: VoiceSpeech
    private val assistClient = AssistClient()

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(VoicePreferences(newBase).language.context(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        voicePreferences = VoicePreferences(this)
        val onlineSettings = AssistSettings(this)
        voice = VoiceSpeech(this, voicePreferences, onlineVoice = { text ->
            onlineSettings.connection()?.let { assistClient.fetchSpeech(it, text) }
        }) { message ->
            if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) Log.d("Sahulat", message)
        }
        enableEdgeToEdge()
        setContent {
            val serviceStatus by SahulatAccessibilityService.status.collectAsState()
            SahulatTheme {
                SahulatDashboard(
                    isServiceEnabled = isServiceEnabled,
                    status = serviceStatus,
                    openAccessibilitySettings = {
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    openInDrive = {
                        try {
                            startActivity(Intent(Intent.ACTION_MAIN).apply {
                                addCategory(Intent.CATEGORY_LAUNCHER)
                                setPackage("sinet.startup.inDriver")
                            })
                        } catch (_: ActivityNotFoundException) {
                            Toast.makeText(this, R.string.dashboard_indrive_missing, Toast.LENGTH_LONG).show()
                        }
                    },
                    voiceSettings = {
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
        assistClient.close()
        voice.close()
        super.onDestroy()
    }
}

@Composable
private fun SahulatDashboard(
    isServiceEnabled: Boolean,
    status: LiveAccessibilityStatus,
    openAccessibilitySettings: () -> Unit,
    openInDrive: () -> Unit,
    voiceSettings: @Composable () -> Unit,
) {
    val serviceLabel = when {
        status.isConnected -> R.string.accessibility_service_connected
        isServiceEnabled -> R.string.accessibility_service_connecting
        else -> R.string.accessibility_service_disabled
    }
    val detectionLabel = when (status.detection) {
        InDriveDetection.WAITING -> R.string.indrive_waiting
        InDriveDetection.ACTIVE -> R.string.indrive_active
        InDriveDetection.CONTENT_UNAVAILABLE -> R.string.indrive_content_unavailable
        InDriveDetection.INACTIVE -> R.string.indrive_inactive
    }

    Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            val wide = maxWidth >= 600.dp
            Column(
                modifier = Modifier.align(Alignment.TopCenter).widthIn(max = 760.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(color = MaterialTheme.colorScheme.primary, shape = CircleShape) {
                        Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                            Text(stringResource(R.string.assistant_icon), color = MaterialTheme.colorScheme.onPrimary,
                                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                    Column {
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
                        Text(stringResource(R.string.dashboard_subtitle), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                val connection: @Composable (Modifier) -> Unit = { modifier ->
                    DashboardCard(
                        stringResource(R.string.dashboard_connection), stringResource(serviceLabel),
                        if (status.isConnected) AssistantIcon.CHECK else AssistantIcon.SETTINGS, modifier,
                    ) {
                        if (status.isConnected) {
                            Button(onClick = openInDrive, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                                Text(stringResource(R.string.dashboard_open_indrive))
                            }
                            OutlinedButton(onClick = openAccessibilitySettings,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                Text(stringResource(R.string.open_accessibility_settings))
                            }
                        } else {
                            Text(stringResource(R.string.dashboard_setup), style = MaterialTheme.typography.bodyMedium)
                            Button(onClick = openAccessibilitySettings,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                                Text(stringResource(if (isServiceEnabled) R.string.open_accessibility_settings
                                    else R.string.enable_accessibility))
                            }
                        }
                    }
                }
                val inDrive: @Composable (Modifier) -> Unit = { modifier ->
                    DashboardCard(stringResource(R.string.dashboard_indrive_status), stringResource(detectionLabel),
                        AssistantIcon.CAR, modifier) {
                        Text(stringResource(R.string.dashboard_tip_title), fontWeight = FontWeight.Bold)
                        Text(stringResource(R.string.dashboard_tip_text), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (wide) Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    connection(Modifier.weight(1f))
                    inDrive(Modifier.weight(1f))
                } else {
                    connection(Modifier.fillMaxWidth())
                    inDrive(Modifier.fillMaxWidth())
                }
                voiceSettings()
            }
        }
    }
}

@Composable
private fun DashboardCard(
    heading: String,
    value: String,
    icon: AssistantIcon,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val foreground = MaterialTheme.colorScheme.primary.toArgb()
    Card(
        modifier = modifier, shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(10.dp)) {
                    AndroidView(
                        factory = { ImageView(it).apply { importantForAccessibility = ImageView.IMPORTANT_FOR_ACCESSIBILITY_NO } },
                        update = { it.setImageDrawable(icon.drawable(foreground, (it.resources.displayMetrics.density * 23).toInt())) },
                        modifier = Modifier.size(38.dp),
                    )
                }
                Column {
                    Text(heading, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
                    Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
            }
            content()
        }
    }
}
