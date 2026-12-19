package com.example.sahulat.assist

import com.example.sahulat.R
import com.example.sahulat.accessibility.ScreenBounds
import com.example.sahulat.guidance.AirConditioning
import com.example.sahulat.guidance.AssistanceMode
import com.example.sahulat.guidance.Fare
import com.example.sahulat.guidance.FareKind
import com.example.sahulat.guidance.GuidanceGoal
import com.example.sahulat.guidance.GuidanceTarget
import com.example.sahulat.guidance.InDriveScreen
import com.example.sahulat.guidance.ResolvedTarget
import com.example.sahulat.guidance.RideOption
import com.example.sahulat.guidance.ScreenRecognition
import com.example.sahulat.guidance.SemanticScreen
import com.example.sahulat.guidance.TaskPhase
import com.example.sahulat.guidance.Vehicle
import com.example.sahulat.voice.VoiceLanguage
import com.example.sahulat.voice.VoiceLanguageMode
import com.example.sahulat.voice.responseLanguage
import org.junit.Assert.*
import org.junit.Test

class PendingQuestionTest {
    private val bounds = ScreenBounds(0, 300, 200, 400)
    private val home = SemanticScreen(emptyMap(), recognition = ScreenRecognition(InDriveScreen.HOME, 100))
    private val mini = RideOption("mini", "Mini", Vehicle.CAR, AirConditioning.NO, null, true, bounds)
    private val bike = RideOption("moto", "Moto", Vehicle.MOTORCYCLE, AirConditioning.NO, null, false, bounds)
    private val fares = home.copy(options = listOf(mini, bike), recognition = ScreenRecognition(InDriveScreen.FARE_SELECTION, 100))

    @Test
    fun allVisibleRideOptionsIncludeUnpricedAndNonMatchingVehicles() {
        val screen = fares.copy(options = fares.options + bike.copy(key = "hidden", targetBounds = null))
        val memory = AssistMemory(preferences = RidePreferences(vehicle = VehiclePreference.CAR))
        val question = screenQuestion("Show all visible ride options", screen)!!
        assertTrue(question.allVisibleOptions)
        val result = answer(question, screen, memory, AssistanceMode.ASSIST, { "" }, { "" })
        assertEquals(listOf(mini.assistId, bike.assistId), result.references)
        assertNull(result.target)
        assertFalse(screenQuestion("Show all ride options under 600 rupees", screen)!!.allVisibleOptions)
    }

    @Test
    fun reviewDoesNotPointToRequestWhenConfirmedPreferencesConflict() {
        val offer = Fare(600.toBigDecimal(), "PKR", FareKind.CURRENT)
        val request = ResolvedTarget(GuidanceTarget.FIND_DRIVERS, bounds, false)
        val screen = fares.copy(
            pickup = "Sample pickup", destination = "Sample destination", currentFare = offer,
            options = listOf(bike.copy(selected = true, fare = offer)),
            controls = mapOf(GuidanceTarget.FIND_DRIVERS to request),
        )
        assertEquals(request, screen.reviewedRequestTarget())
        assertNull(screen.reviewedRequestTarget(RidePreferences(vehicle = VehiclePreference.CAR)))
        assertNull(screen.reviewedRequestTarget(RidePreferences(budgetPkr = 500)))
        assertEquals(request, screen.reviewedRequestTarget(RidePreferences(budgetPkr = 500, budgetFlexible = true)))
        assertNull(screen.reviewedRequestTarget(requiresCash = true))
        assertNull(screen.copy(destination = null).reviewedRequestTarget())
    }

    @Test
    fun budgetPromptSurvivesAChangeOfScreenAndResumesTheQuestionAsked() {
        val question = AssistDecision(AssistIntent.BUDGET)
        val prompt = answer(question, fares, AssistMemory(), AssistanceMode.ASSIST, { "" }, { "" })
        val pending = PendingQuestion.ride(prompt.clarification!!, question.intent, null, emptyList())!!
        val memory = AssistMemory().awaiting(pending)
        val captured = AssistContext.from(fares, TaskPhase.COMPARE_RIDES, GuidanceGoal.BOOK, AssistanceMode.ASSIST)
        val moved = memory.onScreen(captured)
        assertEquals(Clarification.BUDGET, moved.clarification)
        val result = moved.pendingQuestion!!.resolve("600 rupees", fares) as FollowUpAnswer.Decision
        assertEquals(AssistIntent.BUDGET, result.decision.intent)
        assertEquals(600, result.decision.budgetPkr)
        val oral = pending.resolve("six hundred", fares) as FollowUpAnswer.Decision
        assertEquals(600, oral.decision.budgetPkr)
        assertEquals(10000, (pending.resolve("10,000", fares) as FollowUpAnswer.Decision).decision.budgetPkr)
        assertEquals(FollowUpAnswer.Repeat, pending.resolve("yes", fares))
    }

