package com.example.sahulat.assist

import com.example.sahulat.R
import com.example.sahulat.guidance.GuidanceTarget
import com.example.sahulat.guidance.GuidanceTarget.*
import com.example.sahulat.guidance.InDriveScreen
import com.example.sahulat.guidance.InDriveScreen.*
import com.example.sahulat.guidance.SemanticScreen
import com.example.sahulat.guidance.GuidanceGoal
import com.example.sahulat.guidance.TaskGuidance
import com.example.sahulat.voice.VoiceIntent

internal enum class PassengerGoal(val finalControl: GuidanceTarget, val destination: InDriveScreen? = null) {
    MAP(CHOOSE_ON_MAP, MAP_LOCATION),
    SAVED(SAVED_TAB),
    EDIT_PICKUP(FROM),
    EDIT_DESTINATION(TO),
    CASH(CASH_OPTION, PAYMENT_SELECTION),
    EASYPAISA(EASYPAISA_OPTION, PAYMENT_SELECTION),
    JAZZCASH(JAZZCASH_OPTION, PAYMENT_SELECTION),
    DRIVER_COMMENT(COMMENTS, RIDE_PREFERENCES),
    GROUP_RIDE(MORE_PASSENGERS, RIDE_PREFERENCES),
    HISTORY(GuidanceTarget.ORDER_HISTORY, InDriveScreen.ORDER_HISTORY),
    LOST_ITEM(TRIP_SUPPORT),
    PAST_RIDE_ISSUE(TRIP_SUPPORT),
    PAST_RIDE_RECEIPT(TRIP_RECEIPT),
    MANAGE_PLACES(GuidanceTarget.SAVED_PLACES, InDriveScreen.SAVED_PLACES),
    VIEW_PROFILE(GuidanceTarget.PROFILE, InDriveScreen.PROFILE),
    APP_SETTINGS(GuidanceTarget.SETTINGS, InDriveScreen.SETTINGS),
    LANGUAGE(APP_LANGUAGE, InDriveScreen.SETTINGS),
    APPEARANCE(APP_APPEARANCE, InDriveScreen.SETTINGS),
    DISTANCE_UNITS(APP_DISTANCE, InDriveScreen.SETTINGS),
    LOCATION_SHARING(APP_LOCATION, InDriveScreen.SETTINGS),
    HELP(SUPPORT),
    ALERTS(NOTIFICATIONS),
    SAFETY_TIPS(SAFETY, InDriveScreen.SAFETY_CENTER),
    DRIVER_VERIFICATION(DRIVER_VERIFICATION_TIP, InDriveScreen.SAFETY_CENTER),
    INTERCITY_TRIP(INTERCITY_SEARCH, INTERCITY),
    INTERCITY_DELIVERY(INTERCITY_PARCEL, INTERCITY),
    COURIER_DELIVERY(COURIER_TO, COURIERS),
    FREIGHT_ORDER(FREIGHT_FROM, FREIGHT),
}

