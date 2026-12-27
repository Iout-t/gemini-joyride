package com.example.geminijoyride

// The bridge to whisper.cpp (app/src/main/cpp)
object WhisperNative {
    init {
        System.loadLibrary("joyride_whisper")
    }

    external fun load(model: String, vadModel: String): Long
    external fun speechProbability(engine: Long, samples: FloatArray): Float
    external fun transcribe(engine: Long, samples: FloatArray, threads: Int): ByteArray
    external fun free(engine: Long)
}
