package com.echotalk.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Plays audio bytes. Tracks which message id is speaking so the UI can highlight it.
 * Failures are swallowed and reported through [lastError] rather than crashing playback.
 */
class AudioPlayer(private val context: Context) {

    private val _playingId = MutableStateFlow<String?>(null)
    val playingId: StateFlow<String?> = _playingId.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private var player: MediaPlayer? = null

    suspend fun play(messageId: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        stop()
        if (bytes.isEmpty()) return@withContext

        try {
            val file = File(context.cacheDir, "play_$messageId.audio")
            file.writeBytes(bytes)

            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    if (_playingId.value == messageId) _playingId.value = null
                    runCatching { it.release() }
                    if (player === it) player = null
                    file.delete()
                }
                setOnErrorListener { p, what, extra ->
                    Log.w(TAG, "MediaPlayer error what=$what extra=$extra")
                    if (_playingId.value == messageId) _playingId.value = null
                    _lastError.value = "Cannot play this audio (code $what)."
                    runCatching { p.release() }
                    if (player === p) player = null
                    file.delete()
                    true
                }
                prepare()
            }
            player = mp
            _playingId.value = messageId
            mp.start()
        } catch (e: Exception) {
            Log.w(TAG, "play failed", e)
            _playingId.value = null
            _lastError.value = "Cannot play audio: ${e.message}"
        }
    }

    fun stop() {
        runCatching { player?.release() }
        player = null
        _playingId.value = null
    }

    fun clearError() {
        _lastError.value = null
    }

    private companion object {
        const val TAG = "AudioPlayer"
    }
}
