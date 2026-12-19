package com.example.sahulat.assist

import com.example.sahulat.R
import com.example.sahulat.guidance.GuidanceGoal
import com.example.sahulat.guidance.SemanticScreen
import com.example.sahulat.voice.VoiceIntent
import java.util.Locale

internal enum class FollowUpKind {
    BUDGET, VEHICLE, AC, REFERENCE, RIDE_PRIORITY, DESTINATION, LOST_ITEM, SCREEN,
}

internal data class PendingQuestion(
    val kind: FollowUpKind,
    val prompt: Int? = null,
    val text: String? = null,
    val resumeIntent: AssistIntent? = null,
    val action: JourneyAction? = null,
    val rideIds: List<String> = emptyList(),
) {
    val clarification: Clarification get() = when (kind) {
        FollowUpKind.BUDGET -> Clarification.BUDGET
        FollowUpKind.VEHICLE -> Clarification.VEHICLE
        FollowUpKind.AC -> Clarification.AC
        FollowUpKind.REFERENCE -> Clarification.REFERENCE
        else -> Clarification.NONE
    }

    companion object {
        fun ride(kind: Clarification, intent: AssistIntent?, action: JourneyAction?, rides: List<String>): PendingQuestion? {
            val followup = when (kind) {
                Clarification.BUDGET -> FollowUpKind.BUDGET
                Clarification.VEHICLE -> FollowUpKind.VEHICLE
                Clarification.AC -> FollowUpKind.AC
                Clarification.REFERENCE -> FollowUpKind.REFERENCE
                Clarification.NONE -> return null
            }
            return PendingQuestion(followup, clarificationText(kind), resumeIntent = intent,
                action = action, rideIds = rides.take(2))
        }
    }
}

internal sealed interface FollowUpAnswer {
    data class Decision(val decision: AssistDecision, val destinationName: String? = null) : FollowUpAnswer
    data class LostItem(val confirmed: Boolean) : FollowUpAnswer
    data object Repeat : FollowUpAnswer
    data object ScreenReply : FollowUpAnswer
}

private val punctuation = Regex("""\s+|(?<!\p{Nd})[,،]|[,،](?!\p{Nd})""")
private val shortBudget = Regex(
    """(?:(?:my budget is|i have|up to|under|around|about|roughly|taqriban|takriban|lagbhag|تقریباً?|صرف) )?""" +
        """(?:[\p{Nd}][\p{Nd},]*|[\p{L}]+ (?:hundred|sau|so|سو))(?: (?:rs\.?|pkr|rupees?|rupay|rupaye|روپے|روپیہ|تک|se kam))*""",
)
private val flexibleBudget = Regex("""\b(around|about|roughly|taqriban|takriban|lagbhag)\b|تقریباً?""")
private val yes = Regex("""yes(?: please| i do| i need it)?|yeah|yep|sure|haan|han|ji|ہاں|جی|بالکل""")
private val no = Regex("""no(?: thanks| thank you| i don['’]?t| ac)?|nope|nahi|nahin|نہیں""")
private val car = Regex("""(?:(?:i (?:want|need|prefer)|just|only) )?(?:(?:a |the )?(?:car|gari|gaari)|گاڑی|کار)(?: (?:please|only|chahiye|چاہیے))?""")
private val bike = Regex("""(?:(?:i (?:want|need|prefer)|just|only) )?(?:(?:a |the )?(?:bike|motorcycle|motorbike)|بائیک|موٹر سائیکل)(?: (?:please|only|chahiye|چاہیے))?""")
private val either = Regex("""either(?: one| is fine)?|anything|any vehicle|no preference|both (?:are )?fine|koi bhi|کوئی بھی""")
private val withAc = Regex("""(?:with |need |i need |i want )?(?:ac|a/c|air conditioning)(?: (?:please|required|wali|chahiye))?|اے سی(?: والی| چاہیے)?""")
private val withoutAc = Regex("""(?:without|no) (?:ac|a/c|air conditioning)|ac (?:optional|zaroori nahi)|اے سی (?:نہیں|ضروری نہیں)""")
private val lowFare = Regex("""(?:the )?(?:cheapest(?: one| ride)?|low(?:er)? (?:fare|price)|cheap(?: ride)?|affordable(?: ride)?|sasti|sasta|kam kiraya)|کم کرایہ|سستی سواری""")
private val ordinal = Regex("""(?:the )?(?:first|second|1st|2nd|pehli|doosri|دوسری|پہلی)(?: one| ride| car| wali| والی)?""")
private val ambiguousReply = Regex("""(?:this|that|it|this one|that one|one|yes|no|okay|ok|yeh|woh|یہ|وہ|ٹھیک ہے)""")
private val notDestination = Regex(
    """\b(?:what|why|where|how|when|which|help|change|compare|fare|price|budget|ride|cash|car|bike|yes|no|ready|okay|ok|thanks|thank|stop|nowhere|fine|kya|kyun|kaise)\b|کیا|کیوں|کہاں|کیسے|کرایہ|سواری|نہیں|ہاں""",
)
private val destinationShape = Regex("""[\p{L}\p{M}]+(?:[ '\u2019-][\p{L}\p{M}]+){0,5}""")