private val topics = mapOf(
    PassengerGoal.MAP to """choose on (?:the )?map|(?:pin|mark|pick|set|select).{0,24}(?:on (?:the )?map)|naqsh[ae] (?:pe|par)|نقشے پر""",
    PassengerGoal.SAVED to """saved (?:address|destination|location|home|work)|saved tab|(?:use|pick) (?:a |my )?saved (?:place|stop)|save ki hui jagah|محفوظ پت[ہ ے]|محفوظ جگہ""",
    PassengerGoal.EDIT_PICKUP to """(?:change|fix|edit|wrong|correct|move|different).{0,24}(?:\bpick[ -]?up\b|\bfrom field\b)|\bpick[ -]?up\b.{0,20}(?:wrong|change)|pickup (?:badlo|galat)|لینے کی جگہ بدل|پک اپ (?:غلط|بدل)""",
    PassengerGoal.EDIT_DESTINATION to """(?:change|fix|edit|wrong|correct|different).{0,24}(?:\bdestination\b|\bto field\b)|\bdestination\b.{0,20}(?:wrong|change)|manzil (?:badlo|galat)|منزل (?:غلط|بدل)""",
    PassengerGoal.CASH to """(?:only|just) (?:have )?cash|(?:pay|use|select|choose).{0,20}\bcash\b|\bcash\s*(?:se|mein|main)|صرف نقد|نقد (?:میں|دینا|دے|ادا)""",
    PassengerGoal.EASYPAISA to """\beasy\s*paisa\b|ایزی پیسہ""",
    PassengerGoal.JAZZCASH to """\bjazz\s*cash\b|جاز کیش""",
    PassengerGoal.DRIVER_COMMENT to """\bcomments?\b|(?:leave|add|write).{0,18}(?:a )?(?:note|message).{0,24}driver|driver ko (?:note|paigham)|ڈرائیور کے لیے (?:نوٹ|پیغام)""",
    PassengerGoal.GROUP_RIDE to """more than (?:4|four) passengers|(?:5|five|6|six) (?:people|passengers)|paanch (?:log|musafir)|چار سے زیادہ مسافر|پانچ (?:لوگ|مسافر)""",
    PassengerGoal.HISTORY to """order history|ride history|(?:past|previous|old) (?:rides|orders|trips)|purani rides|pichl[ei] (?:ride|safar)|پچھل[ےی] (?:سفر|سواریاں)|سفر کی تاریخ""",
    PassengerGoal.MANAGE_PLACES to """saved places|manage saved|(?:edit|remove|rename|delete).{0,18}saved (?:address|place|location)|mahfooz maqamat|محفوظ مقامات""",
    PassengerGoal.VIEW_PROFILE to """\b(?:my |open |show )?profile\b|meri profile|پروفائل""",
    PassengerGoal.APP_SETTINGS to """\bsettings\b|setting(?:s)? kahan|ترتیبات|سیٹنگز""",
    PassengerGoal.LANGUAGE to """(?:app|change|switch).{0,16}\blanguage\b|zaban badal|زبان بدل""",
    PassengerGoal.APPEARANCE to """\b(?:dark mode|light mode|screen theme|app theme|appearance)\b|dark (?:kar|karo)|ڈارک موڈ|ظاہری شکل""",
    PassengerGoal.DISTANCE_UNITS to """\b(?:distance units|kilomet(?:er|re)s? instead of miles|miles instead of kilomet(?:er|re)s?|switch to miles|switch to kilomet(?:er|re)s?)\b|فاصلے کی اکائی|میل کی جگہ کلومیٹر""",
    PassengerGoal.LOCATION_SHARING to """\b(?:location sharing|(?:share|sharing|see) my (?:live )?location|who (?:sees|can see) my location)\b|location share|میری جگہ کون دیکھ|مقام شیئر""",
    PassengerGoal.HELP to """(?:contact|open|find|customer) (?:help|support)|help cent[er]{2}|support kahan|مدد کا مرکز|سپورٹ""",
    PassengerGoal.ALERTS to """\bnotifications\b|اطلاعات""",
    PassengerGoal.SAFETY_TIPS to """\b(?:safety tips|safety center|safety centre|inDrive safety)\b|safety tips kahan|حفاظتی مشورے|حفاظت کا صفحہ""",
    PassengerGoal.DRIVER_VERIFICATION to """\b(?:driver(?:s)? verification|how (?:are|does inDrive) drivers? (?:get )?(?:verified|checked)|how does inDrive verify drivers?)\b|driver ki tasdeeq|ڈرائیور کی تصدیق""",
    PassengerGoal.INTERCITY_TRIP to """\b(?:intercity|city[- ]to[- ]city|ride to another city|travel between cities|go to another city)\b|doosre shehar jana|دوسرے شہر جانا|شہر سے شہر""",
    PassengerGoal.FREIGHT_ORDER to """\b(?:freight|cargo van|move (?:my |the )?furniture|haul (?:my |the )?furniture|truck for moving|heavy cargo)\b|saman le jana|مال برداری|فرنیچر منتقل""",
).mapValues { (_, pattern) -> Regex(pattern, RegexOption.IGNORE_CASE) }

