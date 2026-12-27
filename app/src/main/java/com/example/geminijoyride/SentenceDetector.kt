package com.example.geminijoyride

// Cuts the microphone stream (100 ms blocks) into sentences, using Silero's speech probability
class SentenceDetector(private val probability: (FloatArray) -> Float) {
    private var recent = FloatArray(8000) // last 0.5 s, for the detector
    private val before = ArrayDeque<FloatArray>() // kept so the first word is not cut off
    private val sentence = ArrayList<FloatArray>()
    private var speaking = false
    private var voiced = 0
    private var quiet = 0

    fun reset() {
        recent = FloatArray(8000)
        before.clear()
        sentence.clear()
        speaking = false
        voiced = 0
        quiet = 0
    }

    // Returns a whole sentence once the speaker pauses, otherwise null
    fun add(block: FloatArray): FloatArray? {
        recent.copyInto(recent, 0, block.size)
        block.copyInto(recent, recent.size - block.size)
        val p = probability(recent)
        if (!speaking) {
            before.addLast(block)
            if (before.size > 6) before.removeFirst()
            if (p < 0.5f) return null
            speaking = true
            sentence.addAll(before)
            before.clear()
            voiced = 1
            return null
        }
        sentence.add(block)
        if (p >= 0.35f) {
            voiced++
            quiet = 0
        } else quiet++
        if (quiet < 7 && sentence.size < 200) return null // 0.7 s pause or 20 s limit
        val result = if (voiced >= 2) FloatArray(sentence.sumOf { it.size }).also { all ->
            var at = 0
            sentence.forEach { it.copyInto(all, at); at += it.size }
        } else null
        reset()
        return result
    }
}
