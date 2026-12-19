package com.example.sahulat.guidance

import android.content.Context
import androidx.annotation.StringRes
import com.example.sahulat.R

internal object GuidanceExplanations {
    @StringRes
    fun instruction(plan: TaskPlan, target: GuidanceTarget, mode: AssistanceMode): Int =
        if (plan.phase == TaskPhase.COMPARE_RIDES && target == GuidanceTarget.RIDE_CARD) {
            if (mode == AssistanceMode.TEACH) R.string.explain_recommended_card else R.string.guide_recommended_card
        } else instruction(target, mode)

    @StringRes
    fun explain(target: GuidanceTarget): Int = instruction(target, AssistanceMode.TEACH)

    @StringRes
    private fun instruction(target: GuidanceTarget, mode: AssistanceMode): Int =
        if (mode == AssistanceMode.ASSIST) target.instruction else when (target) {
            GuidanceTarget.PICKUP, GuidanceTarget.FROM -> R.string.explain_pickup
            GuidanceTarget.DESTINATION, GuidanceTarget.TO -> R.string.explain_destination
            GuidanceTarget.CURRENT_FARE -> R.string.explain_current_fare
            GuidanceTarget.INCREASE_FARE -> R.string.explain_increase
            GuidanceTarget.DECREASE_FARE -> R.string.explain_decrease
            GuidanceTarget.RIDE_CARD -> R.string.explain_categories
            GuidanceTarget.PAYMENT -> R.string.explain_cash
            GuidanceTarget.AUTO_ACCEPT -> R.string.explain_auto
            GuidanceTarget.FIND_DRIVERS -> R.string.explain_find_drivers
            else -> target.instruction
        }

    fun concepts(screen: SemanticScreen, mode: AssistanceMode): List<Int> {
        val controls = screen.controls
        val topics = buildList {
            addAll(controls.keys.filterNot { it.onlineSupported })
            if (screen.screen == InDriveScreen.HOME || screen.screen == InDriveScreen.ROUTE_SELECTION) {
                add(GuidanceTarget.FROM)
                add(GuidanceTarget.TO)
            }
            if (GuidanceTarget.CURRENT_FARE in controls) add(GuidanceTarget.CURRENT_FARE)
            if (GuidanceTarget.INCREASE_FARE in controls) add(GuidanceTarget.INCREASE_FARE)
            if (GuidanceTarget.DECREASE_FARE in controls) add(GuidanceTarget.DECREASE_FARE)
            if (screen.options.isNotEmpty()) add(GuidanceTarget.RIDE_CARD)
            if (screen.payment == PaymentMethod.CASH) add(GuidanceTarget.PAYMENT)
            if (GuidanceTarget.AUTO_ACCEPT in controls || screen.autoAccept != null) add(GuidanceTarget.AUTO_ACCEPT)
            if (GuidanceTarget.FIND_DRIVERS in controls) add(GuidanceTarget.FIND_DRIVERS)
        }
        return topics.map {
            if (it == GuidanceTarget.RIDE_CARD && mode == AssistanceMode.ASSIST) R.string.explain_categories_short
            else instruction(it, mode)
        } +
            if (GuidanceTarget.CURRENT_FARE in controls) listOf(R.string.explain_recommended_fare) else emptyList()
    }

    fun recommendationNotes(context: Context, advice: RideAdvice?): List<String> {
        if (advice == null) return emptyList()
        return buildList {
            if (advice.option?.fare == null) {
                add(context.getString(R.string.advice_no_comparison))
            }
            if (advice.incomplete) add(context.getString(R.string.advice_incomplete))
            advice.difference?.let { difference ->
                add(context.getString(
                    if (difference.estimated) R.string.advice_difference_estimated else R.string.advice_difference,
                    difference.currency, difference.amount.stripTrailingZeros().toPlainString(),
                ))
            }
            val warning = when (advice.mismatch) {
                RideMismatch.MOTORCYCLE -> R.string.mismatch_motorcycle
                RideMismatch.NO_AC -> R.string.mismatch_no_ac
                RideMismatch.LOWER_FARE -> R.string.mismatch_lower_fare
                null -> null
            }
            if (warning != null) add(context.getString(warning))
        }
    }

    fun reviewValues(context: Context, screen: SemanticScreen): List<String> {
        val unavailable = context.getString(R.string.value_unavailable)
        val payment = when (screen.payment) {
            PaymentMethod.CASH -> R.string.payment_cash
            PaymentMethod.CARD -> R.string.payment_card
            PaymentMethod.DIGITAL -> R.string.payment_digital
            null -> R.string.value_unavailable
        }
        val auto = when (screen.autoAccept) {
            true -> R.string.value_on
            false -> R.string.value_off
            null -> R.string.value_unavailable
        }
        return listOf(
            screen.pickup ?: unavailable, screen.destination ?: unavailable,
            screen.selectedRide?.category ?: unavailable,
            screen.currentFare?.let { formatFare(context, it) } ?: unavailable,
            context.getString(payment), context.getString(auto),
        )
    }

    fun formatFare(context: Context, fare: Fare): String = context.getString(
        if (fare.kind == FareKind.ESTIMATED) R.string.fare_estimate else R.string.fare_amount,
        fare.currency, fare.amount.toPlainString(),
    )
}
