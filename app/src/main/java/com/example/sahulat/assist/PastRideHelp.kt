package com.example.sahulat.assist

import com.example.sahulat.R
import com.example.sahulat.guidance.GuidanceTarget
import com.example.sahulat.guidance.InDriveScreen
import com.example.sahulat.guidance.PastTripStatus
import com.example.sahulat.guidance.SemanticScreen

internal enum class PastRideRequest(val goal: PassengerGoal?) {
    LOST_ITEM(PassengerGoal.LOST_ITEM),
    CONFIRM_LOST_ITEM(null),
    ISSUE(PassengerGoal.PAST_RIDE_ISSUE),
    RECEIPT(PassengerGoal.PAST_RIDE_RECEIPT),
}

private val missingItem = Regex(
    """\b(?:lost|misplaced|forgot|left behind|left)\s+(?:somethin[g]?|smth|(?:my|a|the)\s+(?!ride\b|driver\b|trip\b)\p{L}+)|""" +
        """\b(?:phone|wallet|bag|keys|item)\b.{0,24}\b(?:missing|left behind|lost|still (?:in|inside))\b|""" +
        """\b(?:get|recover|retrieve) (?:my |the )?(?:stuff|things|belongings|phone|wallet|bag|keys|item) (?:back|from)\b|""" +
        """(?:bhool ga[yi]|reh ga[yi]|kho ga[yi])|(?:بھول گ[یئے]|رہ گ[یئے]|کھو گ[یئے]|چھوٹ گ[یئے])""",
    RegexOption.IGNORE_CASE,
)
private val previousRide = Regex(
    """\b(?:(?:previous|prevuous|prev|past|last|earlier|completed) (?:\w+ ){0,2}(?:ride|trip|order)|(?:in|inside|on) (?:my |a |the |our )?(?:ride|car|cab|taxi)|ride history)\b|""" +
        """(?:pichl[ei] (?:ride|safar)|(?:gari|gaari|ride) (?:mein|main)|پچھل[ےی] (?:سفر|سواری)|(?:گاڑی|سواری) میں)""",
    RegexOption.IGNORE_CASE,
)
private val tripIssue = Regex(
    """\b(?:problem|issue|complaint|report|overcharged|charged|wrong fare|extra fare|refund|bad experience)\b|""" +
        """(?:masla|shikayat|ziyada kiraya|شکایت|مسئلہ|زیادہ کرایہ)""",
    RegexOption.IGNORE_CASE,
)
private val receipt = Regex("""\b(?:receipt|invoice|proof of payment|raseed|rasid)\b|رسید""", RegexOption.IGNORE_CASE)
private val confirmation = Regex(
    """(?:yes(?: please| i did| it was)?|yeah|yep|right|correct|in (?:the |my )?(?:last |previous )?(?:ride|car)|haan|han|ji|ہاں|جی|گاڑی میں)""",
    RegexOption.IGNORE_CASE,
)
private val refusal = Regex("""(?:no|nope|not the ride|nahi|nahin|نہیں)""", RegexOption.IGNORE_CASE)
private val followup = Regex(
    """(?:guide me|show me(?: how| where)?|can you show me|could you show me|(?:what (?:can|should|do) i (?:say|write|tell them))|""" +
        """kya likhun|unhein kya kahun|کیا لکھوں|انہیں کیا بتاؤں|مجھے دکھائیں)""",
    RegexOption.IGNORE_CASE,
)
private val spokenPunctuation = Regex("""[\s,.?!؟۔،]+""")

internal fun pastRideRequest(query: String, screen: InDriveScreen): PastRideRequest? {
    val hasTrip = previousRide.containsMatchIn(query) ||
        screen == InDriveScreen.ORDER_HISTORY || screen == InDriveScreen.TRIP_DETAILS
    return when {
        missingItem.containsMatchIn(query) -> if (hasTrip) PastRideRequest.LOST_ITEM else PastRideRequest.CONFIRM_LOST_ITEM
        hasTrip && tripIssue.containsMatchIn(query) -> PastRideRequest.ISSUE
        receipt.containsMatchIn(query) -> PastRideRequest.RECEIPT
        else -> null
    }
}

internal fun confirmsLostItem(query: String): Boolean? {
    val phrase = query.replace(spokenPunctuation, " ").trim()
    return when {
        confirmation.matches(phrase) -> true
        refusal.matches(phrase) -> false
        else -> null
    }
}

