package com.example.sahulat.assist

import com.example.sahulat.guidance.GuidanceTarget
import com.example.sahulat.guidance.InDriveScreen
import com.example.sahulat.guidance.SemanticScreen
import java.util.Locale

private fun phrase(pattern: String) = Regex("(?<![\\p{L}\\p{N}])(?:$pattern)(?![\\p{L}\\p{N}])")

private val locator = phrase("where|which (?:button|control|field)|how (?:do|can|to)|point (?:me to|out)|show me|kidhar|kahan|kaha|kaise|kaisay|kese|dikhao|کہاں|کیسے|دکھائیں|دکھاؤ|کون سا بٹن")
private val hypothetical = phrase("what (?:if|happens)|why|safe(?:ly)?|agar|kyun|kiya hoga|kya hoga|اگر|کیوں|کیا ہو ?گا|محفوظ")
private val fare = phrase("fare|price|offer|kiray[ae]|کرای[ہے]")
private val lower = phrase("reduce|lower|decrease|minus|kam|ghata(?:un|na)?|کم|گھٹا(?:ؤں|نا|ئیں)?|مائنس")
private val higher = phrase("raise|increase|plus|barha(?:un|na)?|بڑھا(?:ؤں|نا|ئیں)?|زیادہ|پلس")
private val payment = phrase("cash|payment|naq[ad]d?|نقد|کیش|ادائیگی")
private val pickup = phrase("pick ?up|pickup point|پک اپ|لینے کی جگہ|lene ki jagah")
private val destination = phrase("destination|drop[ -]?off|where to (?:button|field)|manzil|منزل|جانا ہے")
private val autoAccept = phrase("auto[ -]?accept|آٹو ایکسپٹ|آٹو قبول|خود قبول")
private val findDrivers = phrase("""find drivers|driver dhoond\w*|ڈرائیور ڈھونڈ\p{L}*""")
private val which = phrase("which|what options|what (?:rides|cars)|(?:kon|kaun|koun) ?si|کون ?سی|کون ?کون سی|کن گاڑیوں")
private val ac = phrase("""a[ /.-]?c|air.condition\w*|اے سی|ایئر کنڈیشن\p{L}*""")
private val askingPrice = phrase("""how much|what(?:'s| is) the (?:fare|price)|kitn[aei] k[aiye]|kitn[aei] (?:pais[aeiy]+|kiraya)|کتن[اےی] ک[ایے]|کتن[اےی] (?:پیسے|کرایہ)|قیمت کیا""")
private val noAc = phrase("without|no ac|bina|baghair|nahi|بغیر|نہیں")
private val compare = phrase("""differences?|compar\w*|vs|versus|far[qk]|موازنہ|فرق""")
private val mini = phrase("mini|منی|مِنی")
private val rideTopic = phrase("rides?|cars?|gari|gaari|sawari|گاڑی|سواری")
private val budgetContext = phrase("budget|afford|within|under|up to|at most|max(?:imum)?|rupaye? mein|روپ[ےیہ] (?:میں|تک|سے کم)|بجٹ")
private val differentLimit = phrase("over|above|at least|more than|exactly|over budget|se zyada|kam az kam|سے زیادہ|کم از کم|پورے")
private val additionalQuestion = phrase(
    "and (?:why|what|should|can|how)|but|unless|lekin|aur (?:kyun|kya|kaise)|لیکن|اور (?:کیوں|کیا|کیسے)",
)
private val excludesMotorcycle = phrase(
    "(?:no|without|exclude) (?:a )?(?:bike|moto|motorcycle)|(?:bike|motorcycle) (?:nahi|nahin)|موٹر سائیکل (?:نہیں|کے بغیر)",
)
private val carOnly = phrase("cars? only|only cars?|sirf (?:gari|gaari)|صرف گاڑی")
private val carRequest = phrase("cars?|gari|gaari|گاڑی|گاڑیوں")
private val unsupportedConstraint = phrase("luggage|wheelchair|seats|passengers|eta|arrival|before|after|nearby|سامان|مسافر|پہنچنے")
private val allVisibleRides = phrase(
    "all (?:the )?(?:(?:available|visible) )?(?:ride|vehicle)? ?(?:options|rides|categories)|every (?:ride|category)|" +
        "sab (?:rides?|options)|tamam (?:rides?|options)|ساری سواریاں|تمام سواریاں|تمام گاڑیاں",
)

