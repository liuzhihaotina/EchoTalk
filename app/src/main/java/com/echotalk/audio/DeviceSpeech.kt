package com.echotalk.audio

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Uses the device's built-in speech recognition (no network needed on most devices).
 * Does NOT produce a WAV file; just returns the recognized text.
 */
class DeviceAsr(private val context: Context) {

    suspend fun recognize(): String = withContext(Dispatchers.Main) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            throw UnsupportedOperationException("Device speech recognition not available")
        }

        suspendCancellableCoroutine { cont ->
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.ENGLISH.toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            }

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}

                override fun onError(error: Int) {
                    recognizer.destroy()
                    if (cont.isActive) {
                        cont.resumeWithException(Exception("Recognition error code $error"))
                    }
                }

                override fun onResults(results: Bundle?) {
                    recognizer.destroy()
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = matches?.firstOrNull().orEmpty()
                    if (cont.isActive) cont.resume(text)
                }

                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            cont.invokeOnCancellation { recognizer.cancel(); recognizer.destroy() }
            recognizer.startListening(intent)
        }
    }
}

/**
 * Uses the device's built-in text-to-speech engine.
 * Assumes TTS is already initialized by the caller.
 */
class DeviceTts(context: Context) {

    private var tts: TextToSpeech? = null
    private var ready = false

    init {
        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.US
                ready = true
            }
        }
    }

    suspend fun speak(text: String): Unit = withContext(Dispatchers.Main) {
        if (!ready) throw IllegalStateException("Device TTS engine is not ready yet")
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "echotalk")
        Unit
    }

    fun shutdown() {
        tts?.shutdown()
        tts = null
    }
}
