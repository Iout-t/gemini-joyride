package com.example.geminijoyride

// A speech-to-text engine that gives the app one sentence at a time
interface SpeechInput {
    fun start()
    fun stop()
}
