package com.example.sahulat.assist

import android.content.Context
import com.example.sahulat.R
import com.example.sahulat.guidance.AirConditioning
import com.example.sahulat.guidance.AssistanceMode
import com.example.sahulat.guidance.Fare
import com.example.sahulat.guidance.FareKind
import com.example.sahulat.guidance.GuidanceExplanations
import com.example.sahulat.guidance.GuidanceTarget
import com.example.sahulat.guidance.InDriveScreen
import com.example.sahulat.guidance.PaymentMethod
import com.example.sahulat.guidance.RideOption
import com.example.sahulat.guidance.SemanticScreen
import com.example.sahulat.guidance.Vehicle

internal data class AssistAnswer(
    val text: (Context) -> String,
    val target: GuidanceTarget? = null,
    val ride: RideOption? = null,
    val references: List<String> = emptyList(),
    val clarification: Clarification? = null,
)

internal fun answer(
    decision: AssistDecision,
    screen: SemanticScreen,
    memory: AssistMemory,
    mode: AssistanceMode,
    next: (Context) -> String,
    review: (Context) -> String,
    requiresCash: Boolean = false,
): AssistAnswer {
    val visible = screen.options.filter { it.targetBounds != null }
    val mentioned = decision.rides.mapNotNull { id -> screen.options.singleOrNull { it.assistId == id } }
    val recent = memory.recentRides.mapNotNull { id -> visible.singleOrNull { it.assistId == id } }
    val selected = visible.singleOrNull { it.selected }
    val choice = visible.singleOrNull { it.assistId == memory.journey.rideChoice }
    val recommendation = visible.singleOrNull { it.assistId == memory.lastRecommendation }
    val reference = mentioned.firstOrNull() ?: choice ?: recent.firstOrNull() ?: recommendation ?: selected
    val preferences = memory.preferences
    val cheaperThan = reference.takeIf { decision.cheaperAlternative }
    val candidates = visible.filterNot { it.assistId == memory.journey.rejectedRide }
    val cheapest = recommendedRide(candidates, preferences, memory.journey.preferences, cheaperThan)
    val alternative = if (cheapest == null && cheaperThan != null && preferences.acRequired) {
        cheapestObserved(visible, preferences.copy(acRequired = false), cheaperThan)
    } else null
    val inFare = screen.screen in setOf(InDriveScreen.FARE_SELECTION, InDriveScreen.RIDE_OPTIONS)

    fun message(id: Int, target: GuidanceTarget? = null, clarification: Clarification? = null) =
        AssistAnswer({ it.getString(id) }, target, clarification = clarification)
    fun quote(localized: Context, ride: RideOption): String =
        localized.getString(R.string.ai_ride_price, ride.category,
            ride.fare?.let { GuidanceExplanations.formatFare(localized, it) } ?: localized.getString(R.string.value_unavailable))
    fun acDetails(localized: Context, ride: RideOption): String = localized.getString(when (ride.airConditioning) {
        AirConditioning.YES -> R.string.ai_ac_lookup
        AirConditioning.NO -> R.string.ai_comparison_no_ac
        AirConditioning.UNKNOWN -> R.string.ai_comparison_ac_unknown
    }, ride.category)
    fun compare(): AssistAnswer {
        val first = reference ?: visible.firstOrNull { it.fare != null }
        val second = mentioned.getOrNull(1) ?: recent.firstOrNull { it != first }
            ?: cheapestObserved(visible.filter { it != first }, preferences)
        if (first == null || second == null) return message(R.string.ai_need_two)
        val firstFare = first.fare
        val secondFare = second.fare
        val difference = if (firstFare != null && secondFare != null) fareDifference(firstFare, secondFare) else null
        if (difference == null || firstFare == null || secondFare == null) {
            if (decision.intent != AssistIntent.COMPARE) return message(R.string.ai_need_two)
            return AssistAnswer({ localized ->
                "${acDetails(localized, first)} ${acDetails(localized, second)} ${localized.getString(R.string.ai_need_two)}"
            }, references = listOf(first.assistId, second.assistId))
        }
        val lower = if (firstFare.amount <= secondFare.amount) first else second
        val estimated = firstFare.kind == FareKind.ESTIMATED || secondFare.kind == FareKind.ESTIMATED
        return AssistAnswer({ context ->
            val amount = context.getString(R.string.fare_amount, firstFare.currency,
                difference.stripTrailingZeros().toPlainString())
            val delta = when {
                difference.signum() == 0 -> context.getString(R.string.ai_same_price)
                estimated -> context.getString(R.string.ai_difference_estimated, lower.category, amount)
                else -> context.getString(R.string.ai_difference, lower.category, amount)
            }
            val prices = quote(context, first) + " " + quote(context, second) + " " + delta
            when {
                decision.intent == AssistIntent.SAVINGS && mode == AssistanceMode.ASSIST -> delta
                decision.intent == AssistIntent.COMPARE ->
                    "${acDetails(context, first)} ${acDetails(context, second)} $prices"
                else -> prices
            }
        }, ride = lower, references = listOf(first.assistId, second.assistId))
    }

    val facts = when (decision.intent) {
        AssistIntent.ANSWER -> message(R.string.ai_unavailable)
        AssistIntent.PREFERENCES -> AssistAnswer({ localized ->
            val budget = decision.budgetPkr
            if (budget != null) localized.getString(
                if (preferences.budgetFlexible) R.string.ai_remember_approx_budget else R.string.ai_remember_budget,
                budget,
            )
            else localized.getString(R.string.ai_remember_preference)
        })
        AssistIntent.GUIDE -> AssistAnswer(next)
        AssistIntent.OPTIONS -> when {
            !inFare -> message(R.string.ai_no_live_prices)
            decision.allVisibleOptions -> allVisibleOptionsAnswer(visible)
            else -> budgetOptionsAnswer(screen, preferences)
        }
        AssistIntent.AC_LOOKUP -> {
            val rides = screen.options.filter { it.vehicle == Vehicle.CAR && it.airConditioning == AirConditioning.YES }
            if (!inFare) message(R.string.ai_no_live_prices)
            else if (rides.isEmpty()) message(R.string.ai_no_confirmed_ac)
            else AssistAnswer({ localized ->
                rides.joinToString(" ") { ride ->
                    localized.getString(R.string.ai_ac_lookup, ride.category) + " " +
                        (ride.fare?.let { GuidanceExplanations.formatFare(localized, it) }
                            ?: localized.getString(R.string.ai_prices_missing))
                }
            }, ride = rides.singleOrNull(), references = rides.map { it.assistId })
        }
        AssistIntent.CONTEXT_HELP -> {
            val control = decision.target
            when {
                control != null && control in screen.controls -> message(GuidanceExplanations.explain(control), control)
                else -> message(R.string.ai_clarify_reference, clarification = Clarification.REFERENCE)
            }
        }
        AssistIntent.REVIEW -> if (inFare) {
            val request = screen.reviewedRequestTarget(preferences, requiresCash)
            AssistAnswer({ localized ->
                review(localized) + if (request == null) "" else " " + localized.getString(R.string.ai_review_request_step)
            }, target = request?.target)
        } else message(R.string.ai_no_live_prices)
        AssistIntent.EXPLAIN -> {
            val control = decision.target
            if (control == null) message(R.string.ai_unavailable) else {
                val description = when {
                    decision.locateControl && control == GuidanceTarget.DECREASE_FARE -> R.string.ai_use_minus
                    decision.locateControl && control == GuidanceTarget.INCREASE_FARE -> R.string.ai_use_plus
                    decision.locateControl && control == GuidanceTarget.PAYMENT -> R.string.ai_use_payment
                    control == GuidanceTarget.PAYMENT && screen.payment != PaymentMethod.CASH -> R.string.voice_payment_generic
                    else -> GuidanceExplanations.explain(control)
                }
                message(description, control)
            }
        }
        AssistIntent.RECOMMEND -> when {
            !inFare -> message(R.string.ai_no_live_prices)
            decision.cheaperAlternative && reference == null ->
                message(R.string.ai_clarify_reference, clarification = Clarification.REFERENCE)
            alternative != null -> AssistAnswer({ context ->
                quote(context, alternative) + " " + context.getString(
                    if (alternative.airConditioning == AirConditioning.NO) R.string.ai_cheaper_no_ac
                    else R.string.ai_cheaper_ac_unknown,
                ) + " " + context.getString(R.string.ai_choice_select)
            }, ride = alternative, references = listOfNotNull(alternative.assistId, reference?.assistId))
            cheapest == null && decision.cheaperAlternative -> message(R.string.ai_no_cheaper)
            cheapest == null -> {
                val gap = rideGap(visible, preferences)
                AssistAnswer({ describeRideGap(it, gap, preferences.budgetPkr) },
                    references = listOfNotNull(gap.ride?.assistId))
            }
            else -> AssistAnswer({ context ->
                describeContextualRecommendation(context, cheapest, memory, candidates) + " " +
                    context.getString(if (cheapest.selected) R.string.ai_choice_review else R.string.ai_choice_select)
            }, ride = cheapest, references = listOfNotNull(cheapest.assistId, reference?.assistId).distinct())
        }
        AssistIntent.WHY_RECOMMEND -> {
            val earlier = visible.singleOrNull { it.assistId == memory.lastRecommendation }
            val choice = cheapest ?: earlier?.takeIf { it.fare != null && preferences.matches(it) }
            if (!inFare) message(R.string.ai_reason_at_fares)
            else if (choice == null) {
                val gap = rideGap(visible, preferences)
                AssistAnswer({ describeRideGap(it, gap, preferences.budgetPkr) })
            } else {
                AssistAnswer({ localized ->
                    val answer = describeContextualRecommendation(localized, choice, memory, candidates)
                    if (earlier != null && earlier != choice) localized.getString(R.string.ai_ride_changed) + " " + answer
                    else answer
                }, ride = choice, references = listOf(choice.assistId))
            }
        }
        AssistIntent.COMPARE, AssistIntent.SAVINGS -> compare()
        AssistIntent.BUDGET -> {
            val budget = preferences.budgetPkr
            val option = mentioned.firstOrNull() ?: selected ?: reference
            val fare = option?.fare ?: screen.currentFare
            when {
                budget == null -> message(R.string.ai_clarify_budget, clarification = Clarification.BUDGET)
                fare == null -> message(R.string.ai_prices_missing)
                !fare.isRupees -> message(R.string.ai_unavailable)
                else -> {
                    val label = if (fare.amount > budget.toBigDecimal()) R.string.ai_over_budget else R.string.ai_within_budget
                    AssistAnswer({ context ->
                        context.getString(label, GuidanceExplanations.formatFare(context, fare), budget)
                    }, references = listOfNotNull(option?.assistId))
                }
            }
        }
        AssistIntent.FARE -> {
            val namedRide = mentioned.firstOrNull()
            val fare = if (namedRide != null) namedRide.fare else screen.currentFare ?: selected?.fare
            if (fare == null) message(R.string.ai_unavailable)
            else if (namedRide != null) AssistAnswer({ quote(it, namedRide) }, ride = namedRide,
                references = listOf(namedRide.assistId))
            else AssistAnswer({ it.getString(
                if (fare.kind == FareKind.ESTIMATED) R.string.ai_estimate else R.string.voice_current_fare,
                GuidanceExplanations.formatFare(it, fare),
            ) }, target = GuidanceTarget.CURRENT_FARE)
        }
        AssistIntent.PAYMENT -> message(when (screen.payment) {
            PaymentMethod.CASH -> R.string.explain_cash
            PaymentMethod.CARD -> R.string.ai_payment_card
            PaymentMethod.DIGITAL -> R.string.ai_payment_digital
            null -> R.string.ai_payment_unknown
        })
        AssistIntent.COMFORT -> {
            val cars = preferences.copy(vehicle = VehiclePreference.CAR)
            val basic = cheapestObserved(visible, cars)
            val cooled = cheapestObserved(visible, cars.copy(acRequired = true))
            val option = mentioned.firstOrNull() ?: cooled ?: basic
            AssistAnswer({ context ->
                if (option == null) context.getString(R.string.ai_comfort)
                else if (option.vehicle == Vehicle.CAR &&
                    option.airConditioning == AirConditioning.YES) {
                    buildList {
                        add(quote(context, option))
                        add(context.getString(R.string.ai_comfort_ac, option.category))
                        if (basic != null && basic != option) add(quote(context, basic))
                    }.joinToString(" ")
                } else quote(context, option) + " " + context.getString(R.string.ai_comfort)
            }, ride = option, references = listOfNotNull(option?.assistId, basic?.assistId).distinct())
        }
        AssistIntent.PRICE_REASON -> if (mentioned.size == 2) compare()
        else if (mentioned.any { it.fare != null } || reference?.fare != null) {
            AssistAnswer({ localized ->
                val options = mentioned.ifEmpty { listOfNotNull(reference) }.filter { it.fare != null }
                options.joinToString(" ") { quote(localized, it) } +
                    if (decision.explanation == null) " " + localized.getString(R.string.ai_price_reason) else ""
            }, references = mentioned.map { it.assistId })
        } else message(R.string.ai_price_reason)
        AssistIntent.CHOICE -> when {
            mentioned.size != 1 && decision.journey?.action in
                setOf(JourneyAction.SELECT_RIDE, JourneyAction.REJECT_RIDE) ->
                message(R.string.ai_clarify_reference, clarification = Clarification.REFERENCE)
            decision.journey?.action == JourneyAction.REJECT_RIDE -> message(R.string.ai_choice_rejected)
            decision.journey?.action == JourneyAction.SELECT_RIDE -> {
                val ride = mentioned.single()
                AssistAnswer({ localized -> quote(localized, ride) + " " + localized.getString(
                    if (ride.selected) R.string.ai_choice_review else R.string.ai_choice_select,
                ) }, ride = ride, references = listOf(ride.assistId))
            }
            else -> message(R.string.ai_choice)
        }
        AssistIntent.CLARIFY -> message(clarificationText(decision.clarification), clarification = decision.clarification)
        AssistIntent.UNAVAILABLE -> message(R.string.ai_unavailable)
        AssistIntent.UNRELATED -> message(R.string.ai_unrelated)
    }
    val hypotheticalBudget = decision.budgetPkr?.takeIf { decision.journey?.hypothetical == true }
    val explanation = decision.explanation
    if (explanation != null && decision.target == null && decision.intent == AssistIntent.CONTEXT_HELP) {
        return AssistAnswer({ explanation })
    }
    if (hypotheticalBudget != null) return facts.copy(text = { localized ->
        listOfNotNull(localized.getString(R.string.ai_budget_scenario, hypotheticalBudget), explanation,
            facts.text(localized)).joinToString(" ")
    })
    if (explanation == null) return facts
    val showFacts = (decision.intent == AssistIntent.CHOICE && decision.journey?.action == JourneyAction.SELECT_RIDE) ||
        (decision.intent == AssistIntent.PRICE_REASON &&
        (mentioned.any { it.fare != null } || reference?.fare != null)) ||
        (decision.intent == AssistIntent.PREFERENCES && decision.budgetPkr != null) ||
        decision.intent in setOf(AssistIntent.GUIDE, AssistIntent.OPTIONS, AssistIntent.RECOMMEND,
        AssistIntent.COMPARE, AssistIntent.SAVINGS, AssistIntent.FARE, AssistIntent.BUDGET, AssistIntent.PAYMENT,
        AssistIntent.REVIEW, AssistIntent.COMFORT, AssistIntent.WHY_RECOMMEND)
    return facts.copy(
        text = { localized -> if (showFacts || facts.clarification != null && !explanation.trimEnd().endsWith('?') &&
            !explanation.trimEnd().endsWith('؟')) "$explanation ${facts.text(localized)}" else explanation },
        target = when {
            decision.intent in setOf(AssistIntent.REVIEW, AssistIntent.RECOMMEND) -> facts.target
            else -> decision.target ?: facts.target
        },
    )
}

