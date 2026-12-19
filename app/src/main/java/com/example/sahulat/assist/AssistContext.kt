package com.example.sahulat.assist

import com.example.sahulat.guidance.AirConditioning
import com.example.sahulat.guidance.AssistanceMode
import com.example.sahulat.guidance.Fare
import com.example.sahulat.guidance.GuidanceGoal
import com.example.sahulat.guidance.GuidanceTarget
import com.example.sahulat.guidance.InDriveScreen
import com.example.sahulat.guidance.RideOption
import com.example.sahulat.guidance.SemanticScreen
import com.example.sahulat.guidance.TaskPhase
import com.example.sahulat.guidance.Vehicle
import com.example.sahulat.guidance.isAcCategory
import com.example.sahulat.guidance.miniRideLabels
import com.example.sahulat.voice.LocalVoiceIntent
import com.example.sahulat.voice.VoiceIntent
import java.math.BigDecimal
import java.util.Locale

internal enum class AssistIntent {
    ANSWER, PREFERENCES, GUIDE, RECOMMEND, OPTIONS, AC_LOOKUP, CONTEXT_HELP, COMPARE, SAVINGS, BUDGET, EXPLAIN, FARE, PAYMENT, REVIEW, COMFORT,
    PRICE_REASON, WHY_RECOMMEND, CHOICE, CLARIFY, UNAVAILABLE, UNRELATED,
}

internal enum class VehiclePreference { ANY, CAR, MOTORCYCLE, NO_MOTORCYCLE }
internal enum class Clarification { NONE, BUDGET, VEHICLE, AC, REFERENCE }

internal data class RidePreferences(
    val budgetPkr: Int? = null,
    val vehicle: VehiclePreference = VehiclePreference.ANY,
    val acRequired: Boolean = false,
    val budgetFlexible: Boolean = false,
) {
    val active get() = budgetPkr != null || vehicle != VehiclePreference.ANY || acRequired

    fun updated(by: AssistDecision) = RidePreferences(
        if (by.clearBudget) null else by.budgetPkr ?: budgetPkr,
        by.vehicle ?: vehicle,
        by.acRequired ?: acRequired,
        when {
            by.clearBudget -> false
            by.budgetPkr != null -> by.journey?.budgetFlexible ?: (by.journey?.budgetDelta != null && budgetFlexible)
            else -> budgetFlexible
        },
    )

    fun withGoal(goal: GuidanceGoal): RidePreferences = when (goal) {
        GuidanceGoal.AC_CAR -> copy(vehicle = VehiclePreference.CAR, acRequired = true)
        GuidanceGoal.AFFORDABLE_CAR -> copy(vehicle = VehiclePreference.CAR)
        else -> this
    }

    fun matches(option: RideOption): Boolean {
        val vehicleMatches = when (vehicle) {
            VehiclePreference.ANY -> true
            VehiclePreference.CAR -> option.vehicle == Vehicle.CAR
            VehiclePreference.MOTORCYCLE -> option.vehicle == Vehicle.MOTORCYCLE
            VehiclePreference.NO_MOTORCYCLE -> option.vehicle == Vehicle.CAR
        }
        val limit = budgetPkr
        return vehicleMatches && (!acRequired || option.airConditioning == AirConditioning.YES) &&
            (limit == null || option.fare?.let { it.isRupees &&
                (budgetFlexible || it.amount <= limit.toBigDecimal()) } == true)
    }
}

