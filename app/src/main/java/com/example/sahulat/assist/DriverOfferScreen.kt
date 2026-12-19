package com.example.sahulat.assist

import android.content.Context
import com.example.sahulat.R
import com.example.sahulat.accessibility.ScreenBounds
import com.example.sahulat.accessibility.ScreenSnapshot
import com.example.sahulat.guidance.FareKind
import com.example.sahulat.guidance.FareParser
import com.example.sahulat.guidance.GuidanceExplanations
import java.math.BigDecimal

internal object DriverOfferScreen {
    private val amount = Regex("(?i)^(PKR|Rs\\.?)\\s*[0-9,]+(?:\\.[0-9]{1,2})?$")
    private val eta = Regex("(?i)^([0-9]{1,3})\\s*(?:min|minutes?)$")
    private val stats = Regex("""(?i)(?:^|[★⭐]\s*)([0-5](?:\.[0-9]{1,2})?)\s+([0-9,]+)\s+rides?$""")
    private val priceAndEta = Regex("(?i)^((?:PKR|Rs\\.?)\\s*[0-9,]+(?:\\.[0-9]{1,2})?)\\s+([0-9]{1,3})\\s*(?:min|minutes?)$")

    fun stage(snapshot: ScreenSnapshot, viewport: ScreenBounds): TripStage? {
        val area = snapshot.windowBounds.intersect(viewport) ?: return null
        val labels = snapshot.nodes.asSequence().filter { it.isVisibleToUser && it.bounds.intersect(area) != null }
            .flatMap { sequenceOf(it.text, it.contentDescription).filterNotNull() }
            .map(ScreenEvidenceReader::normal).toSet()
        return when {
            labels.any { it in ScreenTopic.CANCEL_REASON.labels || it in ScreenTopic.CANCEL_CONFIRM.labels } -> null
            "choose a driver" in labels -> TripStage.OFFERS
            labels.any { it in ScreenTopic.SEARCHING.labels } -> TripStage.SEARCHING
            else -> null
        }
    }

    fun read(snapshot: ScreenSnapshot, viewport: ScreenBounds): TripObservation? {
        val area = snapshot.windowBounds.intersect(viewport) ?: return null
        val nodes = snapshot.nodes
        fun visible(i: Int) = nodes[i].isVisibleToUser && nodes[i].bounds.intersect(area) != null
        fun labels(i: Int) = listOfNotNull(nodes[i].text, nodes[i].contentDescription).map(String::trim).distinct()
        val visibleIndices = nodes.indices.filter(::visible)
        val headings = visibleIndices.flatMap(::labels).map(ScreenEvidenceReader::normal).toSet()
        if ("why do you want to cancel" in headings || "cancel your request" in headings || "choose a driver" !in headings) return null
        val parents = visibleIndices.associateWith { i ->
            generateSequence(nodes[i].parentIndex) { nodes.getOrNull(it)?.parentIndex }.take(48).toSet()
        }
        fun action(i: Int, label: String) = nodes[i].isEnabled && labels(i).any {
            ScreenEvidenceReader.normal(it) == label
        }
        val accepts = visibleIndices.filter { action(it, "accept") }
        val declines = visibleIndices.filter { action(it, "decline") }
        val offers = accepts.mapNotNull { accept ->
            parents.getValue(accept).firstNotNullOfOrNull { card ->
                fun inside(i: Int) = card in parents.getValue(i)
                if (accepts.count(::inside) != 1 || declines.count(::inside) != 1) return@firstNotNullOfOrNull null
                val values = (labels(card) + visibleIndices.filter(::inside).flatMap(::labels)).distinct()
                if (values.any { ScreenEvidenceReader.normal(it) == "choose a driver" }) return@firstNotNullOfOrNull null
                val combined = values.mapNotNull(priceAndEta::matchEntire)
                val fare = (values.filter(amount::matches) + combined.map { it.groupValues[1] })
                    .mapNotNull { FareParser.parse(it, FareKind.DISPLAYED) }.distinct().singleOrNull()
                    ?: return@firstNotNullOfOrNull null
                val estimates = (values.mapNotNull { eta.matchEntire(it)?.groupValues?.get(1) } +
                    combined.map { it.groupValues[2] }).mapNotNull(String::toIntOrNull).filter { it in 0..180 }.distinct()
                if (estimates.size > 1) return@firstNotNullOfOrNull null
                val minutes = estimates.singleOrNull()
                val rating = values.mapNotNull(stats::find).map { it.groupValues.drop(1) }.distinct().singleOrNull()
                val identity = values.filter { value ->
                    value.any(Char::isLetter) && !amount.matches(value) && !eta.matches(value) &&
                        !priceAndEta.matches(value) && ScreenEvidenceReader.normal(value) !in setOf("accept", "decline")
                }.sorted()
                val id = ScreenEvidenceReader.privateKey(identity.ifEmpty { listOf(fare.toString(), minutes.toString()) }.joinToString("|"))
                val bounds = nodes[card].bounds.intersect(area)?.takeIf {
                    it.width >= 48 && it.height >= 48 && it.height * 2 >= nodes[card].bounds.height &&
                        it.width.toLong() * it.height < area.width.toLong() * area.height * .65
                }
                DriverOffer(id, fare, minutes, rating?.get(0)?.toBigDecimalOrNull(),
                    rating?.get(1)?.replace(",", "")?.toIntOrNull(), cardBounds = bounds)
            }
        }
        return TripObservation(snapshot.windowId, snapshot.capturedAtElapsedMillis, TripStage.OFFERS, offers)
    }
}