internal fun SemanticScreen.reviewedRequestTarget(
    preferences: RidePreferences = RidePreferences(), requiresCash: Boolean = false,
) =
    controls[GuidanceTarget.FIND_DRIVERS]?.takeIf {
        screen in setOf(InDriveScreen.FARE_SELECTION, InDriveScreen.RIDE_OPTIONS) &&
            pickup != null && destination != null && selectedRide != null && currentFare != null &&
            bookingReviewWarnings(this, preferences, requiresCash).none {
                it != R.string.coverage_review_budget || !preferences.budgetFlexible
            }
    }

private fun allVisibleOptionsAnswer(visible: List<RideOption>): AssistAnswer = AssistAnswer({ localized ->
    if (visible.isEmpty()) localized.getString(R.string.ai_prices_missing) else visible.joinToString(" ") { ride ->
        val fare = ride.fare
        if (fare == null) localized.getString(R.string.ai_visible_option_without_price, ride.category)
        else describeRideCost(localized, ride.category, fare)
    }
}, references = visible.map { it.assistId })

internal fun describeContextualRecommendation(
    context: Context, ride: RideOption, memory: AssistMemory, options: List<RideOption>,
): String {
    val priorities = memory.journey.preferences
    val base = describeRideRecommendation(context, ride, memory.preferences, options)
    return buildList {
        add(base)
        if (SoftPreference.COOL in priorities && !memory.preferences.acRequired &&
            ride.airConditioning == AirConditioning.YES) add(context.getString(R.string.ai_reason_cool))
        if (SoftPreference.COMFORT in priorities) {
            if (ride.safeCategory in setOf("COMFORT", "PREMIUM")) add(context.getString(R.string.ai_reason_comfort))
            else if (ride.vehicle == Vehicle.CAR) add(context.getString(R.string.ai_reason_car))
        }
        if (SoftPreference.FAST_PICKUP in priorities) ride.etaMinutes?.let {
            add(context.getString(R.string.ai_reason_eta, it))
        }
    }.joinToString(" ")
}

