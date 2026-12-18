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

    @Test fun aSoftPreferenceRanksObservedRidesWithoutBecomingARequirement() {
        val hot = setOf(SoftPreference.COOL)
        val ceiling = RidePreferences(budgetPkr = 300)
        assertEquals(a, recommendedRide(listOf(a, b), RidePreferences(), hot))
        assertEquals(b, recommendedRide(listOf(a, b), ceiling, hot))
        assertEquals(a, recommendedRide(listOf(a), ceiling.copy(budgetFlexible = true), hot))
        assertEquals(b, recommendedRide(listOf(a, b), RidePreferences(), hot + SoftPreference.LOW_PRICE))
        assertEquals(b, recommendedRide(listOf(a.copy(targetBounds = null), b), RidePreferences(), hot))
    }

    @Test fun aRelativeBudgetUsesTheStoredAmountAndWhatIfDoesNotChangeIt() {
        val stored = AssistMemory(preferences = RidePreferences(budgetPkr = 600, budgetFlexible = true))
        val update = JourneyUpdate(TurnKind.PREFERENCE, budgetDelta = 100)
        val decision = AssistDecision(AssistIntent.RECOMMEND, journey = update)
        val committed = stored.preferences.applyRequest(decision.withBudgetChange(stored, "I can add 100"))
        assertEquals(700, committed.budgetPkr)
        assertTrue(committed.budgetFlexible)
        val whatIf = decision.copy(journey = update.copy(hypothetical = true))
            .withBudgetChange(stored, "What if I add 100?")
        assertEquals(700, whatIf.budgetPkr)
        assertEquals(stored.preferences, stored.preferences.applyRequest(whatIf))
        assertEquals(AssistIntent.CLARIFY, decision.withBudgetChange(stored, "I can add 50").intent)
        val local = requireNotNull(contextualBudgetFallback("اگر میں اپنے بجٹ میں ۱۰۰ روپے اور رکھوں تو؟", stored))
        assertEquals(700, local.budgetPkr)
        assertTrue(requireNotNull(local.journey).hypothetical)
        assertNull(contextualBudgetFallback("Raise my budget to 700", stored))
    }

    @Test fun journeySurvivesPageChangesAndKeepsOnlySixSemanticTurns() {
        val trip = JourneyMemory().updated(JourneyUpdate(TurnKind.GOAL, JourneyAction.START, DestinationKind.HOME))
            .observed(TaskPhase.SET_ROUTE, false)
            .updated(JourneyUpdate(TurnKind.CHOICE, confirmDestination = true))
        assertEquals(PendingStep.DESTINATION, trip.pending)
        assertTrue(trip.destinationConfirmed)
        assertFalse(trip.destinationObserved)
        var moved = trip.observed(TaskPhase.COMPARE_RIDES, true)
        repeat(7) { index ->
            moved = moved.remember(AssistDecision(if (index == 0) AssistIntent.GUIDE else AssistIntent.COMPARE),
                InDriveScreen.FARE_SELECTION, listOf(a.assistId, b.assistId), null)
        }
        assertEquals(DestinationKind.HOME, moved.destination)
        assertTrue(moved.destinationObserved)
        assertEquals(PendingStep.RIDE, moved.pending)
        assertEquals(6, moved.history.size)
        assertEquals(AssistIntent.COMPARE, moved.history.first().intent)
        assertFalse(moved.updated(JourneyUpdate(TurnKind.GOAL, destination = DestinationKind.WORK)).destinationConfirmed)
    }

    @Test fun spokenChoiceRequiresAUniqueLiveReference() {
        val compared = AssistMemory(recentRides = listOf(a.assistId, b.assistId), lastRecommendation = a.assistId)
        assertNull(resolveRideChoice(JourneyAction.SELECT_RIDE, emptyList(), compared, listOf(a, b)))
        assertEquals(b, resolveRideChoice(JourneyAction.SELECT_RIDE, listOf(b.assistId), compared, listOf(a, b)))
        assertNull(resolveRideChoice(JourneyAction.SELECT_RIDE, listOf(b.assistId), compared, listOf(a)))
        assertEquals(a, resolveRideChoice(JourneyAction.REJECT_RIDE, emptyList(), compared, listOf(a, b)))
    }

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

    @Test fun recommendationExplainsWhyNoRideMatches() {
        val preference = RidePreferences(300, VehiclePreference.CAR, acRequired = true)
        assertEquals(RideGap(RideGapReason.OVER_BUDGET, a), rideGap(listOf(a, b), preference))
        assertEquals(RideGap(RideGapReason.NO_AC, b), rideGap(listOf(b), preference))
        assertEquals(RideGap(RideGapReason.AC_UNKNOWN, c), rideGap(listOf(c), preference))
        assertEquals(RideGap(RideGapReason.PRICES_MISSING), rideGap(listOf(a.copy(fare = null)), preference))
        assertEquals(RideGap(RideGapReason.NO_VEHICLE),
            rideGap(listOf(b.copy(vehicle = Vehicle.MOTORCYCLE)), preference))
    }

    @Test fun recommendationUsesOnlyVisibleComparablePricesAndTheRequestedRideType() {
        val preferences = RidePreferences(400, VehiclePreference.CAR, acRequired = true)
        val pricierAc = ride("another-ac", "390", AirConditioning.YES)
        assertEquals(RidePriceRank.LOWEST, ridePriceRank(a, listOf(a, b, pricierAc), preferences))
        assertEquals(RidePriceRank.ONLY, ridePriceRank(a, listOf(a, b, pricierAc.copy(targetBounds = null)), preferences))
        assertEquals(RidePriceRank.TIED, ridePriceRank(a, listOf(a, pricierAc.copy(fare = a.fare)), preferences))
        assertEquals(RidePriceRank.UNVERIFIED, ridePriceRank(pricierAc, listOf(a, pricierAc), preferences))
    }

    @Test fun commonWhyQuestionsCanBeExplainedWithoutCallingTheBackend() {
        assertTrue(asksWhyThisRide("Why did you suggest this ride?"))
        assertTrue(asksWhyThisRide("Yeh gari kyun?"))
        assertTrue(asksWhyThisRide("یہ گاڑی کیوں؟"))
        assertFalse(asksWhyThisRide("Why is this ride so expensive?"))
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
        assertTrue(decision.grounded(hidden, "Compare these"))
        val memory = AssistMemory(RidePreferences(400), listOf(a.assistId, b.assistId), GuidanceTarget.CURRENT_FARE)
        assertEquals(listOf(a.assistId, b.assistId), memory.onScreen(hidden).recentRides)
        assertEquals(memory.preferences, memory.onScreen(hidden).preferences)
        assertFalse(AssistDecision(AssistIntent.BUDGET, budgetPkr = 999).grounded(context, "I have 400"))
        assertTrue(AssistDecision(AssistIntent.BUDGET, budgetPkr = 400).grounded(context, "میرے پاس ۴۰۰ روپے ہیں"))
    }

    @Test fun budgetListingConsidersAllObservedRidesRatherThanTheSelectedRide() {
        val options = listOf(
            ride("moto", "118", AirConditioning.NO).copy(vehicle = Vehicle.MOTORCYCLE),
            ride("mini", "289", AirConditioning.NO),
            ride("ride a/c", "347", AirConditioning.YES).copy(targetBounds = null),
            ride("premium", "656", AirConditioning.UNKNOWN).copy(selected = true),
        )
        val screen = screen(options)
        for (query in listOf("600 ka budget hai, options batao.",
            "Which rides can I afford with 600 rupees?", "Mere paas chhe sau rupay hain, options batao.",
            "چھ سو کا بجٹ ہے، سواریاں بتائیں")) {
            val decision = requireNotNull(offlineDecision(query, AssistMemory()))
            assertEquals(AssistIntent.OPTIONS, decision.intent)
            assertEquals(600, decision.budgetPkr)
            val preferences = RidePreferences().updated(decision)
            assertEquals(listOf("moto", "mini", "ride a/c"), matchingRideOptions(screen, preferences).map { it.key })
            assertEquals(listOf("mini", "ride a/c"),
                matchingRideOptions(screen, preferences.copy(vehicle = VehiclePreference.NO_MOTORCYCLE)).map { it.key })
            assertEquals(listOf("ride a/c"), matchingRideOptions(screen, preferences.copy(acRequired = true)).map { it.key })
            assertTrue(matchingRideOptions(screen, preferences.copy(budgetPkr = 100)).isEmpty())
        }
        val explicitAc = requireNotNull(offlineDecision("600 mein AC wali gari mil jayegi?", AssistMemory()))
        assertEquals(600, explicitAc.budgetPkr)
        assertEquals(true, explicitAc.acRequired)
        assertEquals("ride a/c", referencedFare("AC wali kitne ki hai?", screen)?.key)
        assertNull(referencedFare("How much would I save by choosing Mini?", screen))
        assertEquals(SpokenControl.REPEAT, spokenControl("Say that again."))
        val miniSelected = screen(options.map { it.copy(selected = it.key == "mini") })
        assertEquals(listOf("moto", "mini", "ride a/c"),
            matchingRideOptions(miniSelected, RidePreferences(600)).map { it.key })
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