internal fun continuesPastRide(query: String) = followup.matches(query.replace(spokenPunctuation, " ").trim())

internal val PassengerGoal.isPastRideHelp: Boolean
    get() = this == PassengerGoal.HISTORY || this == PassengerGoal.LOST_ITEM ||
        this == PassengerGoal.PAST_RIDE_ISSUE || this == PassengerGoal.PAST_RIDE_RECEIPT

internal fun PassengerGoal.pastRideStep(screen: SemanticScreen): PassengerStep? {
    fun point(target: GuidanceTarget, fallback: Int) = if (target in screen.controls) {
        PassengerStep(target.instruction, target)
    } else PassengerStep(fallback)
    return when (screen.screen) {
        InDriveScreen.HOME -> point(GuidanceTarget.OPEN_MENU, R.string.trip_go_to_history)
        InDriveScreen.SIDE_MENU -> point(GuidanceTarget.ORDER_HISTORY, R.string.trip_go_to_history)
            .takeUnless { this == PassengerGoal.HISTORY && it.target == null }
            ?.copy(message = R.string.trip_go_to_history)
        InDriveScreen.ORDER_HISTORY -> PassengerStep(R.string.trip_choose_ride)
        InDriveScreen.TRIP_DETAILS -> {
            if (this == PassengerGoal.HISTORY) {
                PassengerStep(R.string.trip_details)
            } else if (this == PassengerGoal.PAST_RIDE_RECEIPT) {
                point(GuidanceTarget.TRIP_RECEIPT, R.string.trip_find_receipt)
            } else {
                val step = point(GuidanceTarget.TRIP_SUPPORT, R.string.trip_find_support)
                if (this == PassengerGoal.LOST_ITEM && step.target != null) step.copy(message = R.string.trip_lost_open_support)
                else step
            }
        }
        InDriveScreen.UNKNOWN -> PassengerStep(when (this) {
            PassengerGoal.LOST_ITEM -> R.string.trip_lost_support_message
            PassengerGoal.PAST_RIDE_RECEIPT -> R.string.trip_find_receipt
            PassengerGoal.HISTORY -> R.string.trip_choose_ride
            else -> R.string.trip_issue_support_message
        })
        else -> PassengerStep(R.string.trip_return_home)
    }
}

private val tripStatusQuestion = Regex(
    """(?i)\b(?:status|was (?:it|(?:this|the)(?: (?:ride|trip))?) (?:completed|cancell?ed)|did (?:this|the) ride finish|safar hua|ride cancel hui)\b|سفر کی حالت|سفر مکمل ہوا|سواری منسوخ""",
)
private val repeatRide = Regex("""(?i)\b(?:repeat ride|same route|repeat (?:the|this) (?:ride|trip))\b|وہی سفر|دوبارہ سواری""")
private val returnRide = Regex("""(?i)\b(?:return route|reverse (?:the )?route|wapas ka rasta)\b|واپسی کا راستہ""")
private val cityHistory = Regex("""(?i)\b(?:city rides|city ride filter|filter.{0,12}city|shehri rides?)\b|شہری سواریاں|شہر کی سواریاں""")

internal fun rideHistoryQuestion(query: String, screen: SemanticScreen): PassengerStep? = when (screen.screen) {
    InDriveScreen.ORDER_HISTORY -> if (cityHistory.containsMatchIn(query)) {
        PassengerStep(R.string.trip_city_filter,
            GuidanceTarget.HISTORY_CITY_RIDES.takeIf { it in screen.controls })
    } else null
    InDriveScreen.TRIP_DETAILS -> when {
        repeatRide.containsMatchIn(query) && returnRide.containsMatchIn(query) -> PassengerStep(R.string.trip_route_choices)
        repeatRide.containsMatchIn(query) -> PassengerStep(R.string.trip_repeat_explain)
        returnRide.containsMatchIn(query) -> PassengerStep(R.string.trip_return_explain)
        tripStatusQuestion.containsMatchIn(query) -> PassengerStep(when (screen.pastTripStatus) {
            PastTripStatus.COMPLETED -> R.string.screen_status_complete
            PastTripStatus.CANCELLED -> R.string.screen_status_cancelled
            null -> R.string.trip_status_unknown
        })
        else -> null
    }
    else -> null
}
