package com.example.sahulat.assist

internal class ConversationPriority {
    private enum class Phase { IDLE, WAITING, ANSWER }

    private var phase = Phase.IDLE
    val holdsGuidance get() = phase != Phase.IDLE

    fun begin() { phase = Phase.WAITING }
    fun answered() { phase = Phase.ANSWER }
    fun resumeGuidance() { phase = Phase.IDLE }

    fun onTaskAction(speechPlaying: Boolean): Boolean {
        if (phase != Phase.ANSWER || speechPlaying) return false
        resumeGuidance()
        return true
    }
}