internal fun PendingQuestion.resolve(query: String, screen: SemanticScreen): FollowUpAnswer? {
    val phrase = query.lowercase(Locale.ROOT).trim().trimEnd('.', '!', '?', '۔', '؟')
        .replace(punctuation, " ").trim()
    fun preference(vehicle: VehiclePreference? = null, ac: Boolean? = null, budget: Int? = null,
        flexible: Boolean? = null, goal: GuidanceGoal? = null): FollowUpAnswer {
        val intent = resumeIntent?.takeIf {
            it in setOf(AssistIntent.BUDGET, AssistIntent.OPTIONS, AssistIntent.RECOMMEND, AssistIntent.PREFERENCES)
        } ?: AssistIntent.RECOMMEND
        if (screen.options.isNotEmpty() || intent == AssistIntent.BUDGET) {
            return FollowUpAnswer.Decision(AssistDecision(intent, goal = goal, budgetPkr = budget,
                vehicle = vehicle, acRequired = ac, journey = JourneyUpdate(
                    if (goal != null) TurnKind.GOAL else TurnKind.PREFERENCE,
                    budgetFlexible = flexible,
                    preferences = setOf(SoftPreference.LOW_PRICE).takeIf { goal == GuidanceGoal.CHEAPEST_RIDE }.orEmpty(),
                )))
        }
        return FollowUpAnswer.Decision(AssistDecision(AssistIntent.GUIDE, goal = goal, budgetPkr = budget,
            vehicle = vehicle, acRequired = ac, journey = JourneyUpdate(
                if (goal != null) TurnKind.GOAL else TurnKind.PREFERENCE,
                JourneyAction.CONTINUE, budgetFlexible = flexible,
            )))
    }
    fun ordinalRide(): String? {
        if (!ordinal.matches(phrase) || rideIds.size != 2) return null
        val second = listOf("second", "2nd", "doosri", "دوسری").any { it in phrase }
        return rideIds[if (second) 1 else 0]
    }
    return when (kind) {
        FollowUpKind.BUDGET -> {
            val budget = queryNumbers(query.replace('،', ',')).singleOrNull()?.takeIf { it in 1..1_000_000 }
            when {
                shortBudget.matches(phrase) && budget != null -> preference(budget = budget,
                    flexible = flexibleBudget.containsMatchIn(phrase))
                shortBudget.matches(phrase) || ambiguousReply.matches(phrase) -> FollowUpAnswer.Repeat
                else -> null
            }
        }
        FollowUpKind.VEHICLE, FollowUpKind.RIDE_PRIORITY -> when {
            car.matches(phrase) -> preference(vehicle = VehiclePreference.CAR)
            bike.matches(phrase) -> preference(vehicle = VehiclePreference.MOTORCYCLE)
            either.matches(phrase) -> preference(vehicle = VehiclePreference.ANY)
            kind == FollowUpKind.RIDE_PRIORITY && withAc.matches(phrase) -> preference(ac = true)
            kind == FollowUpKind.RIDE_PRIORITY && lowFare.matches(phrase) -> preference(goal = GuidanceGoal.CHEAPEST_RIDE)
            ambiguousReply.matches(phrase) -> FollowUpAnswer.Repeat
            else -> null
        }
        FollowUpKind.AC -> when {
            yes.matches(phrase) || withAc.matches(phrase) -> preference(ac = true)
            no.matches(phrase) || withoutAc.matches(phrase) || either.matches(phrase) -> preference(ac = false)
            ambiguousReply.matches(phrase) -> FollowUpAnswer.Repeat
            else -> null
        }
        FollowUpKind.REFERENCE -> {
            val label = phrase.removePrefix("the ").removeSuffix(" option")
            val named = screen.options.singleOrNull {
                it.safeCategory != null && it.category.lowercase(Locale.ROOT) == label
            }
            val id = referencedFare(query, screen)?.assistId ?: named?.assistId ?: ordinalRide()
            val ride = screen.options.singleOrNull { it.assistId == id && it.targetBounds != null }
            val control = screen.controls.keys.singleOrNull {
                label == it.name.lowercase(Locale.ROOT).replace('_', ' ') || label in it.labels
            }
            when {
                ride != null && action in setOf(JourneyAction.SELECT_RIDE, JourneyAction.REJECT_RIDE) ->
                    FollowUpAnswer.Decision(AssistDecision(AssistIntent.CHOICE, rides = listOf(ride.assistId),
                        journey = JourneyUpdate(TurnKind.CHOICE, checkNotNull(action))))
                ride != null -> FollowUpAnswer.Decision(AssistDecision(
                    resumeIntent?.takeIf { it in setOf(AssistIntent.COMFORT, AssistIntent.FARE, AssistIntent.PRICE_REASON) }
                        ?: AssistIntent.FARE, rides = listOf(ride.assistId)))
                control != null && action !in setOf(JourneyAction.SELECT_RIDE, JourneyAction.REJECT_RIDE) ->
                    FollowUpAnswer.Decision(AssistDecision(AssistIntent.CONTEXT_HELP, target = control))
                id != null || ordinal.matches(phrase) || ambiguousReply.matches(phrase) -> FollowUpAnswer.Repeat
                else -> null
            }
        }
        FollowUpKind.DESTINATION -> {
            if (passengerGoal(query) != null || initialVoiceGoal(query) != null ||
                pastRideRequest(query, screen.screen) != null || passengerConversation(query) != null
            ) return null
            val bareName = query.trim().trimEnd('.', '۔').replace(Regex("""(?i)^go to\s+"""), "")
            val destination = (localIntent(query) as? VoiceIntent.Destination)?.name
                ?: bareName.takeIf { destinationShape.matches(it) && !notDestination.containsMatchIn(it) }
            destination?.let {
                FollowUpAnswer.Decision(AssistDecision(AssistIntent.GUIDE, goal = GuidanceGoal.BOOK,
                    journey = JourneyUpdate(TurnKind.GOAL, JourneyAction.START, destinationKind(it))), it)
            } ?: FollowUpAnswer.Repeat.takeIf { ambiguousReply.matches(phrase) }
        }
        FollowUpKind.LOST_ITEM -> {
            val confirmed = confirmsLostItem(query) ?: when {
                yes.matches(phrase) -> true
                no.matches(phrase) -> false
                pastRideRequest(query, screen.screen) == PastRideRequest.LOST_ITEM -> true
                else -> null
            }
            confirmed?.let { FollowUpAnswer.LostItem(it) } ?: FollowUpAnswer.Repeat.takeIf { ambiguousReply.matches(phrase) }
        }
        FollowUpKind.SCREEN -> FollowUpAnswer.ScreenReply
    }
}