internal fun driverOfferPriority(query: String): OfferPriority? {
    val text = ScreenEvidenceReader.normal(query)
    return when {
        Regex("fastest|sooner|quickest|running late|jaldi|جلدی").containsMatchIn(text) -> OfferPriority.FASTEST_PICKUP
        Regex("rating|highest rated|rating achi|ریٹنگ").containsMatchIn(text) -> OfferPriority.HIGHEST_RATING
        Regex("cheapest|lowest|budget|sast|سست[ای]|بجٹ").containsMatchIn(text) -> OfferPriority.LOWEST_FARE
        Regex("driver|offer|which one|what now|what is happening|what's happening|other one|how much more|^why$|ڈرائیور|پیشکش|کون سا|کیا ہو رہا").containsMatchIn(text) -> OfferPriority.BALANCED
        else -> null
    }
}

internal fun DriverRecommendation.describe(context: Context, priority: OfferPriority): String {
    val selected = offer ?: return context.getString(when (gap) {
        OfferGap.NO_LIVE_OFFERS -> R.string.driver_offers_unreadable
        OfferGap.REQUIREMENTS_UNKNOWN -> R.string.driver_requirements_unknown
        OfferGap.NO_MATCH -> R.string.driver_no_matching_offer
        else -> R.string.driver_comparison_missing
    })
    val price = selected.fare?.let { GuidanceExplanations.formatFare(context, it) }
    return buildList {
        if (price != null) add(context.getString(R.string.driver_offer_price, price))
        selected.pickupMinutes?.let { add(context.getString(R.string.driver_pickup_minutes, it)) }
        selected.rating?.let { add(context.getString(R.string.driver_rating_value, it.toPlainString())) }
        val alternative = tradeoff
        val extraFare = alternative?.extraFare
        val faster = alternative?.extraPickupMinutes ?: 0
        if (extraFare != null && selected.fare != null && extraFare.signum() != 0) {
            val amount = GuidanceExplanations.formatFare(context, selected.fare.copy(amount = extraFare.abs()))
            add(context.getString(if (extraFare > BigDecimal.ZERO) R.string.driver_other_costs_more else R.string.driver_other_costs_less, amount))
        }
        if (faster != 0) add(context.getString(if (faster > 0) R.string.driver_other_slower else R.string.driver_other_faster, kotlin.math.abs(faster)))
        if (incomplete) add(context.getString(R.string.driver_comparison_missing))
        if (priority == OfferPriority.HIGHEST_RATING && selected.rating == null) add(context.getString(R.string.driver_comparison_missing))
    }.joinToString(" ")
}