internal fun passengerGoal(query: String): PassengerGoal? =
    (topics.filterValues { it.containsMatchIn(query) }.keys + listOfNotNull(parcelDeliveryGoal(query))).let { matches ->
        val settings = if (matches.any { it.settingsControl }) matches - PassengerGoal.APP_SETTINGS else matches
        val specific = if (PassengerGoal.MANAGE_PLACES in settings) settings - PassengerGoal.SAVED else settings
        val safety = if (PassengerGoal.DRIVER_VERIFICATION in specific) specific - PassengerGoal.SAFETY_TIPS else specific
        if (PassengerGoal.INTERCITY_DELIVERY in safety) {
            (safety - PassengerGoal.INTERCITY_TRIP - PassengerGoal.COURIER_DELIVERY).singleOrNull()
        } else safety.singleOrNull()
    }

private val PassengerGoal.settingsControl: Boolean
    get() = this == PassengerGoal.LANGUAGE || this == PassengerGoal.APPEARANCE ||
        this == PassengerGoal.DISTANCE_UNITS || this == PassengerGoal.LOCATION_SHARING

internal fun requiresCash(query: String) = Regex(
    """(?:only|just) (?:have )?cash|cash only|(?:want|need) to pay (?:in |with )?cash|sirf cash|صرف نقد""",
    RegexOption.IGNORE_CASE,
).containsMatchIn(query)

private val cashRideClause = Regex(
    """\s+(?:and|but) (?:i (?:only|just) have cash|i (?:need|want) to pay (?:in |with )?cash|i(?:['’]ll| will) pay (?:in |with )?cash|cash only)$|""" +
        """\s+(?:aur|lekin) (?:sirf cash hai|cash se dena hai)$|\s+(?:اور|لیکن) (?:صرف نقد ہے|نقد دینا ہے)$""",
    RegexOption.IGNORE_CASE,
)

internal fun cashRideRequest(query: String): VoiceIntent.Goal? {
    val phrase = query.trim().trimEnd('.', '!', '?', '۔', '؟').trim()
    val cash = cashRideClause.find(phrase) ?: return null
    val ride = phrase.substring(0, cash.range.first).trimEnd(' ', ',', '،')
    return (initialVoiceGoal(ride) as? VoiceIntent.Goal)?.takeIf { it.goal.comparesFares }
}

internal data class PassengerStep(
    val message: Int, val target: GuidanceTarget? = null, val followUp: FollowUpKind? = null,
)

internal val PassengerGoal.repairsRoute: Boolean
    get() = this == PassengerGoal.EDIT_PICKUP || this == PassengerGoal.EDIT_DESTINATION || this == PassengerGoal.SAVED

internal fun PassengerGoal.finishesOnTransition(previous: InDriveScreen, next: SemanticScreen): Boolean {
    if (next.screen == UNKNOWN || next.screen == previous) return false
    if (this == PassengerGoal.INTERCITY_TRIP && next.screen == INTERCITY_ROUTE) return false
    if (this == PassengerGoal.HISTORY && previous == InDriveScreen.ORDER_HISTORY && next.screen == TRIP_DETAILS) return false
    val returnedToFare = repairsRoute && previous in setOf(ROUTE_SELECTION, MAP_LOCATION) &&
        next.screen in setOf(FARE_SELECTION, RIDE_OPTIONS)
    return returnedToFare || previous == destination ||
        previous == SIDE_MENU && destination == null && step(next) == null
}

