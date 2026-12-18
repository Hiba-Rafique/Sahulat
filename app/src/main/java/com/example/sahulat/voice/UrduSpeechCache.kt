package com.example.sahulat.voice

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class UrduSpeechCache(private val directory: File) {
    suspend fun read(text: String): ByteArray? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val file = clip(text)
            try {
                if (file.length() !in 45L..MAX_SPEECH_BYTES.toLong()) return@synchronized null
                file.readBytes().takeIf(ByteArray::isSpeechWave)?.also {
                    file.setLastModified(System.currentTimeMillis())
                }
            } catch (_: IOException) {
                null
            }
        }
    }

    suspend fun write(text: String, audio: ByteArray) = withContext(Dispatchers.IO) {
        if (!audio.isSpeechWave()) return@withContext
        synchronized(lock) {
            if (!directory.isDirectory && !directory.mkdirs()) return@synchronized
            val file = clip(text)
            try {
                val temporary = File.createTempFile("clip-", ".tmp", directory)
                try {
                    temporary.writeBytes(audio)
                    if (!temporary.renameTo(file)) return@synchronized
                } finally {
                    temporary.delete()
                }
                val clips = directory.listFiles { item -> item.extension == "wav" }.orEmpty()
                var bytes = clips.sumOf(File::length)
                for (entry in clips.sortedBy(File::lastModified)) {
                    if (bytes <= 4_000_000) break
                    val size = entry.length()
                    if (entry.delete()) bytes -= size
                }
            } catch (_: IOException) {
                // A corrupted or evicted cache should never prevent speech.
            }
        }
    }

    private fun clip(text: String): File {
        val key = MessageDigest.getInstance("SHA-256")
            .digest("aoede-urdu-v1\n$text".toByteArray()).joinToString("") { "%02x".format(it) }
        return File(directory, "$key.wav")
    }

    private companion object {
        val lock = Any()
    }
}
