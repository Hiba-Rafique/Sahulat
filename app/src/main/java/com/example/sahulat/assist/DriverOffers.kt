package com.example.sahulat.assist

import com.example.sahulat.accessibility.ScreenBounds
import com.example.sahulat.guidance.AirConditioning
import com.example.sahulat.guidance.Fare
import com.example.sahulat.guidance.Vehicle
import java.math.BigDecimal

internal enum class TripStage {
    UNKNOWN, SEARCHING, OFFERS, ASSIGNED, APPROACHING, ARRIVED, ACTIVE, CANCELLED, COMPLETED,
}

internal data class DriverOffer(
    val id: String,
    val fare: Fare?,
    val pickupMinutes: Int? = null,
    val rating: BigDecimal? = null,
    val completedTrips: Int? = null,
    val vehicle: Vehicle = Vehicle.UNKNOWN,
    val airConditioning: AirConditioning = AirConditioning.UNKNOWN,
    val comfortable: Boolean? = null,
    val available: Boolean = true,
    val selected: Boolean = false,
    val target: String? = null,
    val cardBounds: ScreenBounds? = null,
)

internal data class TripObservation(
    val windowId: Int,
    val observedAt: Long,
    val stage: TripStage,
    val offers: List<DriverOffer> = emptyList(),
) {
    fun fresh(now: Long) = now - observedAt in 0..MAX_OFFER_AGE_MS

    fun updatedWith(next: TripObservation): TripObservation =
        if (next.observedAt < observedAt) this else next

    fun liveOffers(now: Long): List<DriverOffer> {
        if (stage != TripStage.OFFERS || !fresh(now)) return emptyList()
        val counts = offers.groupingBy { it.id }.eachCount()
        return offers.filter { it.available && it.id.isNotBlank() && counts[it.id] == 1 }
    }

    private companion object { const val MAX_OFFER_AGE_MS = 5_000L }
}

internal enum class OfferPriority { LOWEST_FARE, FASTEST_PICKUP, HIGHEST_RATING, BALANCED }
internal enum class OfferGap { NO_LIVE_OFFERS, REQUIREMENTS_UNKNOWN, NO_MATCH, COMPARISON_MISSING, CURRENCIES_DIFFER }

internal data class DriverTradeoff(
    val alternative: DriverOffer,
    val extraFare: BigDecimal?,
    val extraPickupMinutes: Int?,
)

internal data class DriverRecommendation(
    val observation: TripObservation,
    val offer: DriverOffer? = null,
    val tradeoff: DriverTradeoff? = null,
    val gap: OfferGap? = null,
    val incomplete: Boolean = false,
) {
    fun liveTarget(current: TripObservation, now: Long): String? {
        val suggested = offer ?: return null
        if (current.windowId != observation.windowId || !current.fresh(now) ||
            !observation.fresh(now) || current.observedAt < observation.observedAt
        ) return null
        val live = current.liveOffers(now)
        if (live.associateBy { it.id } != observation.liveOffers(now).associateBy { it.id }) return null
        val anchor = suggested.target ?: return null
        return anchor.takeIf { live.count { it.target == anchor } == 1 }
    }
}

