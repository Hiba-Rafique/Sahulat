package com.example.sahulat.assist

import com.example.sahulat.guidance.Fare
import com.example.sahulat.guidance.FareKind
import org.junit.Assert.*
import org.junit.Test

class PassengerAnnouncementsTest {
    private val announcements = PassengerAnnouncements()
    private val first = DriverOffer("first", Fare(520.toBigDecimal(), "PKR", FareKind.DISPLAYED), 5)
    private val second = DriverOffer("second", Fare(610.toBigDecimal(), "PKR", FareKind.DISPLAYED), 2)

    private fun offers(vararg values: DriverOffer, at: Long = 1_000, now: Long = 1_100, budget: Int? = null) =
        announcements.next(PassengerStage.OFFERS, TripObservation(1, at, TripStage.OFFERS, values.toList()), now,
            RidePreferences(budgetPkr = budget), emptySet())

    @Test
    fun rapidOffersReplacePendingDetailsAndUnchangedOffersStayQuiet() {
        val pending = requireNotNull(offers(first))
        val combined = requireNotNull(offers(first, second))
        assertEquals(pending.key, combined.key)
        assertEquals(listOf(first, second), combined.changed)
        assertEquals(second, combined.quickest)
        assertNull(combined.recommendation)
        announcements.announced(combined)
        assertNull(offers(second, first))
        assertNull(offers(first))
        assertNull(offers(first, second))
    }

    @Test
    fun removedOrExpiredOffersCannotBeAnnounced() {
        val pending = requireNotNull(offers(first))
        assertEquals(listOf(first), pending.offers)
        assertTrue(requireNotNull(offers()).offers.isEmpty())
        assertTrue(requireNotNull(offers(first, now = 8_000)).offers.isEmpty())
        val current = requireNotNull(offers(second))
        announcements.announced(current)
        assertNull(offers(second))
    }

    @Test
    fun recommendsWithinBudgetAndOnlyRepeatsMeaningfulChanges() {
        val result = requireNotNull(offers(first, second, budget = 550))
        assertEquals(first, result.recommendation)
        announcements.announced(result)
        assertNull(offers(first.copy(pickupMinutes = 4), second, budget = 550))
        val cheaper = first.copy(fare = first.fare?.copy(amount = 490.toBigDecimal()))
        assertEquals(listOf(cheaper), offers(cheaper, second, budget = 550)?.changed)
    }

    @Test
    fun announcementsFollowRideStagesAndCanStartAgainAfterStop() {
        for (stage in listOf(PassengerStage.PAYMENT, PassengerStage.SEARCHING, PassengerStage.ASSIGNED,
            PassengerStage.ARRIVED, PassengerStage.ACTIVE, PassengerStage.COMPLETED)) {
            val item = requireNotNull(announcements.next(stage, null, 1_100, RidePreferences(), emptySet()))
            assertTrue(item.introduction)
            announcements.announced(item)
            assertNull(announcements.next(stage, null, 1_150, RidePreferences(), emptySet()))
        }
        announcements.reset()
        assertNotNull(announcements.next(PassengerStage.SEARCHING, null, 1_200, RidePreferences(), emptySet()))
        assertEquals(SpokenControl.STOP_SPEAKING, spokenControl("Bas karo"))
        assertEquals(SpokenControl.STOP_SPEAKING, spokenControl("بس کرو"))
        assertEquals(SpokenControl.PAUSE, spokenControl("Zara ruko"))
        assertEquals(SpokenControl.PAUSE, spokenControl("ذرا رکیں"))
        assertEquals(SpokenControl.END, spokenControl("Let me do it myself"))
    }

    @Test
    fun pickupRefreshDoesNotRepeatVehicleOrReactToOneMinuteUpdates() {
        val assigned = DriverPickupFacts(ScreenTopic.APPROACHING, 8, "White Example Sedan", null)
        fun next(stage: PassengerStage, facts: DriverPickupFacts) = announcements.next(
            stage, null, 1_100, RidePreferences(), emptySet(), pickup = facts,
        )
        val initial = requireNotNull(next(PassengerStage.APPROACHING, assigned))
        assertTrue(initial.sayVehicle)
        announcements.announced(initial)
        assertNull(next(PassengerStage.APPROACHING, assigned.copy(minutes = 7)))
        assertFalse(requireNotNull(next(PassengerStage.APPROACHING, assigned.copy(minutes = 4))).sayVehicle)
        val arrival = requireNotNull(next(PassengerStage.ARRIVED, assigned.copy(status = ScreenTopic.ARRIVED, minutes = null)))
        assertTrue(arrival.introduction)
        assertFalse(arrival.sayVehicle)
    }

    @Test
    fun rideStatusRequiresUnambiguousLiveEvidence() {
        fun evidence(vararg topics: ScreenTopic) = ScreenEvidence(1, 1_000, "fixture", topics.map {
            ScreenEvidenceItem(it.name, it.name, EvidenceRole.TEXT, it, true, false, null, null, false)
        })
        assertEquals(PassengerStage.ARRIVED, passengerStage(null, evidence(ScreenTopic.ARRIVED)))
        assertEquals(PassengerStage.ACTIVE, passengerStage(null, evidence(ScreenTopic.ACTIVE)))
        assertEquals(PassengerStage.COMPLETED, passengerStage(null, evidence(ScreenTopic.COMPLETED)))
        assertNull(passengerStage(null, evidence(ScreenTopic.ACTIVE, ScreenTopic.COMPLETED)))
        assertNull(passengerStage(TripStage.SEARCHING, evidence(ScreenTopic.CANCEL_CONFIRM)))
    }
}
