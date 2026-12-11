package com.example.sahulat.assist

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.sahulat.R
import java.io.File
import java.io.IOException
import java.net.URI

internal class AssistSettings(context: Context) {
    private val storage = context.getSharedPreferences("online_assistance", Context.MODE_PRIVATE)
    private val installedAccess = File(context.noBackupFilesDir, "sahulat-online-access")
    private val debug = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    private val enabled get() = storage.getBoolean("online_consent", false)

    data class Connection(val url: String, val token: String? = null)

    fun connection(): Connection? = if (enabled) availableConnection() else null

    fun setEnabled(enabled: Boolean) {
        storage.edit().putBoolean("online_consent", enabled).apply()
    }

    private fun availableConnection(): Connection {
        val provisioned = try {
            installedAccess.takeIf { it.isFile && it.length() <= 512 }?.readLines()
                ?.takeIf { it.size == 2 }?.let { Connection(it[0].trim(), it[1].trim()) }
        } catch (_: IOException) {
            null
        }
        val connection = provisioned ?: Connection(
            storage.getString("url", "").orEmpty(),
            storage.getString("token", "").orEmpty(),
        )
        val (url, token) = connection
        val endpoint = runCatching { URI(url) }.getOrNull()
            ?: return Connection("https://sahulat-1ddh.onrender.com")
        val secure = endpoint.scheme == "https" ||
            debug && endpoint.scheme == "http" && endpoint.host in setOf("127.0.0.1", "localhost", "10.0.2.2")
        return connection.takeIf {
            secure && endpoint.host != null && endpoint.userInfo == null && endpoint.query == null &&
                endpoint.fragment == null && endpoint.port in -1..65535 && url.length <= 200 &&
                token != null && token.length in 24..256 && token.all { it in '!'..'~' }
        } ?: Connection("https://sahulat-1ddh.onrender.com")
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
    val buttonSize = Modifier.fillMaxWidth().heightIn(min = 56.dp)
    Text(stringResource(R.string.ai_consent))
    Button(onClick = {
        settings.setEnabled(true)
        done()
    }, modifier = buttonSize) {
        Text(stringResource(R.string.ai_enable))
    }
    OutlinedButton(onClick = {
        settings.setEnabled(false)
        done()
    }, modifier = buttonSize) {
        Text(stringResource(R.string.ai_turn_off))
    }
}