private val greeting = Regex(
    """(?:(?:hi|hello|hey|salam|assalam o alaikum|سلام|السلام علیکم)(?: how are you)?|how are you|کیسے ہو|آپ کیسے ہیں)""",
    RegexOption.IGNORE_CASE,
)
private val rideForSomeone = Regex(
    """(?:i (?:want|need|would like) (?:to (?:get|book) )?|(?:can you )?(?:get|find|book)(?: me)? )""" +
        """(?:a |the )?(?:ride|car) for (?:my )?(?:mother|mum|mom|dad|father|parent)|""" +
        """(?:mujhe )?(?:ammi|ami|walida|abbu|abb[uoa]) (?:ke liye|k liye) (?:ride|gari) chahiye|""" +
        """(?:مجھے )?(?:امی|امّی|والدہ|ابو|والد) کے لیے (?:ایک )?(?:سواری|گاڑی) چاہیے""",
    RegexOption.IGNORE_CASE,
)
private val conversationalPunctuation = Regex("""[\s,.?!؟۔،]+""")

internal fun passengerConversation(query: String): PassengerStep? {
    val phrase = query.replace(conversationalPunctuation, " ").trim()
    return when {
        greeting.matches(phrase) -> PassengerStep(R.string.assist_greeting, followUp = FollowUpKind.DESTINATION)
        rideForSomeone.matches(phrase) -> PassengerStep(R.string.assist_passenger_preference, followUp = FollowUpKind.RIDE_PRIORITY)
        else -> null
    }
}

internal fun PassengerGoal.step(screen: SemanticScreen): PassengerStep? {
    if (isPastRideHelp) return pastRideStep(screen)
    if (repairsRoute) return routeRepairStep(screen)
    serviceStep(screen)?.let { return it }
    if (this in setOf(PassengerGoal.CASH, PassengerGoal.EASYPAISA, PassengerGoal.JAZZCASH,
            PassengerGoal.DRIVER_COMMENT, PassengerGoal.GROUP_RIDE) && screen.screen in setOf(HOME, ROUTE_SELECTION)
    ) {
        return TaskGuidance.plan(screen, GuidanceGoal.BOOK).target?.let { PassengerStep(it.target.instruction, it.target) }
    }
    val target = when (this) {
        PassengerGoal.MAP -> when (screen.screen) {
            HOME -> DESTINATION
            ROUTE_SELECTION -> CHOOSE_ON_MAP
            MAP_LOCATION -> MAP_DONE.takeIf(screen.controls::containsKey)
            else -> null
        }
        PassengerGoal.CASH, PassengerGoal.EASYPAISA, PassengerGoal.JAZZCASH -> when (screen.screen) {
            FARE_SELECTION, RIDE_OPTIONS -> PAYMENT
            PAYMENT_SELECTION -> {
                if (screen.selectedPayment == finalControl) return PassengerStep(R.string.coverage_payment_selected)
                finalControl
            }
            else -> null
        }
        PassengerGoal.DRIVER_COMMENT, PassengerGoal.GROUP_RIDE -> when (screen.screen) {
            FARE_SELECTION, RIDE_OPTIONS -> OPEN_RIDE_PREFERENCES
            RIDE_PREFERENCES -> finalControl
            else -> null
        }
        PassengerGoal.SAFETY_TIPS, PassengerGoal.DRIVER_VERIFICATION -> when (screen.screen) {
            HOME -> OPEN_MENU
            SIDE_MENU -> SAFETY
            SAFETY_CENTER -> DRIVER_VERIFICATION_TIP.takeIf { this == PassengerGoal.DRIVER_VERIFICATION }
            else -> null
        }
        else -> when (screen.screen) {
            HOME -> OPEN_MENU
            SIDE_MENU -> if (settingsControl) GuidanceTarget.SETTINGS else finalControl
            InDriveScreen.SETTINGS -> finalControl.takeIf { settingsControl }
            else -> null
        }
    }
    if (target != null && target in screen.controls) {
        val message = when (target) {
            PAYMENT -> R.string.ai_use_payment
            MORE_PASSENGERS -> when (screen.morePassengers) {
                true -> R.string.coverage_more_passengers_on
                false -> R.string.coverage_more_passengers_off
                null -> target.instruction
            }
            else -> target.instruction
        }
        return PassengerStep(message, target)
    }
    if (screen.screen == destination) {
        val message = when {
            this == PassengerGoal.MAP -> R.string.coverage_map_waiting
            screen.screen == PAYMENT_SELECTION && finalControl !in screen.availablePayments -> R.string.coverage_payment_unavailable
            screen.screen == PAYMENT_SELECTION -> R.string.coverage_payment_unconfirmed
            this == PassengerGoal.DRIVER_VERIFICATION -> R.string.safety_tip_unavailable
            settingsControl || this in setOf(PassengerGoal.DRIVER_COMMENT, PassengerGoal.GROUP_RIDE) ->
                R.string.coverage_control_unavailable
            else -> screen.screen.message
        }
        return PassengerStep(message)
    }
    return null
}

