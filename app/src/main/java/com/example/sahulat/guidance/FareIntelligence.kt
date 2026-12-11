package com.example.sahulat.guidance

import java.math.BigDecimal
import java.util.Locale

internal enum class FareKind { CURRENT, ESTIMATED, DISPLAYED }
internal data class Fare(val amount: BigDecimal, val currency: String, val kind: FareKind)

internal object FareParser {
    private val format = Regex(
        "^(?:(current fare|recommended fare|estimated fare)\\s*:\\s*)?" +
            "(?:(~|≈|from)\\s*)?(?:(PKR|Rs\\.?|₨|USD|EUR|GBP|AED|INR|BDT)\\s*)?" +
            "([0-9][0-9,.]*)(?:\\s*(PKR|Rs\\.?|₨|USD|EUR|GBP|AED|INR|BDT))?$",
        RegexOption.IGNORE_CASE,
    )
    private val amountFormat = Regex("(?:[0-9]+|[0-9]{1,3}(?:,[0-9]{3})+)(?:\\.[0-9]{1,2})?")
    private val decimalComma = Regex("[0-9]+,[0-9]{1,2}")

    fun parse(value: String, kind: FareKind, bareCurrency: String? = null): Fare? {
        val normalized = value.trim().map { char ->
            when (val digit = Character.digit(char, 10)) {
                -1 -> when (char) { '\u00A0' -> ' '; '٫' -> '.'; '٬' -> ','; else -> char }
                else -> '0' + digit
            }
        }.joinToString("")
        val match = format.matchEntire(normalized) ?: return null
        val (label, estimate, prefix, number, suffix) = match.destructured
        if (prefix.isNotEmpty() && suffix.isNotEmpty()) return null
        val currency = prefix.ifEmpty { suffix }.ifEmpty { bareCurrency ?: return null }
            .uppercase(Locale.ROOT).trimEnd('.')
        val amount = when {
            amountFormat.matches(number) -> number.replace(",", "")
            decimalComma.matches(number) -> number.replace(',', '.')
            else -> return null
        }.toBigDecimalOrNull()?.stripTrailingZeros() ?: return null
        val fareKind = when {
            estimate.isNotEmpty() || label.startsWith("estimated", true) ||
                label.startsWith("recommended", true) -> FareKind.ESTIMATED
            else -> kind
        }
        return Fare(amount, if (currency == "RS" || currency == "₨") "Rs" else currency, fareKind)
    }
}

internal enum class RideMismatch { MOTORCYCLE, NO_AC, LOWER_FARE }
internal data class FareDifference(val amount: BigDecimal, val currency: String, val estimated: Boolean)
internal data class RideAdvice(
    val option: RideOption?,
    val incomplete: Boolean,
    val mismatch: RideMismatch?,
    val difference: FareDifference?,
)

internal object RideComparison {
    fun compare(goal: GuidanceGoal, options: List<RideOption>, selected: RideOption?): RideAdvice? {
        if (!goal.comparesFares) return null
        val assessed = options.map { it to eligible(it, goal) }
        val candidates = assessed.filter { it.second == true }.map { it.first }
        val priced = candidates.filter { it.fare != null }
        val comparable = priced.map { it.fare?.currency }.distinct().size <= 1
        val cheapest = if (comparable) priced.minWithOrNull(
            compareBy<RideOption> { it.fare?.amount }.thenByDescending { it.selected },
        ) else null
        val optionFare = cheapest?.fare
        val selectedFare = selected?.fare
        val difference = if (optionFare != null && selectedFare != null && optionFare.currency == selectedFare.currency &&
            cheapest.key != selected.key && selectedFare.amount > optionFare.amount
        ) FareDifference(
            selectedFare.amount - optionFare.amount, optionFare.currency,
            optionFare.kind == FareKind.ESTIMATED || selectedFare.kind == FareKind.ESTIMATED,
        ) else null
        val mismatch = when {
            goal != GuidanceGoal.CHEAPEST_RIDE && selected?.vehicle == Vehicle.MOTORCYCLE -> RideMismatch.MOTORCYCLE
            goal == GuidanceGoal.AC_CAR && selected?.airConditioning == AirConditioning.NO -> RideMismatch.NO_AC
            difference != null && selected != null && eligible(selected, goal) == true -> RideMismatch.LOWER_FARE
            else -> null
        }
        return RideAdvice(cheapest, !comparable || candidates.size != priced.size || assessed.any { it.second == null } ||
            (selected != null && eligible(selected, goal) == null), mismatch, difference)
    }

    private fun eligible(option: RideOption, goal: GuidanceGoal): Boolean? = when {
        goal == GuidanceGoal.CHEAPEST_RIDE -> true
        option.vehicle == Vehicle.MOTORCYCLE -> false
        goal == GuidanceGoal.AC_CAR && option.airConditioning == AirConditioning.NO -> false
        option.vehicle == Vehicle.UNKNOWN -> null
        goal == GuidanceGoal.AC_CAR -> if (option.airConditioning == AirConditioning.YES) true else null
        else -> true
    }
}
