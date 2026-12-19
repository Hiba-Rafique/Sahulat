package com.example.sahulat.assist

import android.content.Context
import com.example.sahulat.R
import com.example.sahulat.guidance.GuidanceExplanations
import kotlin.math.abs

internal enum class PassengerStage {
    PAYMENT, SEARCHING, OFFERS, ASSIGNED, APPROACHING, ARRIVED, ACTIVE, CANCELLED, COMPLETED,
}

internal data class PassengerAnnouncement(
    val stage: PassengerStage,
    val sequence: Long,
    val introduction: Boolean,
    val offers: List<DriverOffer> = emptyList(),
    val changed: List<DriverOffer> = emptyList(),
    val recommendation: DriverOffer? = null,
    val quickest: DriverOffer? = null,
    val budget: Int? = null,
    val pickup: DriverPickupFacts? = null,
    val sayVehicle: Boolean = false,
    val sayPickupFare: Boolean = false,
    val topics: Set<ScreenTopic> = emptySet(),
    val fare: Int? = null,
) {
    val key get() = stage to sequence

    fun render(context: Context): String = buildList {
        if (introduction) add(context.getString(when (stage) {
            PassengerStage.PAYMENT -> R.string.proactive_payment
            PassengerStage.SEARCHING -> R.string.proactive_searching
            PassengerStage.OFFERS -> if (offers.isEmpty()) R.string.driver_offers_unreadable else R.string.proactive_offers
            PassengerStage.ASSIGNED, PassengerStage.APPROACHING -> R.string.proactive_assigned
            PassengerStage.ARRIVED -> R.string.proactive_arrived
            PassengerStage.ACTIVE -> R.string.proactive_active
            PassengerStage.CANCELLED -> R.string.screen_status_cancelled
            PassengerStage.COMPLETED -> R.string.proactive_completed
        }))
        fun fareOf(offer: DriverOffer?) = offer?.fare?.let { GuidanceExplanations.formatFare(context, it) }
        if (stage == PassengerStage.OFFERS && offers.isNotEmpty()) {
            val focus = recommendation ?: changed.singleOrNull() ?: offers.singleOrNull()
            if (changed.size > 1 && focus == null) add(context.getString(R.string.proactive_offer_count, changed.size))
            val cost = fareOf(focus)
            if (cost != null && focus?.pickupMinutes != null) {
                val inBudget = budget != null && focus.fare?.let { it.isRupees && it.amount <= budget.toBigDecimal() } == true
                add(context.getString(if (inBudget) R.string.proactive_offer_budget else R.string.proactive_offer_detail,
                    cost, focus.pickupMinutes))
            } else if (cost != null) add(context.getString(R.string.proactive_offer_fare, cost))
            if (focus == null && offers.size > 1) {
                val prices = offers.mapNotNull { it.fare }
                if (prices.map { if (it.isRupees) "PKR" else it.currency }.distinct().size == 1) {
                    prices.minByOrNull { it.amount }?.let {
                        add(context.getString(R.string.proactive_lowest, GuidanceExplanations.formatFare(context, it)))
                    }
                }
                quickest?.pickupMinutes?.let { add(context.getString(R.string.proactive_quickest, it)) }
            }
        }
        if (stage in setOf(PassengerStage.ASSIGNED, PassengerStage.APPROACHING, PassengerStage.ARRIVED)) {
            if (stage != PassengerStage.ARRIVED) pickup?.minutes?.let { add(context.getString(R.string.driver_pickup_minutes, it)) }
            if (sayVehicle) pickup?.car?.let { add(context.getString(R.string.driver_car_model, it)) }
            if (sayVehicle) add(context.getString(R.string.proactive_check_car))
            if (sayPickupFare) pickup?.fare?.let { add(context.getString(R.string.screen_observed_fare, it)) }
            if (introduction && ScreenTopic.CONTACT in topics) add(context.getString(R.string.proactive_contact))
        }
        if (stage == PassengerStage.ACTIVE) {
            if (ScreenTopic.DESTINATION in topics) add(context.getString(R.string.proactive_destination))
            if (ScreenTopic.SHARE in topics) add(context.getString(R.string.proactive_share))
        }
        if (stage == PassengerStage.COMPLETED) {
            fare?.let { add(context.getString(R.string.screen_observed_fare, it)) }
            if (ScreenTopic.PAYMENT in topics) add(context.getString(R.string.proactive_review_payment))
            if (ScreenTopic.RATING in topics) add(context.getString(R.string.proactive_rating))
        }
        if (stage in setOf(PassengerStage.ACTIVE, PassengerStage.COMPLETED) && ScreenTopic.SUPPORT in topics) {
            add(context.getString(R.string.proactive_support))
        }
    }.joinToString(" ")
}

