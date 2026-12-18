package com.example.sahulat.assist

import com.example.sahulat.guidance.GuidanceGoal
import com.example.sahulat.guidance.InDriveScreen
import com.example.sahulat.voice.VoiceIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationPriorityTest {
    @Test fun refreshedFieldsDoNotDismissAHighlightButAConfirmedMoveDoes() {
        val route = TaskPosition(InDriveScreen.ROUTE_SELECTION, null, null, null)
        val filled = route.copy(pickup = "pickup", destination = "destination")
        assertFalse(filled.differsFrom(route))
        assertFalse(route.differsFrom(filled))
        assertTrue(filled.copy(destination = "new destination").differsFrom(filled))
        assertTrue(filled.copy(screen = InDriveScreen.FARE_SELECTION).differsFrom(filled))
    }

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
        assertEquals(VoiceIntent.Next, explicitVoiceAction("کہاں دباؤں؟"))
        assertEquals(VoiceIntent.Goal(GuidanceGoal.BOOK), explicitVoiceAction("سواری کیسے بک کروں؟"))
        assertNull(explicitVoiceAction("What next if the driver says no?"))
        assertNull(initialVoiceGoal("Why is the cheapest ride so cheap?"))
        assertNull(initialVoiceGoal("What if I want an AC car and have a tight budget?"))
    }

    @Test fun cheapCarRequestsStartAffordableCarGuidance() {
        val goal = VoiceIntent.Goal(GuidanceGoal.AFFORDABLE_CAR)
        assertEquals(goal, initialVoiceGoal("I want a cheap car"))
        assertEquals(goal, initialVoiceGoal("I need an affordable car."))
        assertEquals(goal, initialVoiceGoal("Mujhe sasti gaari chahiye"))
        assertEquals(goal, initialVoiceGoal("مجھے سستی گاڑی چاہیے۔"))
        assertEquals(goal, initialVoiceGoal("آئی وانٹ اے چیپ کار۔"))
        assertEquals(goal, initialVoiceGoal("میں ایک سستی گاڑی چاہتی ہوں۔"))
        assertNull(initialVoiceGoal("Is this car cheap?"))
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
