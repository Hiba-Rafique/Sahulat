package com.example.sahulat.voice

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.activity.ComponentActivity
import com.example.sahulat.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
internal fun WakePhraseSettings(activity: ComponentActivity) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(WakePhrase.enabled(context)) }
    var first by remember { mutableStateOf<PhraseSample?>(null) }
    var recording by remember { mutableStateOf<Job?>(null) }
    var message by remember { mutableIntStateOf(R.string.wake_help) }

    fun record() {
        if (recording != null) return
        message = R.string.wake_say
        recording = scope.launch {
            try {
                val sample = WakePhrase.listen(emptyList(), enroll = true)
                val previous = first
                when {
                    sample == null -> message = R.string.wake_retry
                    previous == null -> {
                        first = sample
                        message = R.string.wake_repeat
                    }
                    WakePhrase.distance(previous, sample) > 0.16 -> message = R.string.wake_retry
                    else -> {
                        WakePhrase.save(context, listOf(previous, sample))
                        first = null
                        enabled = true
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = R.string.wake_retry
            } finally {
                recording = null
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) record()
        else message = R.string.wake_permission
    }
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                recording?.cancel()
                first = null
                message = R.string.wake_help
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose {
            activity.lifecycle.removeObserver(observer)
            recording?.cancel()
        }
    }
    Text(stringResource(if (enabled) R.string.wake_on else message))
    OutlinedButton(enabled = recording == null, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), onClick = {
        if (enabled) {
            WakePhrase.forget(context)
            enabled = false
            message = R.string.wake_help
        } else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) record()
        else permission.launch(Manifest.permission.RECORD_AUDIO)
    }) { Text(stringResource(if (enabled) R.string.wake_off else R.string.wake_record)) }
}