internal data class AssistMemory(
    val preferences: RidePreferences = RidePreferences(),
    val recentRides: List<String> = emptyList(),
    val recentControl: GuidanceTarget? = null,
    val clarification: Clarification = Clarification.NONE,
    val lastRecommendation: String? = null,
    val showOptions: Boolean = false,
    val previousAnswer: String? = null,
    val journey: JourneyMemory = JourneyMemory(),
    val pendingQuestion: PendingQuestion? = null,
    val turns: List<ConversationTurn> = emptyList(),
) {
    fun rememberTurn(question: String, answer: String) =
        if (question.length <= 240 && mayShareQuery(question) && safeExplanation(answer))
            copy(previousAnswer = answer, turns = (turns + ConversationTurn(question, answer)).takeLast(4))
        else this
    fun awaiting(question: PendingQuestion?) = copy(
        pendingQuestion = question, clarification = question?.clarification ?: Clarification.NONE,
    )

    fun onScreen(context: AssistContext) = if (context.rides.isEmpty()) this else copy(
        recentRides = recentRides.filter { id -> context.rides.any { it.id == id } },
        lastRecommendation = lastRecommendation?.takeIf { id -> context.rides.any { it.id == id && it.visible } },
        journey = journey.copy(rideChoice = journey.rideChoice?.takeIf { id -> context.rides.any { it.id == id } }),
    )
}

internal data class ConversationTurn(val question: String, val answer: String)

internal data class AssistDecision(
    val intent: AssistIntent,
    val goal: GuidanceGoal? = null,
    val budgetPkr: Int? = null,
    val clearBudget: Boolean = false,
    val vehicle: VehiclePreference? = null,
    val acRequired: Boolean? = null,
    val target: GuidanceTarget? = null,
    val rides: List<String> = emptyList(),
    val cheaperAlternative: Boolean = false,
    val clarification: Clarification = Clarification.NONE,
    val explanation: String? = null,
    val pauseGuidance: Boolean = false,
    val considerWithoutAc: Boolean = false,
    val locateControl: Boolean = false,
    val journey: JourneyUpdate? = null,
    val allVisibleOptions: Boolean = false,
) {
    fun grounded(context: AssistContext, query: String): Boolean =
        (target == null || target in context.controls) &&
            rides.size <= 12 && rides.distinct() == rides &&
            rides.all { ref -> context.rides.any { it.id == ref } } &&
            (budgetPkr == null || budgetPkr in queryNumbers(query) && budgetPkr in 1..1_000_000) &&
            !(clearBudget && budgetPkr != null) &&
            (intent != AssistIntent.EXPLAIN || target != null || explanation != null) &&
            (intent != AssistIntent.ANSWER || explanation != null) &&
            (intent != AssistIntent.PREFERENCES || explanation != null || budgetPkr != null || clearBudget ||
                vehicle != null || acRequired != null || journey?.let { update ->
                    update.preferences.isNotEmpty() || update.removePreferences.isNotEmpty() ||
                        update.budgetDelta != null || update.confirmDestination
                } == true) &&
            (intent != AssistIntent.CLARIFY || clarification != Clarification.NONE)
}

internal fun AssistDecision.forLiveScreen(
    original: AssistContext,
    latest: AssistContext?,
    changedPosition: Boolean,
): AssistDecision? {
    val visibleTarget = target?.takeIf {
        !changedPosition && latest?.screen == original.screen && it in latest.controls
    }
    val staleRide = rides.any { id ->
        val before = original.rides.singleOrNull { it.id == id }
        val now = latest?.rides?.singleOrNull { it.id == id && it.visible }
        before == null || now == null || before.fare != now.fare || before.selected != now.selected
    }
    val staleAction = changedPosition || staleRide
    if (!staleAction) return copy(target = visibleTarget)
    return explanation?.let { AssistDecision(AssistIntent.ANSWER, explanation = it) }
}

internal fun RidePreferences.applyRequest(decision: AssistDecision): RidePreferences {
    if (decision.journey?.hypothetical == true) return this
    if (decision.intent !in setOf(AssistIntent.PREFERENCES, AssistIntent.RECOMMEND, AssistIntent.OPTIONS,
            AssistIntent.BUDGET, AssistIntent.GUIDE) && decision.journey?.kind !in
        setOf(TurnKind.GOAL, TurnKind.PREFERENCE)) return this
    return updated(if (decision.considerWithoutAc) decision.copy(acRequired = null) else decision)
}

private val liveDetail = Regex(
    """\p{Nd}|\b(?:rupees?|pkr|rs|dollars?|minutes?|kilomet(?:ers?|res?))\b|روپ[ےیہ]|منٹ""", RegexOption.IGNORE_CASE,
)

