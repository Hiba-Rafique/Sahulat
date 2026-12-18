package com.example.sahulat.assist

import com.example.sahulat.guidance.AirConditioning
import com.example.sahulat.guidance.GuidanceTarget
import com.example.sahulat.guidance.InDriveScreen
import com.example.sahulat.guidance.RideOption
import com.example.sahulat.guidance.TaskPhase
import com.example.sahulat.guidance.Vehicle
import java.util.Locale

internal enum class TurnKind { GOAL, PREFERENCE, QUESTION, CHOICE, CONTROL }
internal enum class JourneyAction { NONE, START, CONTINUE, ABANDON, SELECT_RIDE, REJECT_RIDE }
internal enum class DestinationKind { HOME, WORK, UNIVERSITY, HOSPITAL, OTHER }
internal enum class SoftPreference { LOW_PRICE, COOL, COMFORT, FAST_PICKUP }
internal enum class PendingStep { NONE, DESTINATION, RIDE, REVIEW }

internal data class JourneyTurn(
    val kind: TurnKind,
    val intent: AssistIntent,
    val screen: InDriveScreen,
    val rides: List<String>,
    val control: GuidanceTarget?,
)

internal data class JourneyUpdate(
    val kind: TurnKind,
    val action: JourneyAction = JourneyAction.NONE,
    val destination: DestinationKind? = null,
    val confirmDestination: Boolean = false,
    val preferences: Set<SoftPreference> = emptySet(),
    val removePreferences: Set<SoftPreference> = emptySet(),
    val budgetFlexible: Boolean? = null,
    val budgetDelta: Int? = null,
    val hypothetical: Boolean = false,
)

internal data class JourneyMemory(
    val active: Boolean = false,
    val destination: DestinationKind? = null,
    val destinationConfirmed: Boolean = false,
    val destinationObserved: Boolean = false,
    val routeNeedsUpdate: Boolean = false,
    val preferences: Set<SoftPreference> = emptySet(),
    val rideChoice: String? = null,
    val rejectedRide: String? = null,
    val pending: PendingStep = PendingStep.NONE,
    val history: List<JourneyTurn> = emptyList(),
) {
    fun updated(by: JourneyUpdate): JourneyMemory {
        if (by.hypothetical) return this
        val newDestination = by.destination ?: destination
        return copy(
            active = active || by.action in setOf(JourneyAction.START, JourneyAction.CONTINUE),
            destination = newDestination,
            destinationConfirmed = (destinationConfirmed && newDestination == destination) ||
                (by.confirmDestination && destination != null && newDestination == destination),
            preferences = (preferences - by.removePreferences) + by.preferences,
        )
    }

    fun observed(phase: TaskPhase, destinationVisible: Boolean) = copy(
        destinationObserved = destinationVisible && !routeNeedsUpdate,
        pending = if (!active) PendingStep.NONE else when (phase) {
            TaskPhase.SET_ROUTE, TaskPhase.CHECK_PICKUP, TaskPhase.ENTER_DESTINATION -> PendingStep.DESTINATION
            TaskPhase.COMPARE_RIDES -> PendingStep.RIDE
            TaskPhase.REVIEW_RIDE -> PendingStep.REVIEW
            else -> pending
        },
    )

    fun remember(decision: AssistDecision, screen: InDriveScreen, rides: List<String>, control: GuidanceTarget?) =
        copy(history = (history + JourneyTurn(decision.turnKind, decision.intent, screen, rides.distinct().take(2), control))
            .takeLast(6))
}

internal fun destinationKind(name: String): DestinationKind = when (name.trim().lowercase(Locale.ROOT)) {
    "home", "ghar", "گھر" -> DestinationKind.HOME
    "work", "office", "daftar", "دفتر", "آفس" -> DestinationKind.WORK
    "university", "uni", "یونیورسٹی", "جامعہ" -> DestinationKind.UNIVERSITY
    "hospital", "aspataal", "ہسپتال", "اسپتال" -> DestinationKind.HOSPITAL
    else -> DestinationKind.OTHER
}

internal val AssistDecision.turnKind: TurnKind get() = journey?.kind ?: when (intent) {
    AssistIntent.GUIDE -> TurnKind.GOAL
    AssistIntent.PREFERENCES -> TurnKind.PREFERENCE
    AssistIntent.CHOICE -> TurnKind.CHOICE
    else -> TurnKind.QUESTION
}

internal fun AssistDecision.withBudgetChange(memory: AssistMemory, query: String): AssistDecision {
    val delta = journey?.budgetDelta ?: return this
    val base = memory.preferences.budgetPkr
    val revised = if (base != null && delta in -1_000_000..1_000_000 && delta != 0 &&
        kotlin.math.abs(delta) in queryNumbers(query)) (base + delta).takeIf { it in 1..1_000_000 } else null
    return if (revised == null) copy(
        intent = AssistIntent.CLARIFY, clarification = Clarification.BUDGET, budgetPkr = null,
        clearBudget = false, explanation = null,
    ) else copy(budgetPkr = revised, clearBudget = false)
}

internal fun AssistDecision.forQuestion(memory: AssistMemory, query: String): AssistDecision {
    if (!hypotheticalBudget.containsMatchIn(query)) return withBudgetChange(memory, query)
    val localScenario = contextualBudgetFallback(query, memory)
    if (localScenario != null && journey?.budgetDelta == null) return localScenario
    return copy(journey = (journey ?: JourneyUpdate(TurnKind.QUESTION)).copy(hypothetical = true))
        .withBudgetChange(memory, query)
}

