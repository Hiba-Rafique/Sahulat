package com.example.sahulat.assist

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
import com.example.sahulat.voice.VoiceIntent
import org.junit.Assert.*
import org.junit.Test

class AssistContextTest {
    private val bounds = ScreenBounds(0, 0, 100, 80)
    private val a = ride("ac", "340", AirConditioning.YES)
    private val b = ride("basic", "280", AirConditioning.NO)
    private val c = ride("unknown", "260", AirConditioning.UNKNOWN)

    @Test fun budgetAndAcRequireAnObservedMatchingRide() {
        val preferences = RidePreferences(400, VehiclePreference.CAR, acRequired = true)
        assertEquals(a, cheapestObserved(listOf(a, b, c, a.copy(key = "hidden", targetBounds = null)), preferences))
        assertNull(cheapestObserved(listOf(b, c), preferences))
        assertNull(cheapestObserved(listOf(a.copy(targetBounds = null)), preferences))
        assertNull(cheapestObserved(listOf(a), preferences.copy(budgetPkr = 300)))
        assertNull(cheapestObserved(listOf(a.copy(fare = null)), preferences))
        assertEquals(b, cheapestObserved(listOf(a, b), preferences.copy(acRequired = false), a))
        assertNull(cheapestObserved(listOf(a, b), preferences, a))
    }

    @Test fun differencesUseFreshComparableAmounts() {
        val aFare = requireNotNull(a.fare)
        val bFare = requireNotNull(b.fare)
        assertEquals(60.toBigDecimal(), fareDifference(aFare, bFare))
        assertNull(fareDifference(aFare, bFare.copy(currency = "USD")))
        assertNull(cheapestObserved(listOf(a, b.copy(fare = bFare.copy(currency = "USD"))), RidePreferences()))
    }

    @Test fun changingBudgetOrAcDoesNotResetOtherPreferences() {
        val previous = RidePreferences(400, VehiclePreference.CAR, true)
        assertEquals(RidePreferences(400, VehiclePreference.CAR, false),
            previous.updated(AssistDecision(AssistIntent.RECOMMEND, acRequired = false)))
        assertEquals(RidePreferences(null, VehiclePreference.CAR, true),
            previous.updated(AssistDecision(AssistIntent.RECOMMEND, clearBudget = true)))
        assertEquals(RidePreferences(300, VehiclePreference.CAR, true),
            previous.updated(AssistDecision(AssistIntent.RECOMMEND, budgetPkr = 300)))
    }

    @Test fun spokenAndTypedQueriesShareLocalRoutingAndFallback() {
        assertEquals(VoiceIntent.Goal(GuidanceGoal.CHEAPEST_RIDE), localIntent("I want the cheapest ride"))
        assertTrue(localIntent("Mujhe hospital jana hai") is VoiceIntent.Destination)
        val question = "I have 400 rupees and need an AC car"
        assertEquals(VoiceIntent.Unknown, localIntent(question))
        val result = requireNotNull(offlineDecision(question, AssistMemory()))
        assertEquals(RidePreferences(400, VehiclePreference.CAR, true), RidePreferences().updated(result))
        assertNull(offlineDecision("Why is the sky blue?", AssistMemory()))
    }

    @Test fun rejectStaleOrInvalidTargetsAndRevalidateMemory() {
        val screen = screen(listOf(a.copy(selected = true), b))
        val context = context(screen)
        assertTrue(AssistDecision(AssistIntent.EXPLAIN, target = GuidanceTarget.CURRENT_FARE)
            .grounded(context, "What is this?"))
        assertFalse(AssistDecision(AssistIntent.EXPLAIN, target = GuidanceTarget.FIND_DRIVERS)
            .grounded(context, "What is this?"))
        val decision = AssistDecision(AssistIntent.COMPARE, rides = listOf(a.assistId, b.assistId))
        assertTrue(decision.grounded(context, "Compare these"))
        val hidden = context(screen.copy(options = listOf(a, b.copy(targetBounds = null))))
        assertFalse(decision.grounded(hidden, "Compare these"))
        val memory = AssistMemory(RidePreferences(400), listOf(a.assistId, b.assistId), GuidanceTarget.CURRENT_FARE)
        assertEquals(listOf(a.assistId), memory.onScreen(hidden).recentRides)
        assertEquals(memory.preferences, memory.onScreen(hidden).preferences)
        assertFalse(AssistDecision(AssistIntent.BUDGET, budgetPkr = 999).grounded(context, "I have 400"))
        assertTrue(AssistDecision(AssistIntent.BUDGET, budgetPkr = 400).grounded(context, "میرے پاس ۴۰۰ روپے ہیں"))
    }

    @Test fun screenVersionInputIgnoresCoordinatesButDetectsLiveChanges() {
        val before = screen(listOf(a.copy(selected = true), b))
        assertEquals(context(before), context(before.copy(options = listOf(a.copy(
            selected = true, targetBounds = ScreenBounds(20, 0, 120, 80)), b))))
        assertNotEquals(context(before), context(before.copy(options = listOf(a, b.copy(selected = true)))))
        assertNotEquals(context(before), context(before.copy(options = listOf(a,
            b.copy(fare = Fare(300.toBigDecimal(), "Rs", FareKind.DISPLAYED))))))
    }

    @Test fun privateDetailsCannotPassTheQueryScreen() {
        assertTrue(mayShareQuery("I have 400 rupees. Which car has AC?"))
        assertFalse(mayShareQuery("My phone number is 0300 1234567"))
        assertFalse(mayShareQuery("میں گلی نمبر ۵ میں ہوں"))
        assertFalse(mayShareQuery("Email me at example@example.test"))
        assertFalse(mayShareQuery("Here is the address"))
    }

    private fun ride(key: String, amount: String, ac: AirConditioning) =
        RideOption(key, key, Vehicle.CAR, ac, Fare(amount.toBigDecimal(), "Rs", FareKind.DISPLAYED), false, bounds)

    private fun screen(rides: List<RideOption>) = SemanticScreen(
        controls = mapOf(GuidanceTarget.CURRENT_FARE to ResolvedTarget(GuidanceTarget.CURRENT_FARE, bounds, false)),
        options = rides,
        pickup = "Private test pickup",
        destination = "Private test destination",
        recognition = ScreenRecognition(InDriveScreen.FARE_SELECTION, 10),
    )

    private fun context(screen: SemanticScreen) =
        AssistContext.from(screen, TaskPhase.COMPARE_RIDES, GuidanceGoal.BOOK, AssistanceMode.TEACH)
}