internal fun matchingRideOptions(screen: SemanticScreen, preferences: RidePreferences): List<RideOption> =
    screen.options.filter { it.fare != null && preferences.matches(it) }
        .sortedWith(compareBy<RideOption> { it.fare?.currency?.let { code -> if (code == "Rs") "PKR" else code } }
            .thenBy { it.fare?.amount })

internal fun budgetOptionsAnswer(screen: SemanticScreen, preferences: RidePreferences): AssistAnswer {
    val options = matchingRideOptions(screen, preferences)
    val budget = preferences.budgetPkr
    if (options.isEmpty()) {
        val gap = rideGap(screen.options, preferences)
        return AssistAnswer({ describeRideGap(it, gap, budget) })
    }
    val comparable = options.all { comparable(requireNotNull(it.fare), requireNotNull(options.first().fare)) }
    val first = options.firstOrNull().takeIf { comparable || options.size == 1 }
    return AssistAnswer({ context ->
        buildList {
            add(if (budget == null || preferences.budgetFlexible) context.getString(R.string.ai_found_options, options.size)
                else context.getString(R.string.ai_found_budget_options, options.size, budget))
            options.take(4).forEach { ride ->
                add(describeRideCost(context, ride.category, requireNotNull(ride.fare)))
            }
            if (options.size > 4) add(context.getString(R.string.ai_more_prices))
            val ac = options.firstOrNull { it.vehicle == Vehicle.CAR && it.airConditioning == AirConditioning.YES }
            if (ac != null && ac != first && !preferences.acRequired) add(context.getString(R.string.ai_ac_option, ac.category))
            if (first != null && first.targetBounds == null) add(context.getString(R.string.ai_find_ride, first.category))
        }.joinToString(" ")
    }, ride = first, references = options.map { it.assistId })
}

