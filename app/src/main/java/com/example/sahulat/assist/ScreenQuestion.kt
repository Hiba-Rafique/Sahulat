package com.example.sahulat.assist

import com.example.sahulat.guidance.GuidanceTarget
import com.example.sahulat.guidance.SemanticScreen
import java.util.Locale

private fun phrase(pattern: String) = Regex("(?<![\\p{L}\\p{N}])(?:$pattern)(?![\\p{L}\\p{N}])")

private val locator = phrase("where|which (?:button|control|field)|how (?:do|can|to)|point (?:me to|out)|kidhar|kahan|kaha|kaise|kaisay|kese|کہاں|کیسے|کون سا بٹن")
private val hypothetical = phrase("what (?:if|happens)|why|safe(?:ly)?|agar|kyun|kiya hoga|kya hoga|اگر|کیوں|کیا ہو ?گا|محفوظ")
private val fare = phrase("fare|price|offer|kiray[ae]|کرای[ہے]")
private val lower = phrase("reduce|lower|decrease|minus|kam|ghata(?:un|na)?|کم|گھٹا(?:ؤں|نا|ئیں)?|مائنس")
private val higher = phrase("raise|increase|plus|barha(?:un|na)?|بڑھا(?:ؤں|نا|ئیں)?|زیادہ|پلس")
private val payment = phrase("cash|payment|naq[ad]d?|نقد|کیش|ادائیگی")
private val pickup = phrase("pick ?up|pickup point|پک اپ|لینے کی جگہ|lene ki jagah")
private val destination = phrase("destination|manzil|منزل|جانا ہے")
private val autoAccept = phrase("auto[ -]?accept|آٹو ایکسپٹ|آٹو قبول|خود قبول")
private val findDrivers = phrase("""find drivers|driver dhoond\w*|ڈرائیور ڈھونڈ\p{L}*""")
private val which = phrase("which|what options|what (?:rides|cars)|(?:kon|kaun|koun) ?si|کون ?سی|کون ?کون سی")
private val ac = phrase("""a[ /.-]?c|air.condition\w*|اے سی|ایئر کنڈیشن\p{L}*""")
private val noAc = phrase("without|no ac|bina|baghair|nahi|بغیر|نہیں")
private val compare = phrase("""differences?|compar\w*|vs|versus|far[qk]|موازنہ|فرق""")
private val mini = phrase("mini|منی|مِنی")
private val rideTopic = phrase("rides?|cars?|gari|gaari|sawari|گاڑی|سواری")
private val budgetContext = phrase("budget|afford|within|under|up to|at most|max(?:imum)?|rupaye? mein|روپ[ےیہ] (?:میں|تک|سے کم)|بجٹ")
private val differentLimit = phrase("over|above|at least|more than|exactly|over budget|se zyada|kam az kam|سے زیادہ|کم از کم|پورے")

internal fun screenQuestion(query: String, screen: SemanticScreen): AssistDecision? {
    val text = query.lowercase(Locale.ROOT).replace('ي', 'ی').replace('ك', 'ک')
        .replace(Regex("[\\u064B-\\u065F\\u0670\\u200C\\u200D]"), "").replace(Regex("\\s+"), " ").trim()
    if (hypothetical.containsMatchIn(text)) return null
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
    if ((asksWhich || asksForRideOptions(text)) && budgetContext.containsMatchIn(text) &&
        !differentLimit.containsMatchIn(text)) {
        val budget = queryNumbers(text).singleOrNull()?.takeIf { it in 1..1_000_000 }
        if (budget != null) {
            return AssistDecision(AssistIntent.OPTIONS, budgetPkr = budget,
                acRequired = true.takeIf { ac.containsMatchIn(text) && !noAc.containsMatchIn(text) })
        }
    }
    if ((asksWhich || locator.containsMatchIn(text) && rideTopic.containsMatchIn(text)) &&
        ac.containsMatchIn(text) && !noAc.containsMatchIn(text)) {
        return AssistDecision(AssistIntent.AC_LOOKUP)
    }
    return null
}
