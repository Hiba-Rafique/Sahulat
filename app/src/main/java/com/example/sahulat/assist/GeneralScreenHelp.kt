package com.example.sahulat.assist

import android.content.Context
import com.example.sahulat.R
import com.example.sahulat.assist.EvidenceRole.*

internal data class GeneralScreenReply(val message: Int, val item: ScreenEvidenceItem? = null, val point: Boolean = false) {
    fun render(context: Context, evidence: ScreenEvidence): String {
        if (message == R.string.screen_summary) {
            val visible = evidence.items.distinctBy { ScreenEvidenceReader.normal(it.label) }.take(6)
            return context.getString(message, visible.joinToString(". ") { it.label })
        }
        if (item == null) return context.getString(message)
        val text = when (message) {
            R.string.screen_pickup_eta -> context.getString(message, item.value)
            R.string.screen_observed_fare -> context.getString(message, item.value)
            R.string.screen_status_searching, R.string.screen_status_assigned, R.string.screen_status_approaching,
            R.string.screen_status_arrived, R.string.screen_status_active, R.string.screen_status_cancelled,
            R.string.screen_status_complete ->
                context.getString(message)
            else -> context.getString(message, item.label)
        }
        return if (item.selected) text + " " + context.getString(R.string.screen_selected) else text
    }
}

internal data class DriverPickupFacts(
    val status: ScreenTopic, val minutes: Int?, val car: String?, val fare: Int?,
    val distanceKm: String? = null, val rememberedEstimate: Boolean = false, val statusVisible: Boolean = true,
) {
    fun render(context: Context, explainMissing: Boolean = false): String = buildList {
        add(context.getString(if (statusVisible) statusMessage.getValue(status) else R.string.pickup_current_ride))
        if (minutes != null && status != ScreenTopic.ARRIVED) add(context.getString(
            if (rememberedEstimate) R.string.pickup_previous_eta else R.string.driver_pickup_minutes, minutes))
        if (distanceKm != null && status != ScreenTopic.ARRIVED) add(context.getString(
            if (rememberedEstimate) R.string.pickup_previous_distance else R.string.pickup_distance, distanceKm))
        if (car != null) add(context.getString(R.string.driver_car_model, car))
        if (fare != null) add(context.getString(R.string.screen_observed_fare, fare))
        if (explainMissing && fare == null) add(context.getString(R.string.pickup_find_payment))
        if (explainMissing && car == null && minutes == null && distanceKm == null && status != ScreenTopic.ARRIVED) {
            add(context.getString(R.string.pickup_find_details))
        }
    }.joinToString(" ")
}

private val labeledCar = Regex("""(?i)^(?:car model|vehicle model|car)\s*:\s*([\p{L}\p{N}][\p{L}\p{N} .-]{1,35})$""")
private val carWithColor = Regex("""(?i)^(?:white|black|silver|grey|gray|blue|red|beige|brown) (?:[\p{L}\p{N}-]+ ){1,4}[\p{L}\p{N}-]+$""")
private val cashFare = Regex("""(?i)^(?:PKR|Rs\.?)\s*(\d{1,6})\s+cash$""")

internal fun pickupCarModel(label: String): String? =
    labeledCar.matchEntire(label)?.groupValues?.get(1) ?: label.takeIf(carWithColor::matches)

internal fun driverPickupFacts(evidence: ScreenEvidence): DriverPickupFacts? {
    if (evidence.items.any { it.topic in setOf(ScreenTopic.CANCEL_REASON, ScreenTopic.OFFERS) }) return null
    val status = evidence.items.mapNotNull { it.topic?.takeIf { topic -> topic in statusTopics } }
        .distinct().singleOrNull() ?: return null
    if (status !in setOf(ScreenTopic.ASSIGNED, ScreenTopic.APPROACHING, ScreenTopic.ARRIVED)) return null
    val minutes = evidence.items.filter { it.topic == ScreenTopic.PICKUP || it.topic == ScreenTopic.APPROACHING }
        .mapNotNull { it.value }.distinct().singleOrNull()
    val car = evidence.items.mapNotNull { pickupCarModel(it.label) }.distinct().singleOrNull()
    val fare = evidence.items.mapNotNull {
        if (it.topic == ScreenTopic.DISPLAYED_FARE) it.value else cashFare.matchEntire(it.label)?.groupValues?.get(1)?.toIntOrNull()
    }.distinct().singleOrNull()
    return DriverPickupFacts(status, minutes, car, fare)
}

private val pointCue = Regex("""(?i)\b(?:where|point|tap|click|press|find|which (?:button|control)|kahan|kidhar|dabao)\b|کہاں|دبائیں|دکھائیں""")
private val contextCue = Regex("""(?i)\b(?:screen|button|option|shown|display|mean|read|next|happening|what now|kya|agla)\b|اسکرین|اگلا|بٹن|کیا|پڑھ""")
private val readCue = Regex("""(?i)\b(?:read|summarize|what is (?:on|shown)|parh)\b|پڑھ|اسکرین پر کیا""")
private val referenceCue = Regex("""(?i)\b(?:this|that|it|yeh|ye|is ka)\b|یہ|اس کا""")
private val word = Regex("""[\p{L}\p{M}\p{N}]+""")
private val vagueAliases = setOf("to", "from", "find", "next", "done", "driver", "light", "dark")
private val statusTopics = setOf(ScreenTopic.SEARCHING, ScreenTopic.ASSIGNED, ScreenTopic.APPROACHING,
    ScreenTopic.ARRIVED, ScreenTopic.ACTIVE, ScreenTopic.CANCELLED, ScreenTopic.COMPLETED)