private fun describeRideCost(context: Context, category: String, fare: Fare): String {
    val amount = fare.amount.toPlainString()
    val price = if (fare.isRupees) context.getString(R.string.ai_rupees, amount)
    else context.getString(R.string.fare_amount, fare.currency, amount)
    return context.getString(
        if (fare.kind == FareKind.ESTIMATED) R.string.ai_ride_cost_estimate else R.string.ai_ride_cost,
        category, price,
    )
}

internal fun describeRideRecommendation(
    context: Context,
    ride: RideOption,
    preferences: RidePreferences,
    options: List<RideOption>,
): String {
    val fare = ride.fare ?: return context.getString(R.string.ai_prices_missing)
    val rank = ridePriceRank(ride, options, preferences)
    val lowest = rank == RidePriceRank.LOWEST
    return buildList {
        add(describeRideCost(context, ride.category, fare))
        val ac = preferences.acRequired && ride.airConditioning == AirConditioning.YES
        if (ac && lowest) {
            add(context.getString(R.string.ai_ride_lowest_ac))
        } else if (ac) {
            add(context.getString(R.string.ai_ride_has_ac))
        } else if (lowest && preferences.vehicle == VehiclePreference.ANY) {
            add(context.getString(R.string.ai_ride_lowest))
        } else if (lowest) {
            add(context.getString(if (ride.vehicle == Vehicle.MOTORCYCLE) R.string.ai_ride_lowest_motorcycle
                else R.string.ai_ride_lowest_car))
        } else if (!preferences.active && rank == RidePriceRank.TIED) {
            add(context.getString(R.string.ai_ride_price_tied))
        } else if (!preferences.active && rank == RidePriceRank.ONLY) {
            add(context.getString(R.string.ai_ride_only_price))
        }
        val budget = preferences.budgetPkr
        if (budget != null && fare.isRupees) {
            val comparison = fare.amount.compareTo(budget.toBigDecimal())
            if (comparison > 0 && preferences.budgetFlexible) {
                add(context.getString(R.string.ai_above_approx_budget, budget))
            } else if (comparison <= 0) add(context.getString(when {
                comparison < 0 -> R.string.ai_ride_under_budget
                preferences.budgetFlexible -> R.string.ai_ride_approx_budget
                else -> R.string.ai_ride_at_budget
            }, budget))
        }
    }.joinToString(" ")
}

