package com.echotalk.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Streams PCM16 mono chunks to the speaker with AudioTrack (used by the
 * Realtime WebSocket voice chat, where audio arrives in small deltas instead
 * of a complete file).
 *
 * [interrupt] drops everything queued and flushes the track — that's the
 * local half of barge-in: the user starts talking, we stop playing the
 * model's previous reply immediately.
 */
class PcmPlayer(private val sampleRate: Int = 24000) {

    private var track: AudioTrack? = null
    private var worker: Thread? = null
    private val queue = LinkedBlockingQueue<ByteArray>()

    @Volatile private var running = false

    fun start() {
        if (running) return
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val bufSize = maxOf(minBuf * 2, sampleRate / 2 * 2) // at least ~0.5 s worth
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        if (t.state != AudioTrack.STATE_INITIALIZED) {
            t.release()
            throw IllegalStateException("AudioTrack failed to initialize")
        }
        t.play()
        track = t
        queue.clear()
        running = true
        worker = Thread {
            while (running) {
                val chunk = try {
                    queue.poll(100, TimeUnit.MILLISECONDS)
                } catch (e: InterruptedException) {
                    break
                } ?: continue
                try {
                    t.write(chunk, 0, chunk.size)
                } catch (e: Exception) {
                    Log.w(TAG, "write failed", e)
                }
            }
        }.also { it.start() }
    }

    /** Queue a PCM16 mono chunk for playback. */
    fun write(pcm: ByteArray) {
        if (running && pcm.isNotEmpty()) queue.offer(pcm)
    }

    /** Barge-in: drop queued audio and flush what's already buffered. */
    fun interrupt() {
        queue.clear()
        runCatching {
            track?.pause()
            track?.flush()
            track?.play()
        }
    }

    fun stop() {
        running = false
        queue.clear()
        worker?.join(500)
        worker = null
        runCatching { track?.pause() }
        runCatching { track?.flush() }
        runCatching { track?.release() }
        track = null
    }

    private companion object {
        const val TAG = "PcmPlayer"
    }
}
