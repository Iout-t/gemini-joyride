package com.example.geminijoyride

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.sqrt

class AudioStreamer(
    private val onPcmChunk: (String) -> Unit,
    private val onVoiceLevel: (Float) -> Unit = {}
) {
    private val inputSampleRate = 16000
    private val outputSampleRate = 24000
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var recordJob: Job? = null

    @Volatile
    var isMuted: Boolean = false

    @SuppressLint("MissingPermission")
    fun start(scope: CoroutineScope) {
        val minBufSize = AudioRecord.getMinBufferSize(
            inputSampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(3200)

        audioRecord = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            inputSampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBufSize
        )

        val outBufSize = AudioTrack.getMinBufferSize(
            outputSampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4800)

        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(outputSampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(outBufSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        audioTrack?.play()
        audioRecord?.startRecording()

        recordJob = scope.launch(Dispatchers.IO) {
            val buffer = ByteArray(3200)
            while (audioRecord?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                val read = audioRecord?.read(buffer, 0, buffer.size) ?: -1
                if (read > 0 && !isMuted) {
                    val base64 = Base64.encodeToString(buffer, 0, read, Base64.NO_WRAP)
                    onPcmChunk(base64)

                    var sum = 0.0
                    var i = 0
                    while (i + 1 < read) {
                        val sample = ((buffer[i + 1].toInt() shl 8) or (buffer[i].toInt() and 0xFF)).toShort()
                        sum += sample * sample
                        i += 2
                    }
                    val rms = sqrt(sum / (read / 2.0)).toFloat() / Short.MAX_VALUE
                    onVoiceLevel(rms.coerceIn(0f, 1f))
                } else {
                    onVoiceLevel(0f)
                }
            }
        }
    }

    fun playPcm24k(base64Audio: String) {
        val bytes = Base64.decode(base64Audio, Base64.DEFAULT)
        audioTrack?.write(bytes, 0, bytes.size)
    }

    fun stop() {
        recordJob?.cancel()
        recordJob = null
        audioRecord?.stop()
        audioRecord?.release()
        audioRecord = null
        audioTrack?.stop()
        audioTrack?.release()
        audioTrack = null
    }
}
