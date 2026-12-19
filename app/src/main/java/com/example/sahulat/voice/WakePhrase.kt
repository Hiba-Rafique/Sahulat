package com.example.sahulat.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.*

internal typealias PhraseSample = List<FloatArray>

// Short, speaker-dependent templates. Only normalized spectral features leave the capture loop.
internal object WakePhrase {
    private const val RATE = 16000
    private const val FRAME = 320
    private const val BANDS = 16
    private const val MAX = 130
    private val window = DoubleArray(FRAME) { 0.5 - 0.5 * cos(2 * PI * it / (FRAME - 1)) }
    private val coefficients = DoubleArray(BANDS * 3) {
        2 * cos(2 * PI * (220.0 * 22.0.pow(it / (BANDS * 3.0))) / RATE)
    }

    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "wake-phrase-v1"))
    fun enabled(context: Context) = file(context).baseFile.exists()
    fun forget(context: Context) = file(context).delete()
    fun save(context: Context, samples: List<PhraseSample>) {
        val store = file(context)
        val stream = store.startWrite()
        try {
            val out = DataOutputStream(stream)
            for (sample in samples) {
                out.writeInt(sample.size)
                sample.forEach { frame -> frame.forEach(out::writeFloat) }
            }
            store.finishWrite(stream)
        } catch (e: Exception) {
            store.failWrite(stream)
            throw e
        }
    }

    fun load(context: Context): List<PhraseSample> = runCatching {
        DataInputStream(file(context).openRead().buffered()).use { input ->
            List(2) {
                val size = input.readInt()
                require(size in 12..MAX)
                List(size) { FloatArray(BANDS) { input.readFloat() } }
            }
        }
    }.getOrDefault(emptyList())

    private fun spectrum(pcm: ShortArray): FloatArray {
        val data = DoubleArray(FRAME) { pcm[it] * window[it] }
        val bands = FloatArray(BANDS) { band ->
            var energy = 1.0
            for (bin in 0..2) {
                val c = coefficients[band * 3 + bin]
                var a = 0.0
                var b = 0.0
                for (value in data) {
                    val next = value + c * a - b
                    b = a
                    a = next
                }
                energy += max(0.0, a*a + b*b - c*a*b)
            }
            ln(energy).toFloat()
        }
        val mean = bands.average().toFloat()
        val norm = sqrt(bands.sumOf { (it - mean).toDouble().pow(2) }).coerceAtLeast(0.001)
        return FloatArray(BANDS) { ((bands[it] - mean) / norm).toFloat() }
    }

    // Time alignment lets the same user repeat the phrase at slightly different speeds.
    fun distance(a: PhraseSample, b: PhraseSample): Double {
        if (min(a.size, b.size) < max(a.size, b.size) * 0.60) return 1.0
        var prev = DoubleArray(b.size + 1) { Double.POSITIVE_INFINITY }
        prev[0] = 0.0
        for (frame in a) {
            val row = DoubleArray(b.size + 1) { Double.POSITIVE_INFINITY }
            for (j in b.indices) {
                var dot = 0.0
                for (k in frame.indices) dot += frame[k] * b[j][k]
                row[j + 1] = minOf(prev[j], prev[j + 1] + 0.035, row[j] + 0.035) + (1 - dot)
            }
            prev = row
        }
        return prev.last() / max(a.size, b.size)
    }

    @SuppressLint("MissingPermission")
    suspend fun listen(templates: List<PhraseSample>, enroll: Boolean): PhraseSample? = withContext(Dispatchers.IO) {
        val minimum = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minimum <= 0) return@withContext null
        val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, max(minimum, FRAME * 8))
        try {
            if (mic.state != AudioRecord.STATE_INITIALIZED) return@withContext null
            mic.startRecording()
            val started = SystemClock.elapsedRealtime()
            val pcm = ShortArray(FRAME)
            val frames = mutableListOf<FloatArray>()
            var silence = 0
            var tooLong = false
            var floor = 45.0
            var offset = 0
            while (!enroll || SystemClock.elapsedRealtime() - started < 8000) {
                currentCoroutineContext().ensureActive()
                val count = mic.read(pcm, offset, FRAME - offset)
                if (count <= 0) break
                offset += count
                if (offset < FRAME) continue
                offset = 0
                val rms = sqrt(pcm.sumOf { it.toDouble() * it } / FRAME)
                if (rms > max(85.0, floor * 2.9)) {
                    silence = 0
                    if (frames.size >= MAX) tooLong = true
                    if (!tooLong) frames.add(spectrum(pcm))
                } else {
                    if (frames.isEmpty()) floor = floor * 0.94 + rms * 0.06
                    if (frames.isNotEmpty() && ++silence >= 12) {
                        if (!tooLong && frames.size >= 12 && (enroll || templates.all { distance(frames, it) < 0.16 }))
                            return@withContext frames.toList()
                        frames.clear()
                        tooLong = false
                    }
                }
            }
            null
        } finally {
            try { if (mic.recordingState == AudioRecord.RECORDSTATE_RECORDING) mic.stop() }
            finally { mic.release() }
        }
    }
}
