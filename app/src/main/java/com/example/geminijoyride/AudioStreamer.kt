package com.example.geminijoyride

import android.annotation.SuppressLint
import android.media.*
import android.media.audiofx.AcousticEchoCanceler
import android.util.Base64
import java.util.concurrent.Executors
import kotlin.concurrent.thread

class AudioStreamer(private val onSilence: () -> Unit, private val onPcmChunk: (String) -> Unit) {
    private var record: AudioRecord? = null
    private var track: AudioTrack? = null
    private var echo: AcousticEchoCanceler? = null
    private var recorder: Thread? = null
    private val player = Executors.newSingleThreadExecutor()
    @Volatile private var running = false
    @Volatile private var generation = 0
    @Volatile private var playingUntil = 0L

    val isPlaying get() = System.currentTimeMillis() < playingUntil + 300

    @SuppressLint("MissingPermission")
    @Synchronized
    fun start(recordMic: Boolean = true) {
        if (running) return
        val outSize = AudioTrack.getMinBufferSize(24000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(24000)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(outSize.coerceAtLeast(9600))
            .build().apply { play() }
        running = true
        if (recordMic) startMic()
    }

    @SuppressLint("MissingPermission")
    private fun startMic() {
        val inSize = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val input = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, 16000,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, inSize.coerceAtLeast(6400))
        if (input.state != AudioRecord.STATE_INITIALIZED) {
            input.release()
            return
        }
        if (AcousticEchoCanceler.isAvailable()) {
            echo = AcousticEchoCanceler.create(input.audioSessionId)?.apply { enabled = true }
        }
        record = input
        input.startRecording()
        recorder = thread {
            // Every 40 ms chunk is sent. A volume filter here was clipping words.
            val buffer = ByteArray(1280)
            while (running) {
                val read = input.read(buffer, 0, buffer.size)
                if (read < 0) break
                if (read > 0) onPcmChunk(Base64.encodeToString(buffer, 0, read, Base64.NO_WRAP))
            }
        }
    }

    fun play(base64Audio: String) {
        if (!running) return
        val bytes = Base64.decode(base64Audio, Base64.DEFAULT)
        val current = generation
        // 24 kHz 16-bit mono is 48 bytes per millisecond
        playingUntil = maxOf(playingUntil, System.currentTimeMillis()) + bytes.size / 48
        player.execute { if (running && current == generation) track?.write(bytes, 0, bytes.size) }
    }

    // User talked over the model: drop queued speech
    fun interrupt() {
        generation++
        playingUntil = 0
        track?.apply { pause(); flush(); play() }
    }

    @Synchronized
    fun stop() {
        running = false
        try {
            record?.stop()
        } finally {
            recorder?.join(500)
            record?.release()
            record = null
            echo?.release()
            echo = null
            try {
                track?.pause()
                track?.flush()
            } finally {
                player.shutdown()
                player.awaitTermination(500, java.util.concurrent.TimeUnit.MILLISECONDS)
                track?.release()
                track = null
            }
        }
    }
}
