package com.example.sahulat.assist

import com.example.sahulat.guidance.AirConditioning
import com.example.sahulat.guidance.Fare
import com.example.sahulat.guidance.FareKind
import com.example.sahulat.guidance.Vehicle
import com.example.sahulat.accessibility.ScreenBounds
import com.example.sahulat.accessibility.ScreenNode
import com.example.sahulat.accessibility.ScreenSnapshot
import org.junit.Assert.*
import org.junit.Test

class DriverOffersTest {
    // Synthetic offers exercise association and freshness without assuming a live hierarchy.
    private val affordable = offer("a", 550, 8, "4.2")
    private val quicker = offer("b", 600, 3, "4.6")
    private val observation = TripObservation(1, 1000, TripStage.OFFERS, listOf(affordable, quicker))

    @Test
    fun offerCardsKeepTheirOwnFareEtaAndRatingAndIgnoreCancellationSheet() {
        val area = ScreenBounds(0, 0, 720, 1600)
        fun node(text: String? = null, parent: Int? = null) =
            ScreenNode(text, null, null, area, false, false, true, false, parent, null, true, false)
        val rows = listOf(node("Choose a driver"), node(), node("PKR450 7 min", 1), node("★ 4.7 50 rides", 1),
            node("Accept", 1), node("Decline", 1), node(), node("PKR540", 6), node("3 min", 6),
            node("★ 4.9 120 rides", 6), node("Accept", 6), node("Decline", 6))
        val screen = ScreenSnapshot(1, 1000, rows, area)
        assertEquals(TripStage.OFFERS, DriverOfferScreen.stage(screen, area))
        assertEquals(TripStage.SEARCHING, DriverOfferScreen.stage(screen.copy(nodes = listOf(node("Waiting for responses"))), area))
        assertNull(DriverOfferScreen.stage(screen.copy(nodes = rows + node("Cancel your request?")), area))
        val offers = requireNotNull(DriverOfferScreen.read(screen, area)).offers
        assertEquals(listOf(450, 540), offers.map { it.fare?.amount?.toInt() })
        assertEquals(listOf(7, 3), offers.map { it.pickupMinutes })
        assertEquals(listOf("4.7", "4.9"), offers.map { it.rating?.toPlainString() })
        assertNull(DriverOfferScreen.read(screen.copy(nodes = rows + node("Why do you want to cancel?")), area))
        assertNull(DriverOfferScreen.read(screen.copy(nodes = rows.drop(1).map { it.copy(parentIndex = null) }), area))
    }

    @Test
    fun equalPickupEstimatesFavorLowerComparableFare() {
        val sameEta = affordable.copy(pickupMinutes = quicker.pickupMinutes)
        val result = DriverOfferComparison.recommend(observation.copy(offers = listOf(quicker, sameEta)),
            RidePreferences(), emptySet(), 1200, OfferPriority.FASTEST_PICKUP)
        assertEquals(sameEta, result.offer)
    }

    @Test
    fun budgetAndPickupPreferencesProduceGroundedTradeOffs() {
        val cheapest = DriverOfferComparison.recommend(observation, RidePreferences(), emptySet(), 1200)
        assertEquals(affordable, cheapest.offer)
        assertEquals(50.toBigDecimal(), cheapest.tradeoff?.extraFare)
        assertEquals(-5, cheapest.tradeoff?.extraPickupMinutes)
        val hurried = DriverOfferComparison.recommend(observation, RidePreferences(), setOf(SoftPreference.FAST_PICKUP), 1200)
        assertEquals(quicker, hurried.offer)
        val constrained = DriverOfferComparison.recommend(
            observation, RidePreferences(budgetPkr = 550), setOf(SoftPreference.FAST_PICKUP), 1200,
        )
        assertEquals(affordable, constrained.offer)
        assertNull(constrained.tradeoff)
    }

    @Test
    fun missingRequiredFactsDoNotPassAsConfirmedMatches() {
        val requirement = RidePreferences(600, VehiclePreference.CAR, acRequired = true)
        val uncertain = observation.copy(offers = listOf(affordable.copy(airConditioning = AirConditioning.UNKNOWN)))
        assertEquals(OfferGap.REQUIREMENTS_UNKNOWN,
            DriverOfferComparison.recommend(uncertain, requirement, emptySet(), 1200).gap)
        val rejected = observation.copy(offers = listOf(affordable.copy(vehicle = Vehicle.MOTORCYCLE)))
        assertEquals(OfferGap.NO_MATCH, DriverOfferComparison.recommend(rejected, requirement, emptySet(), 1200).gap)
    }

    @Test
    fun mixedCurrenciesAreNotRankedAndRatingUsesOnlyObservedValues() {
        val mixed = observation.copy(offers = listOf(affordable, quicker.copy(fare = Fare(5.toBigDecimal(), "USD", FareKind.DISPLAYED))))
        assertEquals(OfferGap.CURRENCIES_DIFFER, DriverOfferComparison.recommend(mixed, RidePreferences(), emptySet(), 1200).gap)
        val byRating = DriverOfferComparison.recommend(observation, RidePreferences(), emptySet(), 1200,
            OfferPriority.HIGHEST_RATING)
        assertEquals(quicker, byRating.offer)
    }

    @Test
    fun updatesInvalidateRecommendationsEvenWhenAnOfferKeepsItsId() {
        val answer = DriverOfferComparison.recommend(observation, RidePreferences(), emptySet(), 1200)
        assertEquals(affordable.target, answer.liveTarget(observation, 1200))
        val newFare = observation.copy(observedAt = 1300, offers = listOf(
            affordable.copy(fare = Fare(680.toBigDecimal(), "PKR", FareKind.DISPLAYED)), quicker,
        ))
        assertNull(answer.liveTarget(newFare, 1300))
        assertEquals(quicker, DriverOfferComparison.recommend(newFare, RidePreferences(), emptySet(), 1300).offer)
        assertNull(answer.liveTarget(observation.copy(offers = listOf(quicker)), 1300))
        assertNull(answer.liveTarget(observation.copy(stage = TripStage.ASSIGNED), 1300))
        assertNull(answer.liveTarget(observation, 6500))
        assertEquals(newFare, newFare.updatedWith(observation))
    }

    private fun offer(id: String, amount: Int, eta: Int, rating: String) =
        DriverOffer(id, Fare(amount.toBigDecimal(), "PKR", FareKind.DISPLAYED), eta, rating.toBigDecimal(),
            vehicle = Vehicle.CAR, airConditioning = AirConditioning.YES, target = "synthetic-$id")
}
