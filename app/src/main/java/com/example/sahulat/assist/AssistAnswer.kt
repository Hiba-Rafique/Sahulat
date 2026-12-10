package com.example.sahulat.assist

import android.content.Context
import com.example.sahulat.R
import com.example.sahulat.guidance.AirConditioning
import com.example.sahulat.guidance.AssistanceMode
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
)

internal fun answer(
    decision: AssistDecision,
    screen: SemanticScreen,
    memory: AssistMemory,
    mode: AssistanceMode,
    next: (Context) -> String,
    review: (Context) -> String,
): AssistAnswer {
    val visible = screen.options.filter { it.targetBounds != null }
    val mentioned = decision.rides.mapNotNull { id -> visible.singleOrNull { it.assistId == id } }
    val recent = memory.recentRides.mapNotNull { id -> visible.singleOrNull { it.assistId == id } }
    val selected = visible.singleOrNull { it.selected }
    val reference = mentioned.firstOrNull() ?: recent.firstOrNull() ?: selected
    val preferences = memory.preferences
    val cheaperThan = reference.takeIf { decision.cheaperAlternative }
    val cheapest = cheapestObserved(visible, preferences, cheaperThan)
    val alternative = if (cheapest == null && cheaperThan != null && preferences.acRequired) {
        cheapestObserved(visible, preferences.copy(acRequired = false), cheaperThan)
    } else null
    val inFare = screen.screen in setOf(InDriveScreen.FARE_SELECTION, InDriveScreen.RIDE_OPTIONS)

    fun message(id: Int, target: GuidanceTarget? = decision.target) = AssistAnswer({ it.getString(id) }, target)
    fun quote(localized: Context, ride: RideOption): String =
        localized.getString(R.string.ai_ride_price, ride.category,
            ride.fare?.let { GuidanceExplanations.formatFare(localized, it) } ?: localized.getString(R.string.value_unavailable))
    fun compare(): AssistAnswer {
        val first = reference ?: visible.firstOrNull { it.fare != null }
        val second = mentioned.getOrNull(1) ?: recent.firstOrNull { it != first }
            ?: cheapestObserved(visible.filter { it != first }, preferences)
        val firstFare = first?.fare ?: return message(R.string.ai_need_two)
        val secondFare = second?.fare ?: return message(R.string.ai_need_two)
        val difference = fareDifference(firstFare, secondFare) ?: return message(R.string.ai_need_two)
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
            if (decision.intent == AssistIntent.SAVINGS && mode == AssistanceMode.ASSIST) delta
            else quote(context, first) + " " + quote(context, second) + " " + delta
        }, ride = lower, references = listOf(first.assistId, second.assistId))
    }

    return when (decision.intent) {
        AssistIntent.GUIDE -> AssistAnswer(next)
        AssistIntent.REVIEW -> AssistAnswer(if (inFare) review else next)
        AssistIntent.EXPLAIN -> {
            val control = decision.target ?: return message(R.string.ai_unavailable, null)
            val description = if (control == GuidanceTarget.PAYMENT && screen.payment != PaymentMethod.CASH)
                R.string.voice_payment_generic else GuidanceExplanations.explain(control)
            message(description, control)
        }
        AssistIntent.RECOMMEND -> when {
            !inFare -> AssistAnswer(next)
            decision.cheaperAlternative && reference == null -> message(R.string.ai_clarify_reference)
            alternative != null -> AssistAnswer({ context ->
                quote(context, alternative) + " " + context.getString(
                    if (alternative.airConditioning == AirConditioning.NO) R.string.ai_cheaper_no_ac
                    else R.string.ai_cheaper_ac_unknown,
                )
            }, ride = alternative, references = listOfNotNull(alternative.assistId, reference?.assistId))
            cheapest == null -> message(if (decision.cheaperAlternative) R.string.ai_no_cheaper else R.string.ai_no_match)
            else -> AssistAnswer({ context ->
                buildList {
                    add(quote(context, cheapest))
                    if (preferences.active) add(context.getString(R.string.ai_fits_preference))
                    if (mode == AssistanceMode.TEACH) add(context.getString(R.string.ai_visible_only))
                }.joinToString(" ")
            }, ride = cheapest, references = listOfNotNull(cheapest.assistId, reference?.assistId).distinct())
        }
        AssistIntent.COMPARE, AssistIntent.SAVINGS -> compare()
        AssistIntent.BUDGET -> {
            val budget = preferences.budgetPkr ?: return message(R.string.ai_clarify_budget)
            val option = mentioned.firstOrNull() ?: selected ?: reference
            val fare = option?.fare ?: screen.currentFare ?: return message(R.string.ai_no_match)
            if (!fare.isRupees) return message(R.string.ai_unavailable)
            val target = if (option == null) GuidanceTarget.CURRENT_FARE else null
            val label = if (fare.amount > budget.toBigDecimal()) R.string.ai_over_budget else R.string.ai_within_budget
            AssistAnswer({ context ->
                context.getString(label, GuidanceExplanations.formatFare(context, fare), budget)
            }, target, option, listOfNotNull(option?.assistId))
        }
        AssistIntent.FARE -> {
            val fare = mentioned.firstOrNull()?.fare ?: screen.currentFare ?: selected?.fare
            if (fare == null) message(R.string.ai_unavailable)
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
        }, GuidanceTarget.PAYMENT)
        AssistIntent.COMFORT -> {
            val option = mentioned.firstOrNull() ?: visible.firstOrNull {
                it.vehicle == Vehicle.CAR && it.airConditioning == AirConditioning.YES
            }
            AssistAnswer({ context ->
                if (option == null) context.getString(R.string.ai_comfort)
                else if (option.vehicle == Vehicle.CAR &&
                    option.airConditioning == AirConditioning.YES) {
                    context.getString(R.string.ai_comfort_ac, option.category)
                } else context.getString(R.string.ai_comfort)
            }, ride = option, references = listOfNotNull(option?.assistId))
        }
        AssistIntent.PRICE_REASON -> message(R.string.ai_price_reason, GuidanceTarget.CURRENT_FARE)
        AssistIntent.CHOICE -> message(R.string.ai_choice)
        AssistIntent.CLARIFY -> message(clarificationText(decision.clarification))
        AssistIntent.UNAVAILABLE -> message(R.string.ai_unavailable)
        AssistIntent.UNRELATED -> message(R.string.ai_unrelated)
    }
}

internal fun clarificationText(clarification: Clarification): Int = when (clarification) {
    Clarification.BUDGET -> R.string.ai_clarify_budget
    Clarification.VEHICLE -> R.string.ai_clarify_vehicle
    Clarification.AC -> R.string.ai_clarify_ac
    Clarification.REFERENCE, Clarification.NONE -> R.string.ai_clarify_reference
}
