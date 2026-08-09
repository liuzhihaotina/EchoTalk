package com.echotalk.audio

import android.Manifest
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.annotation.RequiresPermission
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/**
 * Records from the mic into a WAV file at 16kHz mono PCM16.
 * Emits amplitude on [amplitude] so the UI can visualize speech.
 */
class WavRecorder {
    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private var recorder: AudioRecord? = null
    private var recording = false
    private var worker: Thread? = null
    private val buffer = ByteArrayOutputStream()

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun start() {
        if (recording) return
        buffer.reset()

        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL, ENCODING)
        if (minBuffer == AudioRecord.ERROR || minBuffer == AudioRecord.ERROR_BAD_VALUE) {
            throw IllegalStateException("Cannot determine AudioRecord buffer size")
        }

        val rec = AudioRecord(SOURCE, SAMPLE_RATE, CHANNEL, ENCODING, minBuffer * 4)
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            throw IllegalStateException("AudioRecord failed to initialize")
        }

        recorder = rec
        recording = true
        rec.startRecording()

        worker = Thread {
            val chunk = ByteArray(minBuffer)
            while (recording) {
                val n = rec.read(chunk, 0, chunk.size)
                if (n <= 0) continue
                synchronized(buffer) { buffer.write(chunk, 0, n) }
                updateAmplitude(chunk, n)
            }
        }.also { it.start() }
    }

    suspend fun stop(outFile: File) = withContext(Dispatchers.IO) {
        recording = false
        worker?.join(500)
        worker = null
        runCatching { recorder?.stop() }
        recorder?.release()
        recorder = null
        _amplitude.value = 0f

        val pcm = synchronized(buffer) {
            val b = buffer.toByteArray()
            buffer.reset()
            b
        }

        writeWav(outFile, pcm, SAMPLE_RATE, 1, 16)
    }

    /** Abandon the current recording without producing a file. */
    fun cancel() {
        recording = false
        worker?.join(500)
        worker = null
        runCatching { recorder?.stop() }
        recorder?.release()
        recorder = null
        _amplitude.value = 0f
        synchronized(buffer) { buffer.reset() }
    }

    private fun updateAmplitude(buf: ByteArray, n: Int) {
        var maxAmp = 0
        var i = 0
        while (i + 1 < n) {
            val s = ((buf[i + 1].toInt() shl 8) or (buf[i].toInt() and 0xFF)).toShort()
            maxAmp = maxOf(maxAmp, abs(s.toInt()))
            i += 2
        }
        _amplitude.value = maxAmp / 32768f
    }

    companion object {
        const val SAMPLE_RATE = 16000
        private const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
        private const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
        // Changed from VOICE_RECOGNITION to MIC for better sensitivity.
        // VOICE_RECOGNITION applies AGC/noise suppression that can make recordings too quiet.
        private const val SOURCE = MediaRecorder.AudioSource.MIC
    }
}

/** Writes a WAV header + PCM16 data. */
fun writeWav(file: File, pcm: ByteArray, sampleRate: Int, channels: Int, bitsPerSample: Int) {
    val dataSize = pcm.size
    val byteRate = sampleRate * channels * (bitsPerSample / 8)

    FileOutputStream(file).use { out ->
        // RIFF header
        out.write("RIFF".toByteArray())
        out.writeLE32(36 + dataSize)
        out.write("WAVE".toByteArray())

        // fmt chunk
        out.write("fmt ".toByteArray())
        out.writeLE32(16)                         // chunk size
        out.writeLE16(1)                          // PCM
        out.writeLE16(channels)
        out.writeLE32(sampleRate)
        out.writeLE32(byteRate)
        out.writeLE16(channels * (bitsPerSample / 8)) // block align
        out.writeLE16(bitsPerSample)

        // data chunk
        out.write("data".toByteArray())
        out.writeLE32(dataSize)
        out.write(pcm)
    }
}

private fun java.io.OutputStream.writeLE16(v: Int) {
    write(v and 0xFF)
    write((v shr 8) and 0xFF)
}

private fun java.io.OutputStream.writeLE32(v: Int) {
    write(v and 0xFF)
    write((v shr 8) and 0xFF)
    write((v shr 16) and 0xFF)
    write((v shr 24) and 0xFF)
}

/** Writes a WAV header + PCM16 data into a byte array. */
fun wavBytes(pcm: ByteArray, sampleRate: Int, channels: Int = 1, bitsPerSample: Int = 16): ByteArray {
    val out = ByteArrayOutputStream(44 + pcm.size)
    val byteRate = sampleRate * channels * (bitsPerSample / 8)
    out.write("RIFF".toByteArray())
    out.writeLE32(36 + pcm.size)
    out.write("WAVE".toByteArray())
    out.write("fmt ".toByteArray())
    out.writeLE32(16)
    out.writeLE16(1)
    out.writeLE16(channels)
    out.writeLE32(sampleRate)
    out.writeLE32(byteRate)
    out.writeLE16(channels * (bitsPerSample / 8))
    out.writeLE16(bitsPerSample)
    out.write("data".toByteArray())
    out.writeLE32(pcm.size)
    out.write(pcm)
    return out.toByteArray()
}

/**
 * Providers differ: some return a complete WAV/MP3 container, others return bare PCM16.
 * MediaPlayer needs a container, so wrap raw PCM in a WAV header.
 *
 * @param assumedPcmSampleRate sample rate to assume when the bytes are bare PCM.
 *        Qwen-Omni style endpoints emit 24000 Hz mono.
 */
fun ensurePlayableAudio(bytes: ByteArray, assumedPcmSampleRate: Int = 24000): ByteArray {
    if (bytes.size < 4) return bytes
    fun ascii(offset: Int, s: String): Boolean =
        bytes.size >= offset + s.length &&
            s.indices.all { bytes[offset + it].toInt().toChar() == s[it] }

    val hasContainer = ascii(0, "RIFF") ||        // wav
        ascii(0, "ID3") ||                        // mp3 with tag
        ascii(0, "OggS") ||                       // ogg / opus
        ascii(0, "fLaC") ||                       // flac
        ascii(4, "ftyp") ||                       // m4a / aac
        (bytes[0].toInt() and 0xFF) == 0xFF && (bytes[1].toInt() and 0xE0) == 0xE0 // raw mp3 frame

    return if (hasContainer) bytes else wavBytes(bytes, assumedPcmSampleRate)
}