internal fun safeExplanation(text: String) =
    text.length <= 480 && mayShareQuery(text) && !liveDetail.containsMatchIn(text)

internal fun explicitVoiceAction(query: String): VoiceIntent? {
    val phrase = query.lowercase(Locale.ROOT).trim().replace(Regex("""[^\p{L}\p{M}]+"""), " ").trim()
    return when (phrase) {
        "next", "next step", "what next", "what should i do next", "resume guidance",
        "first step", "what is the first step", "what s the first step", "tell me the first step",
        "show me the first step", "where do i start", "how do i start",
        "what can i do", "what can i do about it", "what should i do",
        "which onscreen control should i press next", "what should i press next",
        "which button should i press next", "where should i tap next", "where should i tap", "what should i press",
        "ab kya karun", "ab kahan dabana hai", "achha ab kahan dabana hai", "aage kya",
        "kahan dabana hai", "kahan dabaun", "pehla qadam", "pehle kya karun", "اب کیا کروں", "اب کہاں دباؤں", "کہاں دباؤں",
        "پہلا قدم", "پہلے کیا کروں", "کہاں سے شروع کروں",
        "کہاں دبانا ہے", "کون سا بٹن دباؤں", "اگلا قدم", "رہنمائی جاری رکھیں" -> VoiceIntent.Next
        "guide me", "start guidance", "help me book a ride", "how do i book a ride", "how do i get a ride",
        "ride kaise book karun", "ride kese book karun", "سواری کیسے بک کروں", "گاڑی کیسے بک کروں",
        "رہنمائی کریں" -> VoiceIntent.Goal(GuidanceGoal.BOOK)
        else -> null
    }
}

internal fun initialVoiceGoal(query: String): VoiceIntent? {
    val phrase = query.lowercase(Locale.ROOT).trim().trimEnd('.', '!', '?', '؟', '۔')
        .replace(Regex("""\s+"""), " ")
    val carClause = requiredCarClause.find(phrase)
    if (carClause != null) {
        val rideRequest = phrase.substring(0, carClause.range.first).trimEnd(' ', ',')
        if (initialVoiceGoal(rideRequest) == VoiceIntent.Goal(GuidanceGoal.CHEAPEST_RIDE)) {
            return VoiceIntent.Goal(GuidanceGoal.AFFORDABLE_CAR)
        }
        return null
    }
    val request = phrase.replace(
        Regex("""^(?:i (?:want|need) |mujhe |(?:مجھے|میں) (?:ایک )?|آئی (?:وانٹ|نیڈ) )(?:the |an? |اے )?"""),
        "",
    )
    return when (request) {
        "cheap ride", "cheapest ride", "affordable ride", "sab se sasti ride", "sasti ride chahiye",
        "سب سے سستی سواری", "سستی سواری چاہیے" ->
            VoiceIntent.Goal(GuidanceGoal.CHEAPEST_RIDE)
        "book a ride", "ride chahiye", "سواری چاہیے" -> VoiceIntent.Goal(GuidanceGoal.BOOK)
        "ac car", "ac wali gari chahiye", "اے سی والی گاڑی چاہیے" -> VoiceIntent.Goal(GuidanceGoal.AC_CAR)
        "cheap car", "cheapest car", "affordable car", "inexpensive car", "sasti gari chahiye",
        "sasti gaari chahiye", "sasti gari", "sasti gaari", "سستی گاڑی", "سستی گاڑی چاہیے",
        "سستی گاڑی چاہتا ہوں", "سستی گاڑی چاہتی ہوں", "چیپ کار", "چیپ گاڑی" ->
            VoiceIntent.Goal(GuidanceGoal.AFFORDABLE_CAR)
        else -> requestedRideGoal(phrase, query)
    }
}

private val rideRequest = Regex(
    """^(?:please |(?:can|could|would) you )?(?:help me (?:find|get|book)|find(?: me)?|get(?: me)?|book(?: me)?|""" +
        """i (?:want|need|would like)(?: you to)?(?: (?:to )?(?:find|get|book)(?: me)?)?)\s+""" +
        """(?:(?:a|an|the|really|very|most) )*(?:cheap(?:est)?|affordable|lowest[- ]fare|a/c|ac) (?:ride|car)(?: please)?$""",
)

