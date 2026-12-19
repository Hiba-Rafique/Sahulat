package com.example.sahulat.assist

import com.example.sahulat.guidance.AssistanceMode
import com.example.sahulat.guidance.GuidanceGoal
import com.example.sahulat.guidance.GuidanceTarget
import com.example.sahulat.guidance.InDriveScreen
import com.example.sahulat.guidance.TaskPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConversationReplyTest {
    private val screen = AssistContext(InDriveScreen.HOME, TaskPhase.SET_ROUTE, GuidanceGoal.BOOK,
        AssistanceMode.ASSIST, setOf(GuidanceTarget.DESTINATION), null, emptyList(), null, null, null)

    @Test fun preservesAPlainAnswerAfterTheUserMovesToAnotherScreen() {
        val text = "It is okay to take your time. Which part is confusing?"
        val original = AssistDecision(AssistIntent.EXPLAIN, target = GuidanceTarget.DESTINATION, explanation = text)
        val latest = screen.copy(screen = InDriveScreen.UNKNOWN, controls = emptySet())
        assertEquals(AssistDecision(AssistIntent.ANSWER, explanation = text),
            original.forLiveScreen(screen, latest, changedPosition = true))
    }

    @Test fun stripsDisappearedControlsAndRejectsStaleActionsWithoutProse() {
        val location = AssistDecision(AssistIntent.EXPLAIN, target = GuidanceTarget.DESTINATION,
            explanation = "That field is for choosing where you want to go.")
        assertNull(location.forLiveScreen(screen, screen.copy(controls = emptySet()), changedPosition = false)?.target)
        assertNull(location.copy(explanation = null)
            .forLiveScreen(screen, screen.copy(screen = InDriveScreen.ROUTE_SELECTION), changedPosition = true))
    }

    @Test fun keepsBoundedNonPrivateHistoryAcrossScreenChanges() {
        var memory = AssistMemory()
        for (question in listOf("Can you help?", "This is new to me.", "What is it for?", "Why does it matter?",
            "What would you suggest?")) {
            memory = memory.rememberTurn(question, "We can go through it together.")
        }
        val moved = memory.onScreen(screen.copy(screen = InDriveScreen.ROUTE_SELECTION))
        assertEquals(4, moved.turns.size)
        assertEquals("This is new to me.", moved.turns.first().question)
        assertEquals(moved, moved.rememberTurn("My phone number is 03001234567", "Thanks for telling me."))
    }
}
