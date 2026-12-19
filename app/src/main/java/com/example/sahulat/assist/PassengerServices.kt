package com.example.sahulat.assist

import com.example.sahulat.R
import com.example.sahulat.guidance.GuidanceTarget
import com.example.sahulat.guidance.GuidanceTarget.*
import com.example.sahulat.guidance.InDriveScreen.*
import com.example.sahulat.guidance.SemanticScreen

private val parcel = Regex(
    """(?i)\b(?:parcels?|parsals?|packages?|packets?|envelopes?|lifaf[ae]|dastavez)\b|پارسل|پی(?:کج|کیج|کٹ)|پیکٹ|لفاف[ہے]|دستاویز""",
)
private val dispatchParcel = Regex(
    """(?i)\b(?:send(?:ing)?|deliver(?:y|ed|ing)?|ship(?:ping)?|dispatch|pick[ -]?up|drop[ -]?off|""" +
        """bhej\w*|bhijw\w*|p[ao]h[au]nch\w*)\b|بھیج\p{L}*|بھجوا\p{L}*|پہنچا\p{L}*|ڈی?لیور\p{L}*""",
)
private val courier = Regex("""(?i)\b(?:couriers?|kuri[ey]r)\b|کوریئر|کورئیر""")
private val intercityShipment = Regex(
    """(?i)\b(?:another city|between cities|intercity|city[- ]to[- ]city|d[ou]+s[er]+[aei] (?:sheh[ae]r|shah[ae]r))\b|دوسرے شہر|شہر سے شہر""",
)
private val existingOrDeclinedDelivery = Regex(
    """(?i)\b(?:track(?:ing)?|delivery status|already (?:sent|delivered)|was delivered|where(?:'s| is) my (?:parcel|package)|""" +
        """(?:don't|do not) (?:want to )?(?:send|deliver|ship)|(?:deliver|bhej\w*) (?:nahi|nahin|nhi)|deliver (?:ho )?gaya)\b|""" +
        """کہاں پہنچا|پہنچ گیا|ڈلیوری کی حالت|نہیں (?:بھیج|بھجوا)|(?:بھیج|بھجوا)\p{L}* نہیں""",
)

internal fun parcelDeliveryGoal(query: String): PassengerGoal? {
    if (existingOrDeclinedDelivery.containsMatchIn(query)) return null
    if (intercityShipment.containsMatchIn(query) && (parcel.containsMatchIn(query) || courier.containsMatchIn(query))) {
        return PassengerGoal.INTERCITY_DELIVERY
    }
    return PassengerGoal.COURIER_DELIVERY.takeIf {
        courier.containsMatchIn(query) || parcel.containsMatchIn(query) && dispatchParcel.containsMatchIn(query)
    }
}

internal val PassengerGoal.deliveryIntro: Int?
    get() = when (this) {
        PassengerGoal.COURIER_DELIVERY -> R.string.service_courier_intro
        PassengerGoal.INTERCITY_DELIVERY -> R.string.service_intercity_delivery_intro
        else -> null
    }

internal fun PassengerGoal.serviceStep(screen: SemanticScreen): PassengerStep? {
    val doorway = when (this) {
        PassengerGoal.INTERCITY_TRIP, PassengerGoal.INTERCITY_DELIVERY -> OPEN_INTERCITY
        PassengerGoal.COURIER_DELIVERY -> OPEN_COURIERS
        PassengerGoal.FREIGHT_ORDER -> OPEN_FREIGHT
        else -> return null
    }
    val target = when (screen.screen) {
        HOME -> OPEN_MENU
        SIDE_MENU -> doorway
        destination -> finalControl
        INTERCITY_ROUTE -> {
            if (this != PassengerGoal.INTERCITY_TRIP) return PassengerStep(R.string.service_intercity_route)
            val to = screen.controls[INTERCITY_TO]
            if (to?.isFocused == true || INTERCITY_FROM !in screen.controls) INTERCITY_TO else INTERCITY_FROM
        }
        else -> return PassengerStep(R.string.service_return_home)
    }
    val unavailable = if (screen.screen == destination || screen.screen == INTERCITY_ROUTE) screen.screen.message
        else R.string.service_return_home
    return screen.pointTo(target, unavailable)
}