internal object DriverOfferComparison {
    fun recommend(
        observation: TripObservation,
        preferences: RidePreferences,
        priorities: Set<SoftPreference>,
        now: Long,
        priority: OfferPriority = OfferPriority.BALANCED,
        reference: String? = null,
    ): DriverRecommendation {
        val live = observation.liveOffers(now)
        if (live.isEmpty()) return DriverRecommendation(observation, gap = OfferGap.NO_LIVE_OFFERS)
        val known = live.filterNot { it.missingRequiredFact(preferences) }
        val eligible = known.filter { it.meets(preferences) }
        if (eligible.isEmpty()) return DriverRecommendation(observation,
            gap = if (known.size != live.size) OfferGap.REQUIREMENTS_UNKNOWN else OfferGap.NO_MATCH)
        val candidates = eligible.filterNot { it.id == reference }
        val order = when {
            priority != OfferPriority.BALANCED -> priority
            SoftPreference.FAST_PICKUP in priorities -> OfferPriority.FASTEST_PICKUP
            else -> OfferPriority.LOWEST_FARE
        }
        val rankable = candidates.filter {
            when (order) {
                OfferPriority.FASTEST_PICKUP -> it.validPickup != null
                OfferPriority.HIGHEST_RATING -> it.validRating != null
                else -> it.fare != null
            }
        }
        if (rankable.isEmpty()) return DriverRecommendation(observation, gap = OfferGap.COMPARISON_MISSING)
        val currencies = rankable.mapNotNull { it.fare?.currency?.let { code -> if (code == "Rs") "PKR" else code } }.distinct()
        if (order == OfferPriority.LOWEST_FARE && currencies.size > 1) {
            return DriverRecommendation(observation, gap = OfferGap.CURRENCIES_DIFFER)
        }
        val comfort = compareByDescending<DriverOffer> {
            (if (SoftPreference.COMFORT in priorities && it.comfortable == true) 1 else 0) +
                (if (SoftPreference.COOL in priorities && it.airConditioning == AirConditioning.YES) 1 else 0)
        }
        val ordered = when (order) {
            OfferPriority.FASTEST_PICKUP -> rankable.sortedWith(
                compareBy<DriverOffer> { it.validPickup }.then(comfort)
                    .thenBy { it.fare?.amount.takeIf { currencies.size == 1 } == null }
                    .thenBy { it.fare?.amount.takeIf { currencies.size == 1 } },
            )
            OfferPriority.HIGHEST_RATING -> rankable.sortedWith(
                compareByDescending<DriverOffer> { it.validRating }.thenByDescending { it.completedTrips ?: -1 }.then(comfort),
            )
            else -> rankable.sortedWith(compareBy<DriverOffer> { it.fare?.amount }.then(comfort))
        }
        val best = ordered.first()
        val alternative = eligible.firstOrNull { it.id == reference }
            ?: (if (order == OfferPriority.LOWEST_FARE) {
                ordered.drop(1).minByOrNull { it.validPickup ?: Int.MAX_VALUE }
            } else {
                ordered.drop(1).filter { other -> best.fare != null && other.fare?.let { comparable(best.fare, it) } == true }
                    .minByOrNull { it.fare?.amount ?: BigDecimal.ZERO }
            })
            ?: ordered.getOrNull(1)
        val tradeoff = alternative?.let { other ->
            val difference = best.fare?.let { first -> other.fare?.takeIf { comparable(first, it) }?.amount?.minus(first.amount) }
            val delay = best.validPickup?.let { eta -> other.validPickup?.minus(eta) }
            DriverTradeoff(other, difference, delay)
        }
        return DriverRecommendation(observation, best, tradeoff,
            incomplete = rankable.size < candidates.size || known.size != live.size)
    }

    private val DriverOffer.validPickup get() = pickupMinutes?.takeIf { it in 0..180 }
    private val DriverOffer.validRating get() = rating?.takeIf { it >= BigDecimal.ZERO && it <= BigDecimal(5) }

    private fun DriverOffer.missingRequiredFact(preferences: RidePreferences) =
        preferences.vehicle != VehiclePreference.ANY && vehicle == Vehicle.UNKNOWN ||
            preferences.acRequired && airConditioning == AirConditioning.UNKNOWN ||
            preferences.budgetPkr != null && !preferences.budgetFlexible && fare?.isRupees != true

    private fun DriverOffer.meets(preferences: RidePreferences): Boolean {
        val vehicleMatches = when (preferences.vehicle) {
            VehiclePreference.ANY -> true
            VehiclePreference.CAR, VehiclePreference.NO_MOTORCYCLE -> vehicle == Vehicle.CAR
            VehiclePreference.MOTORCYCLE -> vehicle == Vehicle.MOTORCYCLE
        }
        val limit = preferences.budgetPkr
        return vehicleMatches && (!preferences.acRequired || airConditioning == AirConditioning.YES) &&
            (limit == null || preferences.budgetFlexible || fare?.let {
                it.isRupees && it.amount <= limit.toBigDecimal()
            } == true)
    }
}