    @Test
    fun oneWordAnswersFillThePreferenceThatWasRequested() {
        val vehicle = PendingQuestion(FollowUpKind.VEHICLE)
        assertEquals(VehiclePreference.CAR, (vehicle.resolve("a car", fares) as FollowUpAnswer.Decision).decision.vehicle)
        assertEquals(VehiclePreference.MOTORCYCLE, (vehicle.resolve("bike please", fares) as FollowUpAnswer.Decision).decision.vehicle)
        val ac = PendingQuestion(FollowUpKind.AC)
        assertEquals(true, (ac.resolve("ہاں", fares) as FollowUpAnswer.Decision).decision.acRequired)
        assertEquals(false, (ac.resolve("no thanks", fares) as FollowUpAnswer.Decision).decision.acRequired)
        assertNull(ac.resolve("How much is the current fare?", fares))
    }

    @Test
    fun familyRidePromptMakesTheFollowUpAContinuingJourney() {
        val step = passengerConversation("I want a ride for my mother")!!
        assertEquals(FollowUpKind.RIDE_PRIORITY, step.followUp)
        val pending = PendingQuestion(step.followUp!!, step.message)
        val car = pending.resolve("a car please", home) as FollowUpAnswer.Decision
        assertEquals(VehiclePreference.CAR, car.decision.vehicle)
        assertEquals(JourneyAction.CONTINUE, car.decision.journey?.action)
        val cheaper = pending.resolve("low fare", home) as FollowUpAnswer.Decision
        assertEquals(GuidanceGoal.CHEAPEST_RIDE, cheaper.decision.goal)
        assertEquals(FollowUpAnswer.Repeat, pending.resolve("yes", home))
    }

    @Test
    fun clarificationUsesOnlyRideReferencesThatAreStillVisible() {
        val pending = PendingQuestion(FollowUpKind.REFERENCE, action = JourneyAction.SELECT_RIDE,
            rideIds = listOf(bike.assistId, mini.assistId))
        val chosen = pending.resolve("the second one", fares) as FollowUpAnswer.Decision
        assertEquals(listOf(mini.assistId), chosen.decision.rides)
        assertEquals(JourneyAction.SELECT_RIDE, chosen.decision.journey?.action)
        assertEquals(FollowUpAnswer.Repeat, pending.resolve("the second one", fares.copy(options = listOf(bike))))
        val controls = home.copy(controls = mapOf(GuidanceTarget.PAYMENT to
            ResolvedTarget(GuidanceTarget.PAYMENT, bounds, false)))
        val named = PendingQuestion(FollowUpKind.REFERENCE).resolve("Payment", controls) as FollowUpAnswer.Decision
        assertEquals(GuidanceTarget.PAYMENT, named.decision.target)
    }

    @Test
    fun destinationAndLostItemRepliesAreHandledWithoutUploadingThem() {
        val greeting = passengerConversation("Hi how are you")!!
        val destination = PendingQuestion(greeting.followUp!!, greeting.message)
        val answer = destination.resolve("University", home) as FollowUpAnswer.Decision
        assertEquals("University", answer.destinationName)
        assertEquals(DestinationKind.UNIVERSITY, answer.decision.journey?.destination)
        assertNull(destination.resolve("Where is dark mode?", home))
        assertEquals(FollowUpAnswer.LostItem(true), PendingQuestion(FollowUpKind.LOST_ITEM,
            R.string.trip_confirm_lost_item).resolve("Yes please", home))
        assertEquals(FollowUpAnswer.LostItem(false), PendingQuestion(FollowUpKind.LOST_ITEM).resolve("no thanks", home))
    }

    @Test
    fun switchingLanguagesKeepsTheBudgetPromptAndPreferences() {
        val question = PendingQuestion(FollowUpKind.BUDGET)
        val memory = AssistMemory(preferences = RidePreferences(vehicle = VehiclePreference.CAR, acRequired = true))
            .awaiting(question)
        val reply = "۶۰۰ روپے"
        assertEquals(VoiceLanguage.URDU, responseLanguage(reply, VoiceLanguage.ENGLISH, VoiceLanguageMode.AUTOMATIC))
        val decision = (memory.pendingQuestion!!.resolve(reply, fares) as FollowUpAnswer.Decision).decision
        assertEquals(RidePreferences(600, VehiclePreference.CAR, acRequired = true), memory.preferences.applyRequest(decision))
        val next = offlineDecision("No bike please", memory)!!
        assertEquals(VehiclePreference.NO_MOTORCYCLE, next.vehicle)
        assertNull(next.budgetPkr)
    }
}
