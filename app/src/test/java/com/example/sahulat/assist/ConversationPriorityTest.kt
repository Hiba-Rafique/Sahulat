package com.example.sahulat.assist

import com.example.sahulat.voice.VoiceIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationPriorityTest {
    @Test fun taskActionsCannotInterruptListeningThinkingOrSpeech() {
        val priority = ConversationPriority()
        priority.begin()
        assertTrue(priority.holdsGuidance)
        assertFalse(priority.onTaskAction(speechPlaying = false))
        priority.answered()
        assertFalse(priority.onTaskAction(speechPlaying = true))
        assertTrue(priority.holdsGuidance)
        assertTrue(priority.onTaskAction(speechPlaying = false))
        assertFalse(priority.holdsGuidance)
    }

    @Test fun explicitNextReleasesGuidanceButFollowupsKeepPriority() {
        val priority = ConversationPriority()
        priority.begin()
        priority.answered()
        priority.begin()
        assertFalse(priority.onTaskAction(speechPlaying = false))
        priority.resumeGuidance()
        assertFalse(priority.holdsGuidance)
        assertEquals(VoiceIntent.Next, explicitVoiceAction("Achha, ab kahan dabana hai?"))
        assertNull(explicitVoiceAction("What next if the driver says no?"))
        assertNull(initialVoiceGoal("Why is the cheapest ride so cheap?"))
        assertNull(initialVoiceGoal("What if I want an AC car and have a tight budget?"))
    }

    @Test fun modelProseCannotSupplyAnUnverifiedFareOrPrivateDetails() {
        assertTrue(safeExplanation("A lower offer may take longer to get accepted."))
        assertFalse(safeExplanation("It's 400 rupees."))
        assertFalse(safeExplanation("۴۰۰ روپے۔"))
        assertFalse(safeExplanation("Go to this street."))
    }

    @Test fun questionsAndHypotheticalsPreserveSavedRidePreferences() {
        val preferences = RidePreferences(600, VehiclePreference.CAR, acRequired = true)
        val unrelatedUpdate = AssistDecision(AssistIntent.ANSWER, vehicle = VehiclePreference.ANY, acRequired = false)
        assertEquals(preferences, preferences.applyRequest(unrelatedUpdate))
        val hypothetical = AssistDecision(AssistIntent.RECOMMEND, acRequired = false, considerWithoutAc = true)
        assertEquals(preferences, preferences.applyRequest(hypothetical))
        assertFalse(preferences.applyRequest(AssistDecision(AssistIntent.PREFERENCES, acRequired = false)).acRequired)
    }
}
