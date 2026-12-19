package com.example.sahulat.assist

import com.example.sahulat.guidance.InDriveScreen

internal data class TaskPosition(
    val screen: InDriveScreen, val pickup: String?, val destination: String?, val ride: String?,
) {
    fun differsFrom(previous: TaskPosition) = screen != previous.screen ||
        changed(pickup, previous.pickup) || changed(destination, previous.destination) || changed(ride, previous.ride)

    private fun changed(current: String?, previous: String?) =
        current != null && previous != null && current != previous
}

internal class ConversationPriority {
    private enum class Phase { IDLE, WAITING, ANSWER }

    private var phase = Phase.IDLE
    val holdsGuidance get() = phase != Phase.IDLE
    val answering get() = phase == Phase.ANSWER
    val waiting get() = phase == Phase.WAITING

    fun begin() { phase = Phase.WAITING }
    fun answered() { phase = Phase.ANSWER }
    fun resumeGuidance() { phase = Phase.IDLE }

    fun onTaskAction(speechPlaying: Boolean): Boolean {
        if (phase != Phase.ANSWER || speechPlaying) return false
        resumeGuidance()
        return true
    }
}