internal fun screenQuestion(query: String, screen: SemanticScreen): AssistDecision? {
    val text = query.lowercase(Locale.ROOT).replace('ي', 'ی').replace('ك', 'ک')
        .replace(Regex("[\\u064B-\\u065F\\u0670\\u200C\\u200D]"), "").replace(Regex("\\s+"), " ").trim()
    if (hypothetical.containsMatchIn(text) || additionalQuestion.containsMatchIn(text)) return null
    if (screen.screen in setOf(InDriveScreen.FARE_SELECTION, InDriveScreen.RIDE_OPTIONS) &&
        bookingReview.containsMatchIn(text)
    ) return AssistDecision(AssistIntent.REVIEW)
    if (screen.screen in setOf(InDriveScreen.FARE_SELECTION, InDriveScreen.RIDE_OPTIONS) &&
        allVisibleRides.containsMatchIn(text) && !budgetContext.containsMatchIn(text)
    ) return AssistDecision(AssistIntent.OPTIONS, allVisibleOptions = true)
    if (unsupportedConstraint.containsMatchIn(text)) return null
    if (locator.containsMatchIn(text)) {
        val topics = buildList {
            if (fare.containsMatchIn(text) && lower.containsMatchIn(text)) add(GuidanceTarget.DECREASE_FARE)
            if (fare.containsMatchIn(text) && higher.containsMatchIn(text)) add(GuidanceTarget.INCREASE_FARE)
            if (payment.containsMatchIn(text)) add(GuidanceTarget.PAYMENT)
            if (pickup.containsMatchIn(text)) add(GuidanceTarget.PICKUP)
            if (destination.containsMatchIn(text)) add(GuidanceTarget.DESTINATION)
            if (autoAccept.containsMatchIn(text)) add(GuidanceTarget.AUTO_ACCEPT)
            if (findDrivers.containsMatchIn(text)) add(GuidanceTarget.FIND_DRIVERS)
        }
        topics.singleOrNull()?.let { return AssistDecision(AssistIntent.EXPLAIN, target = it, locateControl = true) }
    }
    if (compare.containsMatchIn(text) && mini.containsMatchIn(text) && ac.containsMatchIn(text)) {
        val basic = screen.options.singleOrNull { it.safeCategory == "MINI" }
        val cooled = screen.options.singleOrNull { it.safeCategory == "RIDE_AC" }
        if (basic != null && cooled != null) {
            return AssistDecision(AssistIntent.COMPARE, rides = listOf(basic.assistId, cooled.assistId))
        }
        return null
    }
    val asksWhich = which.containsMatchIn(text)
    if (ac.containsMatchIn(text) && !noAc.containsMatchIn(text) && askingPrice.containsMatchIn(text)) {
        val cooled = screen.options.singleOrNull { it.safeCategory == "RIDE_AC" && it.fare != null && it.targetBounds != null }
        if (cooled != null) return AssistDecision(AssistIntent.FARE, rides = listOf(cooled.assistId))
        if (!mini.containsMatchIn(text)) return AssistDecision(AssistIntent.AC_LOOKUP)
    }
    if ((asksWhich || asksForRideOptions(text)) && budgetContext.containsMatchIn(text) &&
        !differentLimit.containsMatchIn(text)) {
        val budget = queryNumbers(text).singleOrNull()?.takeIf { it in 1..1_000_000 }
        if (budget != null) {
            return AssistDecision(AssistIntent.OPTIONS, budgetPkr = budget,
                vehicle = when {
                    excludesMotorcycle.containsMatchIn(text) -> VehiclePreference.NO_MOTORCYCLE
                    carOnly.containsMatchIn(text) || carRequest.containsMatchIn(text) -> VehiclePreference.CAR
                    else -> null
                },
                acRequired = true.takeIf { ac.containsMatchIn(text) && !noAc.containsMatchIn(text) })
        }
    }
    if ((asksWhich || locator.containsMatchIn(text) && rideTopic.containsMatchIn(text)) &&
        ac.containsMatchIn(text) && !noAc.containsMatchIn(text)) {
        return AssistDecision(AssistIntent.AC_LOOKUP)
    }
    return null
}