private val freightQuestions = mapOf(
    FREIGHT_FROM to """\b(?:pickup|pick up|departure|from field|collection address)\b|پک اپ|لینے کی جگہ""",
    FREIGHT_TO to """\b(?:destination|drop[ -]?off|delivery address|to field)\b|منزل|پہنچانے کا پتہ""",
    FREIGHT_CARGO to """\b(?:cargo|load|item) (?:description|details)|(?:describe|explain) (?:the |my )?(?:cargo|load|items)|what (?:am i|i.m) moving\b|سامان کی تفصیل""",
    FREIGHT_VEHICLE to """\b(?:vehicle type|truck type|choose a truck|what (?:kind|size) of truck)\b|گاڑی کی قسم""",
    FREIGHT_FAST_PICKUP to """\b(?:fast pickup|as soon as possible|right away|jaldi pickup|jaldi uthana)\b|فوری پک اپ|فوراً اٹھانا""",
    FREIGHT_SCHEDULE to """\b(?:schedule|later|tomorrow|date and time|kal uthana|waqt chunn?a)\b|بعد میں|شیڈول|وقت چن""",
).mapValues { (_, pattern) -> Regex(pattern, RegexOption.IGNORE_CASE) }

private val courierQuestions = mapOf(
    COURIER_PICKUP to """\b(?:pick[ -]?up|collection (?:point|address)|kahan se (?:uthana|lena)|(?:parcel|package) kahan se)\b|لینے کی جگہ|پک اپ|کہاں سے (?:لینا|اٹھانا)""",
    COURIER_TO to """\b(?:delivery address|drop[ -]?off|where (?:does|should) (?:it|the parcel) go|where to deliver|kahan (?:bhejna|pohanchana))\b|پہنچانے کا پتہ|کہاں (?:بھیجنا|پہنچانا)""",
    COURIER_DETAILS to """\b(?:enter details|parcel details|recipient details|package details|parcel ki tafseel)\b|پارسل کی تفصیل|تفصیلات درج""",
).mapValues { (_, pattern) -> Regex(pattern, RegexOption.IGNORE_CASE) }

private val reviewDelivery = Regex(
    """\b(?:review|double.check|check (?:my|the|this) (?:details|order|delivery)|before (?:i )?(?:submit|send the request)|bhejne se pehle)\b|بھیجنے سے پہلے|تفصیل چیک""",
    RegexOption.IGNORE_CASE,
)
private val pickupTiming = Regex("""\b(?:pickup times?|when (?:can|will)|pickup ka waqt)\b|پک اپ کا وقت|کب اٹھا""",
    RegexOption.IGNORE_CASE)

internal fun serviceScreenQuestion(query: String, screen: SemanticScreen): PassengerStep? {
    val questions = when (screen.screen) {
        FREIGHT -> freightQuestions
        COURIERS -> courierQuestions
        else -> return null
    }
    val freight = screen.screen == FREIGHT
    val topics = questions.filterValues { it.containsMatchIn(query) }.keys
    if (reviewDelivery.containsMatchIn(query)) {
        return PassengerStep(if (freight) R.string.service_freight_review else R.string.service_courier_review)
    }
    if (freight && (topics.isEmpty() || topics == setOf(FREIGHT_FROM)) && pickupTiming.containsMatchIn(query)) {
        return PassengerStep(R.string.service_freight_timing_choices)
    }
    val target = (if (freight && topics.any { it == FREIGHT_SCHEDULE || it == FREIGHT_FAST_PICKUP })
        topics - FREIGHT_FROM else topics).singleOrNull() ?: return null
    val fallback = when (target) {
        COURIER_PICKUP -> R.string.service_courier_find_pickup
        COURIER_DETAILS -> R.string.service_courier_find_details
        FREIGHT_SCHEDULE, FREIGHT_FAST_PICKUP -> R.string.service_freight_find_timing
        else -> if (freight) R.string.service_freight_find_field else R.string.service_couriers
    }
    return screen.pointTo(target, fallback)
}

private fun SemanticScreen.pointTo(target: GuidanceTarget, whenUnavailable: Int): PassengerStep =
    if (target in controls) PassengerStep(target.instruction, target) else PassengerStep(whenUnavailable)
