package com.example.sahulat.voice

import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.sahulat.R
import kotlin.math.roundToInt

@Composable
internal fun VoiceSettings(
    preferences: VoicePreferences,
    speech: VoiceSpeech,
    changeLanguage: () -> Unit,
    installVoice: () -> Unit,
    testRecognition: () -> Unit,
) {
    val availability by speech.availability.collectAsState()
    var enabled by remember { mutableStateOf(preferences.enabled) }
    var automatic by remember { mutableStateOf(preferences.automatic) }
    var onlineUrdu by remember { mutableStateOf(preferences.onlineUrdu) }
    var speed by remember { mutableStateOf(preferences.speed) }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            enabled = preferences.enabled
            automatic = preferences.automatic
            onlineUrdu = preferences.onlineUrdu
            speed = preferences.speed
        }
        preferences.listen(listener)
        onDispose { preferences.unlisten(listener) }
    }
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.voice_settings), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.voice_language))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VoiceLanguage.entries.forEach { language ->
                    val current = language == preferences.language
                    val button = Modifier.weight(1f).heightIn(min = 48.dp).semantics { selected = current }
                    val label = stringResource(if (language == VoiceLanguage.ENGLISH) R.string.voice_english else R.string.voice_urdu)
                    if (current) {
                        Button(onClick = {}, modifier = button) { Text(label) }
                    } else {
                        OutlinedButton(onClick = {
                            preferences.language = language
                            changeLanguage()
                        }, modifier = button) { Text(label) }
                    }
                }
            }
            Text(stringResource(availability.label(preferences.language)))
            if (preferences.language == VoiceLanguage.URDU &&
                availability in setOf(SpeechAvailability.ENGLISH_ONLY, SpeechAvailability.UNAVAILABLE)
            ) {
                OutlinedButton(onClick = installVoice, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.voice_install_urdu))
                }
            }
            VoiceSwitch(R.string.voice_guidance_option, enabled) {
                enabled = it
                preferences.enabled = it
                if (!it) speech.stop()
            }
            VoiceSwitch(R.string.voice_auto_option, automatic) {
                automatic = it
                preferences.automatic = it
            }
            if (preferences.language == VoiceLanguage.URDU) {
                VoiceSwitch(R.string.voice_online_urdu, onlineUrdu) {
                    onlineUrdu = it
                    preferences.onlineUrdu = it
                    if (!it) speech.stop()
                }
                if (onlineUrdu) Text(stringResource(R.string.voice_online_urdu_note))
            }
            Text(stringResource(R.string.voice_speed, (speed * 100).roundToInt()))
            Slider(value = speed, onValueChange = { speed = it }, valueRange = 0.7f..1.2f, steps = 4,
                onValueChangeFinished = { preferences.speed = speed })
            OutlinedButton(
                onClick = { speech.preview { it.getString(R.string.voice_sample) } },
                enabled = availability != SpeechAvailability.CHECKING && availability != SpeechAvailability.UNAVAILABLE,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.voice_try_output)) }
            OutlinedButton(onClick = testRecognition, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.voice_try_input))
            }
        }
    }
}

internal fun SpeechAvailability.label(language: VoiceLanguage): Int = when (this) {
    SpeechAvailability.CHECKING -> R.string.voice_checking
    SpeechAvailability.ENGLISH_AND_URDU -> R.string.voice_both_available
    SpeechAvailability.ENGLISH_ONLY -> if (language == VoiceLanguage.URDU) R.string.voice_urdu_fallback else R.string.voice_english_available
    SpeechAvailability.URDU_ONLY -> if (language == VoiceLanguage.URDU) R.string.voice_urdu_available else R.string.voice_output_unavailable
    SpeechAvailability.UNAVAILABLE -> R.string.voice_output_unavailable
}

@Composable
private fun VoiceSwitch(label: Int, checked: Boolean, update: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = update)
    }
}