private val requiredCarClause = Regex(
    """\s+(?:but|and) (?:(?:i )?(?:want|need|prefer) (?:a )?car|(?:it )?(?:has|needs) to be a car|""" +
        """(?:a )?car (?:only|please)|(?:no|not a) (?:bike|motorcycle))$|""" +
        """\s+(?:lekin|aur) (?:(?:mujhe )?(?:gari|gaari) chahiye|bike nahi)$|""" +
        """\s+(?:لیکن|اور) (?:(?:مجھے )?گاڑی چاہیے|موٹر سائیکل نہیں)$""",
)

private fun requestedRideGoal(phrase: String, query: String): VoiceIntent.Goal? {
    if (!rideRequest.matches(phrase)) return null
    return localIntent(query) as? VoiceIntent.Goal
}

internal data class AssistRide(
    val id: String,
    val vehicle: Vehicle,
    val ac: AirConditioning,
    val fare: Fare?,
    val visible: Boolean,
    val selected: Boolean,
    val category: String? = null,
    val passengers: Int? = null,
    val etaMinutes: Int? = null,
)

internal data class AssistContext(
    val screen: InDriveScreen,
    val phase: TaskPhase,
    val goal: GuidanceGoal,
    val mode: AssistanceMode,
    val controls: Set<GuidanceTarget>,
    val focused: GuidanceTarget?,
    val rides: List<AssistRide>,
    val fare: Fare?,
    val payment: String?,
    val autoAccept: Boolean?,
) {
    companion object {
        fun from(screen: SemanticScreen, phase: TaskPhase, goal: GuidanceGoal, mode: AssistanceMode) =
            AssistContext(screen.screen, phase, goal, mode, screen.controls.keys,
                screen.controls.values.firstOrNull { it.isFocused }?.target,
                screen.options.take(12).map {
                    AssistRide(it.assistId, it.vehicle, it.airConditioning, it.fare, it.targetBounds != null, it.selected,
                        it.safeCategory, it.passengers, it.etaMinutes)
                },
                screen.currentFare, screen.payment?.name, screen.autoAccept)
    }
}

internal val RideOption.safeCategory get() = when {
    key in setOf("moto", "motorcycle") -> "MOTO"
    key in miniRideLabels -> "MINI"
    isAcCategory(key) -> "RIDE_AC"
    key in setOf("premium", "comfort", "economy", "ride") -> key.uppercase(Locale.ROOT)
    else -> null
}

internal val RideOption.assistId get() = "r" + key.hashCode().toUInt().toString(16).padStart(8, '0')
internal val Fare.isRupees get() = currency in setOf("Rs", "PKR")

internal fun comparable(first: Fare, second: Fare) =
    first.currency == second.currency || first.isRupees && second.isRupees

internal fun cheapestObserved(
    options: List<RideOption>,
    preferences: RidePreferences,
    cheaperThan: RideOption? = null,
): RideOption? = recommendedRide(options, preferences, emptySet(), cheaperThan)

internal fun fareDifference(first: Fare, second: Fare): BigDecimal? =
    if (comparable(first, second)) first.amount.subtract(second.amount).abs() else null

internal enum class RidePriceRank { LOWEST, TIED, ONLY, UNVERIFIED }

internal fun ridePriceRank(
    ride: RideOption,
    options: List<RideOption>,
    preferences: RidePreferences,
): RidePriceRank {
    val price = ride.fare ?: return RidePriceRank.UNVERIFIED
    if (ride.targetBounds == null || !preferences.matches(ride)) return RidePriceRank.UNVERIFIED
    val otherFares = options.filter {
        it.key != ride.key && it.targetBounds != null && preferences.matches(it)
    }.mapNotNull { it.fare }
    return when {
        otherFares.isEmpty() -> RidePriceRank.ONLY
        otherFares.any { !comparable(it, price) || it.amount < price.amount } -> RidePriceRank.UNVERIFIED
        otherFares.any { it.amount.compareTo(price.amount) == 0 } -> RidePriceRank.TIED
        else -> RidePriceRank.LOWEST
    }
}