internal enum class RideGapReason { PRICES_MISSING, OVER_BUDGET, AC_UNKNOWN, NO_AC, NO_VEHICLE }

internal data class RideGap(val reason: RideGapReason, val ride: RideOption? = null)

internal fun rideGap(options: List<RideOption>, preferences: RidePreferences): RideGap {
    val visible = options.filter { it.targetBounds != null }
    val budget = preferences.budgetPkr
    val wanted = preferences.copy(budgetPkr = null)
    val matching = visible.filter(wanted::matches)
    if (visible.isEmpty() || visible.none { it.fare != null }) return RideGap(RideGapReason.PRICES_MISSING)
    if (matching.isNotEmpty() && budget != null) {
        val known = matching.filter { it.fare?.isRupees == true }
        val cheapest = cheapestObserved(known, wanted)
        if (cheapest?.fare?.amount?.let { it > budget.toBigDecimal() } == true) {
            return RideGap(RideGapReason.OVER_BUDGET, cheapest)
        }
        return RideGap(RideGapReason.PRICES_MISSING)
    }
    if (preferences.acRequired) {
        val vehicleOnly = wanted.copy(acRequired = false)
        val rides = visible.filter(vehicleOnly::matches)
        val unknown = rides.any { it.airConditioning == AirConditioning.UNKNOWN }
        val alternative = cheapestObserved(visible, preferences.copy(acRequired = false))
        if (rides.isNotEmpty()) {
            return RideGap(if (unknown) RideGapReason.AC_UNKNOWN else RideGapReason.NO_AC, alternative)
        }
    }
    if (matching.isEmpty()) return RideGap(RideGapReason.NO_VEHICLE)
    return RideGap(RideGapReason.PRICES_MISSING)
}

