package com.example.sahulat.voice

import com.example.sahulat.assist.AssistSettings
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine

internal class UrduSpeechClient(private val endpoint: () -> AssistSettings.Connection) {
    suspend fun fetch(text: String): ByteArray? = suspendCancellableCoroutine { continuation ->
        val active = AtomicReference<HttpURLConnection?>()
        val future = executor.submit {
            val audio = try {
                val settings = endpoint()
                val connection = URI(settings.url + "/speech/urdu").toURL().openConnection() as HttpURLConnection
                active.set(connection)
                try {
                    if (!continuation.isActive) throw IOException()
                    connection.requestMethod = "POST"
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = 1_800
                    connection.readTimeout = 5_000
                    connection.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
                    settings.token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
                    val bytes = text.toByteArray(Charsets.UTF_8)
                    connection.doOutput = true
                    connection.setFixedLengthStreamingMode(bytes.size)
                    connection.outputStream.use { it.write(bytes) }
                    if (connection.responseCode != 200 || connection.contentType != "audio/wav") null
                    else connection.inputStream.use { stream ->
                        val result = ByteArrayOutputStream()
                        val chunk = ByteArray(8192)
                        while (true) {
                            val count = stream.read(chunk)
                            if (count < 0) break
                            if (result.size() + count > MAX_SPEECH_BYTES) throw IOException()
                            result.write(chunk, 0, count)
                        }
                        result.toByteArray().takeIf(ByteArray::isSpeechWave)
                    }
                } finally {
                    active.compareAndSet(connection, null)
                    connection.disconnect()
                }
            } catch (_: IOException) {
                null
            }
            if (continuation.isActive) continuation.resume(audio)
        }
        continuation.invokeOnCancellation {
            future.cancel(true)
            Dispatchers.IO.dispatch(EmptyCoroutineContext, Runnable { active.get()?.disconnect() })
        }
    }

    private companion object {
        val executor = Executors.newFixedThreadPool(2)
    }
}

internal const val MAX_SPEECH_BYTES = 768_000

internal fun ByteArray.isSpeechWave() = size in 45..MAX_SPEECH_BYTES &&
    decodeToString(0, 4) == "RIFF" && decodeToString(8, 12) == "WAVE"
