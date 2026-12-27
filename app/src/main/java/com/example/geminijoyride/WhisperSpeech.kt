package com.example.geminijoyride

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

// OpenAI Whisper (tiny.en) running on the phone through whisper.cpp. No audio leaves the device.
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

    // whisper.cpp reads real files, so copy the model out of the APK once
    private fun modelFile(name: String): String {
        val target = File(context.noBackupFilesDir, name)
        if (!target.exists()) {
            val part = File(target.path + ".part")
            context.assets.open("whisper/$name").use { input -> part.outputStream().use { input.copyTo(it) } }
            check(part.renameTo(target)) { "could not save the model" }
        }
        return target.path
    }

    @SuppressLint("MissingPermission")
    private fun listen() {
        onStatus("Loading Whisper")
        val engine = WhisperNative.load(modelFile("ggml-tiny.en-q5_1.bin"), modelFile("ggml-silero-v5.1.2.bin"))
        check(engine != 0L) { "the model did not load" }
        val decoder = Executors.newSingleThreadExecutor()
        val threads = minOf(4, Runtime.getRuntime().availableProcessors())
        var mic: AudioRecord? = null
        try {
            val minSize = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val input = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minSize, 64000))
            mic = input
            check(input.state == AudioRecord.STATE_INITIALIZED) { "microphone unavailable" }
            input.startRecording()
            if (running) onStatus("Listening")
            val detector = SentenceDetector { WhisperNative.speechProbability(engine, it) }
            val buffer = ShortArray(1600)
            while (running) {
                val read = input.read(buffer, 0, buffer.size)
                check(read >= 0) { "microphone stopped" }
                if (isBusy()) {
                    detector.reset()
                    continue
                }
                val samples = detector.add(FloatArray(read) { buffer[it] / 32768F }) ?: continue
                decoder.execute {
                    if (!running) return@execute
                    val text = String(WhisperNative.transcribe(engine, samples, threads), Charsets.UTF_8).trim()
                    // Whisper marks noise as [BLANK_AUDIO], (music) and similar
                    val noise = text.startsWith("[") || text.startsWith("(")
                    if (running && text.isNotEmpty() && !noise) onText(text)
                }
            }
        } finally {
            mic?.release()
            decoder.shutdown()
            // Free the models only when nothing is still using them
            if (decoder.awaitTermination(30, TimeUnit.SECONDS)) WhisperNative.free(engine)
        }
    }
}