internal fun describeRideGap(context: Context, gap: RideGap, budget: Int?): String {
    val ride = gap.ride
    val fare = ride?.fare
    val price = fare?.let { GuidanceExplanations.formatFare(context, it) }
    return when (gap.reason) {
        RideGapReason.PRICES_MISSING -> context.getString(R.string.ai_prices_missing)
        RideGapReason.OVER_BUDGET -> context.getString(R.string.ai_matching_over_budget, ride?.category, price, budget)
        RideGapReason.NO_VEHICLE -> context.getString(R.string.ai_no_vehicle)
        RideGapReason.NO_AC, RideGapReason.AC_UNKNOWN -> {
            val reason = context.getString(if (gap.reason == RideGapReason.NO_AC) R.string.ai_no_ac
                else R.string.ai_ac_unknown)
            val next = if (ride != null && price != null) {
                context.getString(if (ride.airConditioning == AirConditioning.NO) R.string.ai_alternative_no_ac
                    else R.string.ai_alternative_ac_unknown, ride.category, price)
            } else context.getString(R.string.ai_scroll_rides)
            "$reason $next"
        }
    }
}

internal fun clarificationText(clarification: Clarification): Int = when (clarification) {
    Clarification.BUDGET -> R.string.ai_clarify_budget
    Clarification.VEHICLE -> R.string.ai_clarify_vehicle
    Clarification.AC -> R.string.ai_clarify_ac
    Clarification.REFERENCE, Clarification.NONE -> R.string.ai_clarify_reference
}
