package com.example.sahulat.assist

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.example.sahulat.R
import java.net.URI

internal class AssistSettings(context: Context) {
    private val storage = context.getSharedPreferences("online_assistance", Context.MODE_PRIVATE)
    private val debug = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    val enabled get() = storage.getBoolean("enabled", false)
    val url get() = storage.getString("url", "").orEmpty()
    val token get() = storage.getString("token", "").orEmpty()
    data class Connection(val url: String, val token: String)

    fun connection(): Connection? = if (enabled && valid(url, token)) Connection(url, token) else null

    fun save(enabled: Boolean, url: String, token: String): Boolean {
        val endpoint = url.trim().trimEnd('/')
        val credential = token.trim()
        if (enabled && !valid(endpoint, credential)) return false
        storage.edit().putBoolean("enabled", enabled)
            .putString("url", endpoint).putString("token", credential.takeIf { enabled }).apply()
        return true
    }

    private fun valid(url: String, token: String): Boolean {
        val endpoint = runCatching { URI(url) }.getOrNull() ?: return false
        return endpoint.host != null && endpoint.userInfo == null && endpoint.query == null &&
            endpoint.fragment == null && endpoint.port in -1..65535 && url.length <= 200 &&
            (endpoint.scheme == "https" || debug && endpoint.scheme == "http" &&
                endpoint.host in setOf("127.0.0.1", "localhost", "10.0.2.2")) &&
            token.length in 24..256 && token.all { it in '!'..'~' }
    }
}

internal fun mayShareQuery(query: String): Boolean {
    val privateData = Regex(
        """https?://|www\.|@|(?:\p{Nd}[\s()+.-]*){7,}|\b(?:address|street|avenue|block|house\s*(?:no|number)|phone\s*(?:no|number)|cnic)\b|پتہ|موبائل نمبر|شناختی کارڈ|گلی\s*(?:نمبر|\p{Nd})""",
        RegexOption.IGNORE_CASE,
    )
    return query.isNotBlank() && !privateData.containsMatchIn(query)
}

@Composable
internal fun OnlineSettings(settings: AssistSettings, done: () -> Unit) {
    var enabled by remember { mutableStateOf(settings.enabled) }
    var url by remember { mutableStateOf(settings.url) }
    var token by remember { mutableStateOf(settings.token) }
    var invalid by remember { mutableStateOf(false) }
    Text(stringResource(R.string.ai_consent))
    val toggleLabel = stringResource(R.string.ai_enable)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(toggleLabel, Modifier.weight(1f))
        Switch(checked = enabled, onCheckedChange = { enabled = it },
            modifier = Modifier.semantics { contentDescription = toggleLabel })
    }
    if (enabled) {
        val urlStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
        OutlinedTextField(url, { url = it.take(200) }, label = { Text(stringResource(R.string.ai_url)) },
            modifier = Modifier.fillMaxWidth(), singleLine = true, textStyle = urlStyle,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        OutlinedTextField(token, { token = it.take(256) }, label = { Text(stringResource(R.string.ai_token)) },
            modifier = Modifier.fillMaxWidth(), singleLine = true, textStyle = urlStyle,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
    }
    if (invalid) Text(stringResource(R.string.ai_bad_settings))
    Button(onClick = { if (settings.save(enabled, url, token)) done() else invalid = true },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(stringResource(R.string.ai_save))
    }
}
