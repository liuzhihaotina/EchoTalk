package com.echotalk.audio

import android.Manifest
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.annotation.RequiresPermission
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

/**
 * Continuous 16 kHz mono PCM16 mic capture that hands each chunk to a
 * callback (used by the Realtime WebSocket voice chat, which wants a live
 * stream rather than a finished WAV file).
 */
class PcmStreamRecorder {

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private var recorder: AudioRecord? = null
    private var worker: Thread? = null

    @Volatile private var running = false

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun start(onChunk: (ByteArray) -> Unit) {
        if (running) return
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL, ENCODING)
        if (minBuf == AudioRecord.ERROR || minBuf == AudioRecord.ERROR_BAD_VALUE) {
            throw IllegalStateException("Cannot determine AudioRecord buffer size")
        }
        val rec = AudioRecord(
            SOURCE,
            SAMPLE_RATE,
            CHANNEL,
            ENCODING,
            maxOf(minBuf * 4, CHUNK_BYTES * 4),
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            throw IllegalStateException("AudioRecord failed to initialize")
        }
        recorder = rec
        running = true
        rec.startRecording()
        worker = Thread {
            val buf = ByteArray(CHUNK_BYTES)
            while (running) {
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) continue
                updateAmplitude(buf, n)
                onChunk(buf.copyOf(n))
            }
        }.also { it.start() }
    }

    fun stop() {
        if (!running && recorder == null) return
        running = false
        worker?.join(500)
        worker = null
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        _amplitude.value = 0f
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
        /** 100 ms of 16 kHz mono PCM16 — one WebSocket append message. */
        private const val CHUNK_BYTES = 3200
        private const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
        private const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
        private const val SOURCE = MediaRecorder.AudioSource.MIC
    }
}