private fun PassengerGoal.routeRepairStep(screen: SemanticScreen): PassengerStep? {
    fun point(target: GuidanceTarget, message: Int, unavailable: Int) =
        if (target in screen.controls) PassengerStep(message, target) else PassengerStep(unavailable)
    return when (screen.screen) {
        HOME -> point(DESTINATION, DESTINATION.instruction, R.string.route_find_fields)
        FARE_SELECTION, RIDE_OPTIONS -> point(FARE_EDIT_BACK, FARE_EDIT_BACK.instruction, R.string.route_back_to_edit)
        ROUTE_SELECTION -> when (this) {
            PassengerGoal.EDIT_PICKUP -> point(FROM, R.string.route_edit_pickup, R.string.route_find_fields)
            PassengerGoal.EDIT_DESTINATION -> point(TO, R.string.route_edit_destination, R.string.route_find_fields)
            else -> if (screen.controls[SAVED_TAB]?.isSelected == true) PassengerStep(R.string.route_choose_saved)
                else point(SAVED_TAB, R.string.route_open_saved, R.string.route_find_saved)
        }
        else -> null
    }
}

private val routeResultQuestion = Regex(
    """\b(?:which (?:one|result|address|pin)|same (?:name|address)|similar (?:results|addresses)|different (?:result|address))\b|konsa result|kaunsa pata|کون سا پتہ|ایک جیسے پتے""",
    RegexOption.IGNORE_CASE,
)

private val addStopQuestion = Regex(
    """\b(?:(?:add|insert|make) (?:an? |another )?(?:extra |additional )?stop|stop somewhere (?:on the way|first)|""" +
        """(?:aik|ek) aur stop|raaste mein rukna)\b|راستے میں رکنا|ایک اور جگہ شامل|ایک اور اسٹاپ""",
    RegexOption.IGNORE_CASE,
)

internal fun passengerScreenQuestion(query: String, screen: SemanticScreen): PassengerStep? {
    rideHistoryQuestion(query, screen)?.let { return it }
    serviceScreenQuestion(query, screen)?.let { return it }
    if (addStopQuestion.containsMatchIn(query)) {
        when (screen.screen) {
            FARE_SELECTION, RIDE_OPTIONS -> return PassengerStep(R.string.route_add_stop)
            ROUTE_SELECTION -> if (TO in screen.controls && FROM !in screen.controls) {
                return PassengerStep(R.string.route_search_stop, TO)
            } else return PassengerStep(R.string.route_before_stop)
            else -> Unit
        }
    }
    if (screen.screen == ROUTE_SELECTION && routeResultQuestion.containsMatchIn(query)) {
        return PassengerStep(R.string.route_compare_results)
    }
    if (screen.screen == MAP_LOCATION && Regex(
            """current location|my location|meri location|موجودہ جگہ|اپنی جگہ""", RegexOption.IGNORE_CASE,
        ).containsMatchIn(query)
    ) {
        return if (MAP_CURRENT_LOCATION in screen.controls) PassengerStep(
            MAP_CURRENT_LOCATION.instruction, MAP_CURRENT_LOCATION,
        ) else PassengerStep(R.string.coverage_control_unavailable)
    }
    if (screen.screen == RIDE_PREFERENCES && Regex(
            """auto[- ]?accept|khud.*qabool|خود.*قبول|آٹو""", RegexOption.IGNORE_CASE,
        ).containsMatchIn(query)
    ) return PassengerStep(R.string.coverage_auto_on_fare)
    return null
}