private val whyThisRide = Regex(
    """(?:why|why (?:this|that)(?: (?:ride|car|one))?|why did you (?:pick|choose|suggest|recommend)(?: (?:this|that)(?: (?:ride|car|one))?| it)?|yeh? (?:ride|gari|gaari) (?:kyun|kyu)|یہ (?:گاڑی|سواری) کیوں)""",
    RegexOption.IGNORE_CASE,
)

internal fun asksWhyThisRide(query: String) =
    whyThisRide.matches(query.trim().trimEnd('.', '!', '?', '؟', '۔'))

private val spokenHundreds = listOf(
    listOf("one", "ek", "ایک"), listOf("two", "do", "دو"), listOf("three", "teen", "تین"),
    listOf("four", "char", "chaar", "چار"), listOf("five", "panch", "paanch", "پانچ"),
    listOf("six", "chay", "chhe", "chheh", "چھ"), listOf("seven", "saat", "سات"),
    listOf("eight", "aath", "آٹھ"), listOf("nine", "nau", "نو"),
).flatMapIndexed { index, words -> words.map { it to (index + 1) * 100 } }.toMap()
private val hundreds = Regex(
    "(?<![\\p{L}\\p{N}])(" + spokenHundreds.keys.joinToString("|") +
        ")\\s+(?:hundred|sau|so|سو)(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE,
)

internal fun queryNumbers(query: String) =
    Regex("""(?<![\p{L}\p{N}_.,])(?:\p{Nd}{1,3}(?:,\p{Nd}{3}){1,2}|\p{Nd}{1,7})(?![\p{L}\p{N}_]|[.,]\p{Nd})""")
        .findAll(query).mapNotNull { it.value.replace(",", "").toIntOrNull() }.toSet() +
        hundreds.findAll(query).mapNotNull { spokenHundreds[it.groupValues[1].lowercase(Locale.ROOT)] }.toSet()

private val complexWords = Regex(
    """\b(why|compare|difference|afford|budget|options?|save|instead|other|and|aur|without|only|unless|but|already|final|cash|comfortable|comfort|mother|ammi|family|luggage|actually|don't|dont|not|lekin|sirf|bina|agar|kyun|mehngi|cheaper|kitne ki|kitni ki|konsi|kaise)\b|لیکن|اور|بغیر|صرف|بجٹ|کیوں|فرق|کتنے کی|کتنی کی|کون سی""",
    RegexOption.IGNORE_CASE,
)

private val approximateBudget = Regex(
    """\b(?:around|about|roughly|approximately|lagbhag|taqriban|takriban)\b|تقریباً?|لگ بھگ""",
    RegexOption.IGNORE_CASE,
)

internal fun localIntent(query: String): VoiceIntent {
    val candidate = LocalVoiceIntent.parse(query)
    if (candidate is VoiceIntent.Destination) {
        return if (complexWords.containsMatchIn(query) || Regex("""\b(and|aur)\b|اور""", RegexOption.IGNORE_CASE)
                .containsMatchIn(candidate.name)) VoiceIntent.Unknown else candidate
    }
    if (candidate != VoiceIntent.Unknown) {
        if (queryNumbers(query).isNotEmpty() || complexWords.containsMatchIn(query)) return VoiceIntent.Unknown
    }
    return candidate
}

