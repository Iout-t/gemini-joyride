package com.example.geminijoyride

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

// OpenAI Whisper (base.en) running on the phone through sherpa-onnx. No audio leaves the device.
class WhisperSpeech(
    private val context: Context,
    private val isBusy: () -> Boolean,
    private val onText: (String) -> Unit,
    private val onStatus: (String) -> Unit
) : SpeechInput {
    @Volatile private var running = false

    override fun start() {
        running = true
        thread(name = "whisper") {
            try {
                listen()
            } catch (e: Throwable) {
                if (running) onStatus("Whisper failed: ${e.message}. Choose another voice option.")
            }
        }
    }

    override fun stop() {
        running = false
    }

    @SuppressLint("MissingPermission")
    private fun listen() {
        onStatus("Loading Whisper")
        val recognizer = OfflineRecognizer(context.assets, OfflineRecognizerConfig(
            modelConfig = OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = "whisper/encoder.onnx", decoder = "whisper/decoder.onnx",
                    language = "en", task = "transcribe"),
                tokens = "whisper/tokens.txt",
                modelType = "whisper",
                numThreads = minOf(4, Runtime.getRuntime().availableProcessors())
            )
        ))
        val vad = Vad(context.assets, VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = "whisper/silero_vad.onnx", threshold = 0.4F, minSilenceDuration = 0.6F,
                minSpeechDuration = 0.2F, windowSize = 512, maxSpeechDuration = 20F),
            sampleRate = 16000
        ))
        val decoder = Executors.newSingleThreadExecutor()
        val minSize = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minSize, 32000))
        try {
            check(mic.state == AudioRecord.STATE_INITIALIZED) { "microphone unavailable" }
            mic.startRecording()
            if (running) onStatus("Listening")
            val buffer = ShortArray(512)
            var wasBusy = false
            while (running) {
                val read = mic.read(buffer, 0, buffer.size)
                check(read >= 0) { "microphone stopped" }
                if (isBusy()) {
                    wasBusy = true
                    continue
                }
                if (wasBusy) {
                    vad.reset()
                    wasBusy = false
                }
                vad.acceptWaveform(FloatArray(read) { buffer[it] / 32768F })
                while (!vad.empty()) {
                    val samples = vad.front().samples
                    vad.pop()
                    decoder.execute {
                        if (!running) return@execute
                        val stream = recognizer.createStream()
                        try {
                            stream.acceptWaveform(samples, 16000)
                            recognizer.decode(stream)
                            val text = recognizer.getResult(stream).text.trim()
                            val noise = text.startsWith("[") || text.startsWith("(")
                            if (running && text.isNotEmpty() && !noise) onText(text)
                        } finally {
                            stream.release()
                        }
                    }
                }
            }
        } finally {
            mic.release()
            decoder.shutdown()
            try {
                decoder.awaitTermination(30, TimeUnit.SECONDS)
            } finally {
                recognizer.release()
                vad.release()
            }
        }
    }
}