internal class PassengerAnnouncements {
    private var announcedStage: PassengerStage? = null
    private var sequence = 0L
    private val announcedOffers = linkedMapOf<String, DriverOffer>()
    private var announcedPickup: DriverPickupFacts? = null

    fun next(
        stage: PassengerStage, operation: TripObservation?, now: Long,
        preferences: RidePreferences, priorities: Set<SoftPreference>,
        pickup: DriverPickupFacts? = null, topics: Set<ScreenTopic> = emptySet(), fare: Int? = null,
        preferCheapest: Boolean = false,
    ): PassengerAnnouncement? {
        val entering = stage != announcedStage
        val live = operation?.liveOffers(now).orEmpty()
        val changed = live.filter { current ->
            val previous = announcedOffers[current.id] ?: return@filter true
            val first = previous.pickupMinutes
            val second = current.pickupMinutes
            current.fare != previous.fare || second != null && (first == null || abs(first - second) >= 2)
        }
        val newCar = pickup?.car != null && announcedPickup?.car != pickup.car
        val previousEta = announcedPickup?.minutes
        val newEta = pickup?.minutes?.let { previousEta == null || abs(it - previousEta) >= 3 } == true
        val newFare = pickup?.fare != null && announcedPickup?.fare != pickup.fare
        val pickupChanged = newCar || newEta || newFare
        if (!entering && changed.isEmpty() && !pickupChanged) return null
        val budget = preferences.budgetPkr
        val explicitPreference = preferCheapest || budget != null || preferences.vehicle != VehiclePreference.ANY ||
            preferences.acRequired || priorities.any { it in setOf(SoftPreference.FAST_PICKUP, SoftPreference.COMFORT, SoftPreference.COOL) }
        val recommendation = operation?.takeIf { explicitPreference && live.isNotEmpty() }?.let {
            DriverOfferComparison.recommend(it, preferences, priorities, now).offer
        }
        val quickest = live.filter { it.pickupMinutes != null }.minByOrNull { requireNotNull(it.pickupMinutes) }
        return PassengerAnnouncement(stage, sequence, entering, live, changed, recommendation, quickest, budget,
            pickup, newCar, newFare, topics, fare)
    }

    fun announced(message: PassengerAnnouncement) {
        if (message.sequence != sequence) return
        announcedStage = message.stage
        sequence++
        message.changed.forEach { announcedOffers[it.id] = it }
        while (announcedOffers.size > 32) announcedOffers.remove(announcedOffers.keys.first())
        message.pickup?.let { pickup ->
            announcedPickup = pickup.copy(car = pickup.car ?: announcedPickup?.car,
                minutes = pickup.minutes ?: announcedPickup?.minutes, fare = pickup.fare ?: announcedPickup?.fare)
        }
    }

    fun reset() {
        announcedStage = null
        announcedOffers.clear()
        announcedPickup = null
        sequence++
    }
}

internal fun passengerStage(driver: TripStage?, evidence: ScreenEvidence?): PassengerStage? {
    val topics = evidence?.items?.mapNotNull { it.topic }?.toSet().orEmpty()
    if (topics.any { it == ScreenTopic.CANCEL_REASON || it == ScreenTopic.CANCEL_CONFIRM }) return null
    if (driver == TripStage.OFFERS) return PassengerStage.OFFERS
    if (driver == TripStage.SEARCHING) return PassengerStage.SEARCHING
    return topics.mapNotNull {
        when (it) {
            ScreenTopic.ASSIGNED -> PassengerStage.ASSIGNED
            ScreenTopic.APPROACHING -> PassengerStage.APPROACHING
            ScreenTopic.ARRIVED -> PassengerStage.ARRIVED
            ScreenTopic.ACTIVE -> PassengerStage.ACTIVE
            ScreenTopic.CANCELLED -> PassengerStage.CANCELLED
            ScreenTopic.COMPLETED -> PassengerStage.COMPLETED
            else -> null
        }
    }.singleOrNull()
}
