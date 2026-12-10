package com.example.sahulat.guidance

import com.example.sahulat.accessibility.ScreenBounds
import com.example.sahulat.voice.VoiceIntent
import com.example.sahulat.voice.followVoiceRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuidanceSessionTest {
    private val home = step(TaskPhase.SET_ROUTE, GuidanceTarget.DESTINATION)
    private val route = step(TaskPhase.ENTER_DESTINATION, GuidanceTarget.TO)
    private val fare = step(TaskPhase.REVIEW_RIDE, GuidanceTarget.CURRENT_FARE)
    private val unknown = TaskPlan(TaskPhase.WAITING)

    @Test
    fun followsScreensAndDoesNotEmphasizeMovementOrBriefMissingTargets() {
        val session = GuidanceSession()
        assertNull(session.cueFor(home))
        session.startOrResume()
        assertTrue(requireNotNull(session.cueFor(home)).isNewStep)
        assertTrue(requireNotNull(session.cueFor(route)).isNewStep)

        val moved = step(TaskPhase.ENTER_DESTINATION, GuidanceTarget.TO, ScreenBounds(20, 30, 70, 90))
        val move = requireNotNull(session.cueFor(moved))
        assertEquals(moved.target, move.target)
        assertFalse(move.isNewStep)
        assertNull(session.cueFor(unknown))
        assertFalse(requireNotNull(session.cueFor(route)).isNewStep)
        assertEquals(GuidanceCue(requireNotNull(fare.target), isNewStep = true), session.cueFor(fare))
        assertTrue(requireNotNull(session.cueFor(route)).isNewStep)
    }

    @Test
    fun resumesAfterReturningButKeepsManualPauseUntilRequested() {
        val session = GuidanceSession()
        session.startOrResume()
        session.cueFor(home)
        session.suspend()
        assertEquals(GuidanceStatus.SUSPENDED, session.status)
        assertNull(session.cueFor(route))
        session.enterInDrive()
        assertTrue(requireNotNull(session.cueFor(route)).isNewStep)

        session.pause()
        session.suspend()
        session.enterInDrive()
        assertEquals(GuidanceStatus.PAUSED, session.status)
        assertNull(session.cueFor(fare))
        session.startOrResume()
        assertTrue(requireNotNull(session.cueFor(fare)).isNewStep)
    }

    @Test
    fun clearingSuppressesTheCurrentStepAndEndingPreventsFurtherCues() {
        val session = GuidanceSession()
        session.startOrResume()
        session.cueFor(home)
        session.dismissCurrentStep()
        assertNull(session.cueFor(home))
        assertNull(session.cueFor(unknown))
        assertNull(session.cueFor(home))
        assertTrue(requireNotNull(session.cueFor(route)).isNewStep)

        session.end()
        session.enterInDrive()
        assertEquals(GuidanceStatus.IDLE, session.status)
        assertNull(session.cueFor(fare))
    }

    @Test
    fun assistModeWaitsForARequestOnEachNewStepAndKeepsTheGoal() {
        val session = GuidanceSession()
        session.selectGoal(GuidanceGoal.AC_CAR)
        session.selectMode(AssistanceMode.ASSIST)
        session.startOrResume()
        assertTrue(requireNotNull(session.cueFor(home)).isNewStep)
        assertNull(session.cueFor(route))
        session.requestAssistance()
        assertTrue(requireNotNull(session.cueFor(route)).isNewStep)
        session.suspend()
        session.enterInDrive()
        assertNull(session.cueFor(route))
        assertEquals(GuidanceGoal.AC_CAR, session.goal)
        session.selectMode(AssistanceMode.TEACH)
        assertTrue(requireNotNull(session.cueFor(fare)).isNewStep)
    }

    @Test
    fun aSpokenJourneyStartsOnHomeAndContinuesEvenInAssistMode() {
        val starts = listOf(VoiceIntent.Destination("Hospital"), VoiceIntent.Fare, VoiceIntent.Review, VoiceIntent.Next,
            VoiceIntent.Goal(GuidanceGoal.AC_CAR), VoiceIntent.Goal(GuidanceGoal.CHEAPEST_RIDE))
        for (intent in starts) {
            val session = GuidanceSession()
            session.selectMode(AssistanceMode.ASSIST)
            session.followVoiceRequest(intent, beforeFare = true)
            assertEquals(GuidanceStatus.ACTIVE, session.status)
            assertTrue(requireNotNull(session.cueFor(home)).isNewStep)
            assertTrue(requireNotNull(session.cueFor(route)).isNewStep)
            assertTrue(requireNotNull(session.cueFor(fare)).isNewStep)
            session.end()
            session.startOrResume()
            assertTrue(requireNotNull(session.cueFor(home)).isNewStep)
            assertNull(session.cueFor(route))
        }
    }

    @Test
    fun aNewSpokenGoalResumesPausedGuidance() {
        val session = GuidanceSession()
        session.selectMode(AssistanceMode.ASSIST)
        session.startOrResume()
        session.pause()
        session.followVoiceRequest(VoiceIntent.Goal(GuidanceGoal.CHEAPEST_RIDE), beforeFare = true)
        assertEquals(GuidanceStatus.ACTIVE, session.status)
        assertEquals(GuidanceGoal.CHEAPEST_RIDE, session.goal)
        assertTrue(requireNotNull(session.cueFor(home)).isNewStep)
        assertTrue(requireNotNull(session.cueFor(route)).isNewStep)
        assertTrue(requireNotNull(session.cueFor(fare)).isNewStep)
    }

    @Test
    fun aQuestionAboutTheVisibleFareDoesNotStartAGuidedJourney() {
        val session = GuidanceSession()
        session.followVoiceRequest(VoiceIntent.Fare, beforeFare = false)
        assertEquals(GuidanceStatus.IDLE, session.status)
        assertNull(session.cueFor(fare))
    }

    private fun step(
        phase: TaskPhase,
        target: GuidanceTarget,
        bounds: ScreenBounds = ScreenBounds(10, 20, 50, 70),
    ): TaskPlan {
        val resolved = ResolvedTarget(target, bounds, isFocused = false)
        return TaskPlan(phase, resolved)
    }
}