private val budgetMention = Regex("""\b(?:budget|spending limit|bajat)\b|بجٹ|خرچ کی حد""", RegexOption.IGNORE_CASE)
private val increaseBudget = Regex(
    """\b(?:add|increase|raise|extra|barha\w*)\b|مزید|بڑھا|\p{Nd}\s*(?:rupees?|rupaye?|روپے)?\s*(?:more\b|aur(?=\s*(?:rakh|daal|barha|[.?!]|$))|اور(?=\s*(?:رکھ|ڈال|بڑھا|اضاف|زیادہ|[۔؟!?]|$)))""",
    RegexOption.IGNORE_CASE,
)
private val decreaseBudget = Regex("""\b(?:lower|decrease|less|reduce|kam)\b|کم|گھٹا""", RegexOption.IGNORE_CASE)
private val hypotheticalBudget = Regex("""\b(?:if|suppose|imagine|agar)\b|اگر|فرض کریں""", RegexOption.IGNORE_CASE)
private val fareMention = Regex("""\b(?:fare|offer|kiray[ae])\b|کرای[ہے]|پیشکش""", RegexOption.IGNORE_CASE)
private val absoluteBudget = Regex(
    """\b(?:to|at|up to|under|within)\s+\p{Nd}|\p{Nd}\s*(?:تک|سے کم|se kam)""", RegexOption.IGNORE_CASE,
)

internal fun contextualBudgetFallback(query: String, memory: AssistMemory): AssistDecision? {
    if (absoluteBudget.containsMatchIn(query) || !budgetMention.containsMatchIn(query) &&
        (!memory.historyBudgetReference || fareMention.containsMatchIn(query))) return null
    val amount = queryNumbers(query).singleOrNull() ?: return null
    val increase = increaseBudget.containsMatchIn(query)
    val decrease = decreaseBudget.containsMatchIn(query)
    if (increase == decrease) return null
    val hypothetical = hypotheticalBudget.containsMatchIn(query)
    val update = JourneyUpdate(if (hypothetical) TurnKind.QUESTION else TurnKind.PREFERENCE,
        budgetDelta = if (increase) amount else -amount, hypothetical = hypothetical)
    return AssistDecision(AssistIntent.RECOMMEND, journey = update).withBudgetChange(memory, query)
}

private val AssistMemory.historyBudgetReference get() =
    preferences.budgetPkr != null && journey.history.lastOrNull()?.intent in
        setOf(AssistIntent.BUDGET, AssistIntent.PREFERENCES)

internal fun recommendedRide(
    options: List<RideOption>,
    preferences: RidePreferences,
    priorities: Set<SoftPreference>,
    cheaperThan: RideOption? = null,
): RideOption? {
    val reference = cheaperThan?.fare
    if (cheaperThan != null && reference == null) return null
    val eligible = options.filter { option ->
        val fare = option.fare
        option.targetBounds != null && fare != null && preferences.matches(option) &&
            (reference == null || comparable(fare, reference) && fare.amount < reference.amount)
    }
    val first = eligible.firstOrNull()?.fare ?: return null
    if (eligible.any { !comparable(first, checkNotNull(it.fare)) }) return null
    val budget = preferences.budgetPkr
    val amount = compareBy<RideOption> { it.fare?.amount }
    val score = compareByDescending<RideOption> {
        (if (SoftPreference.COOL in priorities && it.airConditioning == AirConditioning.YES) 1 else 0) +
            if (SoftPreference.COMFORT !in priorities) 0
            else if (it.safeCategory in setOf("COMFORT", "PREMIUM")) 2
            else if (it.vehicle == Vehicle.CAR) 1 else 0
    }.thenBy { if (SoftPreference.FAST_PICKUP in priorities) it.etaMinutes ?: Int.MAX_VALUE else 0 }
    return eligible.minWithOrNull(
        compareByDescending<RideOption> {
            preferences.budgetFlexible && budget != null &&
                it.fare?.let { fare -> fare.isRupees && fare.amount <= budget.toBigDecimal() } == true
        }.then(if (SoftPreference.LOW_PRICE in priorities || cheaperThan != null) amount.then(score) else score.then(amount))
            .thenByDescending { it.selected },
    )
}

internal fun resolveRideChoice(
    action: JourneyAction, references: List<String>, memory: AssistMemory, options: List<RideOption>,
): RideOption? {
    val live = options.filter { it.targetBounds != null }
    val id = when {
        references.isNotEmpty() -> references.singleOrNull()
        memory.journey.rideChoice != null -> memory.journey.rideChoice
        action == JourneyAction.REJECT_RIDE && memory.lastRecommendation != null -> memory.lastRecommendation
        memory.journey.history.lastOrNull()?.intent in setOf(AssistIntent.RECOMMEND, AssistIntent.WHY_RECOMMEND) &&
            memory.lastRecommendation != null -> memory.lastRecommendation
        memory.recentRides.size > 1 -> return null
        else -> memory.recentRides.singleOrNull() ?: memory.lastRecommendation
    }
    return if (id != null) live.singleOrNull { it.assistId == id }
    else live.singleOrNull { it.selected }
}