internal fun offlineDecision(query: String, memory: AssistMemory): AssistDecision? {
    val words = query.lowercase(Locale.ROOT)
    if (Regex("""\b(?:what if|how much|what about|why|kitna|kitni|kyun|agar)\b|اگر|کیوں|کتنا|کتنی""")
            .containsMatchIn(words) && !asksForRideOptions(query)) return null
    val budgetTopic = Regex("""\b(pkr|rs|rupees?|rupay|rupaye|budget|afford)\b|روپے|بجٹ""").containsMatchIn(words)
    val asksChange = Regex("""\b(have|within|under|max|up to|only|limit|sirf|paas|pas|spend|budget|afford|se kam)\b|صرف|پاس|تک|بجٹ|سے کم""")
        .containsMatchIn(words)
    val rideLimit = Regex(
        """(?:under|within|se kam|mein|میں|سے کم).{0,28}(?:ride|car|gari|sawari|سواری|گاڑی)|(?:ride|car|gari|sawari|سواری|گاڑی).{0,28}(?:under|within|se kam|سے کم)""",
    ).containsMatchIn(words)
    val budget = queryNumbers(query).singleOrNull()?.takeIf {
        it in 1..1_000_000 && (budgetTopic && asksChange || rideLimit || asksForRideOptions(query) && asksChange ||
            memory.clarification == Clarification.BUDGET &&
                (words.none(Char::isLetter) || approximateBudget.containsMatchIn(words)))
    }
    val ac = when {
        Regex("""\b(?:no|without)\s+a/?c\b|\ba/?c\s+(?:is\s+)?(?:not|optional|zaroori nahi)\b|اے سی ضروری نہیں""")
            .containsMatchIn(words) -> false
        Regex("""\b(?:need|want|with|require)\s+(?:an?\s+)?a/?c\b|\ba/?c wali\b|اے سی والی""")
            .containsMatchIn(words) -> true
        else -> null
    }
    val vehicle = when {
        Regex("""\b(?:no|not|without|don't want|dont want)\s+(?:a\s+)?(?:bike|motorcycle|motorbike)\b|\b(?:bike|motorcycle|motorbike) (?:nahi|won['’]t work|will not work)\b|موٹر سائیکل نہیں""")
            .containsMatchIn(words) -> VehiclePreference.NO_MOTORCYCLE
        ac == true || Regex("""\b(?:need|want)\s+(?:an?\s+)?car\b|\bgari chahiye\b|گاڑی چاہیے""")
            .containsMatchIn(words) -> VehiclePreference.CAR
        else -> null
    }
    return if (budget != null || ac != null || vehicle != null || asksForRideOptions(query)) {
        val intent = if (asksForRideOptions(query) || memory.showOptions && budget == null) AssistIntent.OPTIONS
            else AssistIntent.RECOMMEND
        AssistDecision(intent, budgetPkr = budget, vehicle = vehicle, acRequired = ac,
            journey = budget?.let { JourneyUpdate(TurnKind.PREFERENCE,
                budgetFlexible = approximateBudget.containsMatchIn(query)) })
    } else null
}

internal fun asksForRideOptions(query: String) =
    Regex("""\b(?:options?|which rides|what rides|show (?:me )?rides|sawariy+a+n?)\b|سواریاں|کون سی سواریاں|کن گاڑیوں|کون سی گاڑیاں""",
        RegexOption.IGNORE_CASE).containsMatchIn(query)

internal fun referencedFare(query: String, screen: SemanticScreen): RideOption? {
    val priceQuestion = Regex(
        """\b(?:how much|kitne ki|kitni ki|kitna kiraya|what(?:'s| is) the price)\b|کتنے کی|کتنی کی|کرایہ کتنا""",
        RegexOption.IGNORE_CASE,
    )
    val comparison = Regex("""\b(?:save|difference|compare|cheaper|sasti)\b|کتنی بچت|فرق|سستی""",
        RegexOption.IGNORE_CASE)
    if (!priceQuestion.containsMatchIn(query) || comparison.containsMatchIn(query)) return null
    val words = query.lowercase(Locale.ROOT)
    val named = screen.options.filter { option ->
        val category = option.safeCategory
        category != null && Regex("\\b" + Regex.escape(option.key) + "\\b").containsMatchIn(words)
    }
    val options = if (named.isEmpty() && Regex("""\bac wali\b|اے سی والی""").containsMatchIn(words)) {
        screen.options.filter { it.vehicle == Vehicle.CAR && it.airConditioning == AirConditioning.YES }
    } else named
    return options.singleOrNull()
}