private val bookingReview = Regex(
    """\b(?:review|double.check|check) (?:my |the |this )?(?:ride|booking|trip|request)(?: details)?\b|""" +
        """(?:before (?:i )?(?:book|send|request)|book karne se pehle).{0,32}(?:check|dekh|review)|""" +
        """(?:بکنگ|درخواست) (?:کرنے|بھیجنے) سے پہلے.{0,28}(?:دیکھ|بتا|چیک)|(?:بکنگ|سواری) (?:چیک|دیکھ)""",
)

private val differenceFollowup = Regex(
    """(?:how much (?:more|less)|what(?:'s| is) the difference|kitn[aei] (?:zyada|ziyada|farq)|کتن[اےی] (?:زیادہ|فرق))""",
    RegexOption.IGNORE_CASE,
)
private val relativeFareQuestion = phrase(
    "how much (?:more|less)|kitn[aei] (?:zyada|ziyada|kam|farq)|کتن[اےی] (?:زیادہ|کم|فرق)",
)
private val otherRideFollowup = Regex(
    """(?:what about the other (?:one|ride|car)|aur doosr[aiy] wali|اور دوسری والی)""",
    RegexOption.IGNORE_CASE,
)
private val pointToRecentRide = Regex(
    """(?:(?:ok(?:ay)?|alright)[,،]? )?(?:show me where|show me that one|point to it|where is that one|woh wali dikhao|kahaan hai woh wali|وہ والی دکھائیں|وہ کہاں ہے)""",
    RegexOption.IGNORE_CASE,
)

internal fun rideFollowup(query: String, screen: SemanticScreen, memory: AssistMemory): AssistDecision? {
    val text = query.trim().trimEnd('?', '؟', '.', '۔').lowercase(Locale.ROOT)
    if (additionalQuestion.containsMatchIn(text)) return null
    val recent = memory.recentRides.mapNotNull { id ->
        screen.options.singleOrNull { it.assistId == id && it.targetBounds != null && it.fare != null }
    }
    if (pointToRecentRide.matches(text)) {
        val id = memory.journey.rideChoice ?: recent.singleOrNull()?.assistId ?: memory.lastRecommendation
        val ride = screen.options.singleOrNull { it.assistId == id && it.targetBounds != null && it.fare != null }
        if (ride != null) return AssistDecision(AssistIntent.FARE, rides = listOf(ride.assistId))
    }
    if (recent.size != 2) return null
    if (differenceFollowup.matches(text) || !hypothetical.containsMatchIn(text) &&
        relativeFareQuestion.containsMatchIn(text) && (ac.containsMatchIn(text) || mini.containsMatchIn(text))
    ) return AssistDecision(AssistIntent.SAVINGS, rides = recent.map { it.assistId })
    if (otherRideFollowup.matches(text)) {
        val focus = memory.journey.rideChoice ?: memory.lastRecommendation ?: screen.selectedRide?.assistId ?: return null
        if (recent.none { it.assistId == focus }) return null
        val alternative = recent.singleOrNull { it.assistId != focus } ?: return null
        return AssistDecision(AssistIntent.COMFORT, rides = listOf(alternative.assistId))
    }
    return null
}
