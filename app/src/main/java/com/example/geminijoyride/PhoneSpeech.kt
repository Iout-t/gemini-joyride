package com.example.geminijoyride

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

// Android's own speech-to-text, listening again after every sentence
class PhoneSpeech(
    private val context: Context,
    private val isBusy: () -> Boolean,
    private val onText: (String) -> Unit,
    private val onProblem: (String) -> Unit
) : RecognitionListener, SpeechInput {
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var active = false
    private var failures = 0
    private val listen = Runnable { listenNow() }

    override fun start() {
        main.post {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                onProblem("No speech recognition on this phone. Choose another voice option.")
                return@post
            }
            active = true
            recognizer = SpeechRecognizer.createSpeechRecognizer(context).also { it.setRecognitionListener(this) }
            listenNow()
        }
    }

    override fun stop() {
        active = false
        main.post {
            main.removeCallbacks(listen)
            recognizer?.destroy()
            recognizer = null
        }
    }

    private fun listenNow() {
        if (!active) return
        if (isBusy()) return again(300)
        recognizer?.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN"))
    }

    private fun again(delayMs: Long) {
        main.removeCallbacks(listen)
        if (active) main.postDelayed(listen, delayMs)
    }

    override fun onResults(results: Bundle) {
        if (!active) return
        failures = 0
        val text = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
        if (!text.isNullOrBlank() && !isBusy()) onText(text)
        again(150)
    }

    override fun onError(error: Int) {
        if (!active) return
        if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) return again(150)
        if (++failures < 5) return again(1000)
        active = false
        onProblem("Phone speech recognition failed (error $error). Choose another voice option.")
    }

    override fun onReadyForSpeech(params: Bundle?) {}
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}
    override fun onPartialResults(partialResults: Bundle?) {}
    override fun onEvent(eventType: Int, params: Bundle?) {}
}