private val stateQuestion = Regex("""(?i)\b(?:happening|status|what now|kya ho raha)\b|کیا ہو رہا|حالت""")
private val tripStatusQuestion = Regex(
    """(?i)\b(?:driver|ride|trip)\b.{0,32}\b(?:status|assigned|arriv(?:ed|ing|al)|close|on the way|cancelled|canceled|complete|still waiting)\b|""" +
        """\b(?:looking for drivers|has (?:my|the) driver|how far (?:away )?is (?:my|the) driver)\b|ڈرائیور کہاں|ڈرائیور پہنچ|سفر ختم""",
)
private val statusMessage = mapOf(
    ScreenTopic.SEARCHING to R.string.screen_status_searching,
    ScreenTopic.ASSIGNED to R.string.screen_status_assigned,
    ScreenTopic.APPROACHING to R.string.screen_status_approaching,
    ScreenTopic.ARRIVED to R.string.screen_status_arrived,
    ScreenTopic.ACTIVE to R.string.screen_status_active,
    ScreenTopic.CANCELLED to R.string.screen_status_cancelled,
    ScreenTopic.COMPLETED to R.string.screen_status_complete,
)

internal fun asksAboutScreen(query: String) = pointCue.containsMatchIn(query) || contextCue.containsMatchIn(query)

internal fun asksAboutDriverPickup(query: String) = tripStatusQuestion.containsMatchIn(query) ||
    Regex("""(?i)\b(?:driver|pickup|how much|fare|payment|car|vehicle|minutes?|how far|ga[ar]+i|kiraya|kitn[ae] (?:door|minat))\b|ڈرائیور|گاڑی|کرایہ|کتنے منٹ|کتنی دور""")
        .containsMatchIn(query)

internal fun observedTripStatusReply(query: String, evidence: ScreenEvidence): GeneralScreenReply? {
    if (evidence.items.any { it.topic == ScreenTopic.CANCEL_CONFIRM }) {
        return GeneralScreenReply(R.string.driver_cancel_confirm).takeIf {
            stateQuestion.containsMatchIn(query) || query.contains("cancel", ignoreCase = true) || "منسوخ" in query
        }
    }
    if (evidence.items.any { it.topic == ScreenTopic.CANCEL_REASON }) {
        val message = if (evidence.items.any { it.topic == ScreenTopic.SKIP }) R.string.driver_cancel_sheet
            else R.string.driver_cancel_reason_only
        return GeneralScreenReply(message).takeIf {
            stateQuestion.containsMatchIn(query) || query.contains("cancel", ignoreCase = true) || "منسوخ" in query
        }
    }
    if (!(tripStatusQuestion.containsMatchIn(query) || stateQuestion.containsMatchIn(query))) return null
    val item = evidence.items.filter { it.topic in statusTopics }
        .distinctBy { it.topic }.singleOrNull() ?: return null
    return GeneralScreenReply(statusMessage.getValue(requireNotNull(item.topic)))
}

internal fun generalScreenReply(
    query: String,
    evidence: ScreenEvidence,
    previousItem: String? = null,
    summaryFallback: Boolean = true,
): GeneralScreenReply? {
    if (readCue.containsMatchIn(query)) return GeneralScreenReply(
        if (evidence.items.isEmpty()) R.string.screen_no_evidence else R.string.screen_summary,
    )
    val words = word.findAll(ScreenEvidenceReader.normal(query)).joinToString(" ") { it.value }
    fun contains(label: String) = (" " + ScreenEvidenceReader.normal(label) + " ") in " $words "
    val matched = evidence.items.filter { item ->
        val observed = ScreenEvidenceReader.normal(item.label)
        (observed !in vagueAliases && contains(observed)) ||
            item.topic?.labels?.any { it !in vagueAliases && contains(it) } == true ||
            item.topic == ScreenTopic.DARK_THEME && Regex("""(?i)\bdark (?:mode|theme)\b|ڈارک موڈ""").containsMatchIn(query) ||
            item.topic == ScreenTopic.LIGHT_THEME && Regex("""(?i)\blight (?:mode|theme)\b|لائٹ موڈ""").containsMatchIn(query)
    }
    if (matched.size > 1 || matched.singleOrNull()?.repeated == true) return GeneralScreenReply(R.string.screen_ambiguous)
    val item = matched.singleOrNull() ?: previousItem?.takeIf { referenceCue.containsMatchIn(query) }?.let { id ->
        evidence.items.singleOrNull { it.id == id && !it.repeated }
    } ?: if (stateQuestion.containsMatchIn(query)) evidence.items.singleOrNull { it.topic in statusTopics } else null
    if (item != null) {
        val message = when {
            !item.enabled -> R.string.screen_control_disabled
            item.value != null && item.topic == ScreenTopic.PICKUP -> R.string.screen_pickup_eta
            item.value != null && item.topic == ScreenTopic.DISPLAYED_FARE -> R.string.screen_observed_fare
            item.topic in statusTopics -> statusMessage.getValue(requireNotNull(item.topic))
            item.role == TOGGLE -> R.string.screen_explain_toggle
            item.role == FIELD -> R.string.screen_explain_field
            item.role == BUTTON -> R.string.screen_explain_button
            pointCue.containsMatchIn(query) -> R.string.screen_label_without_target
            else -> R.string.screen_explain_label
        }
        return GeneralScreenReply(message, item, item.canPoint && pointCue.containsMatchIn(query))
    }
    if (summaryFallback) return GeneralScreenReply(
        if (evidence.items.isEmpty()) R.string.screen_no_evidence else R.string.screen_summary,
    )
    return null
}
