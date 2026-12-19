package com.example.sahulat.assist

import com.example.sahulat.accessibility.ScreenBounds
import com.example.sahulat.accessibility.ScreenSnapshot
import com.example.sahulat.guidance.FareKind
import com.example.sahulat.guidance.FareParser

internal class BookedRidePickup {
    private val arrival = Regex("""^(?:your )?driver (?:is )?(?:arriving|arrives|will arrive) in\s*(?:[~≈]|about)?\s*(\d{1,3})\s*(?:mins?|minutes?)$""")
    private val distance = Regex("""^(?:(?:your )?driver(?: is)?\s+)?(?:[~≈]\s*|about )?(\d{1,3}(?:[.,]\d{1,2})?)\s*(?:km|kilometers?|kilometres?)\s*(?:away|to pickup)$""")
    private val acceptedPayment = Regex("""(?i)^(?:payment\s*:?\s*)?((?:PKR|Rs\.?|₨)\s*[\d,]+)(?:\s+cash)?$""")
    private var rideWindow: Int? = null
    private var last: DriverPickupFacts? = null
    private var estimateAt = 0L
    var current: DriverPickupFacts? = null
        private set

    fun observe(snapshot: ScreenSnapshot, viewport: ScreenBounds) {
        current = null
        if (rideWindow != null && rideWindow != snapshot.windowId) clear()
        val area = snapshot.windowBounds.intersect(viewport) ?: return
        val rows = snapshot.nodes.asSequence().filter { it.isVisibleToUser && !it.isEditable && it.bounds.intersect(area) != null }
            .flatMap { node -> sequenceOf(node.text, node.contentDescription).filterNotNull()
                .map { it.trim() to node.bounds } }
            .filter { it.first.length in 1..120 }.toList()
        val labels = rows.map { ScreenEvidenceReader.normal(it.first) }.toSet()
        if (labels.any { it in ScreenTopic.CANCEL_REASON.labels || it in ScreenTopic.CANCEL_CONFIRM.labels ||
                    it in ScreenTopic.ACTIVE.labels || it in ScreenTopic.COMPLETED.labels || it in ScreenTopic.CANCELLED.labels ||
                    it == "choose a driver" || it in ScreenTopic.SEARCHING.labels }) {
            clear()
            return
        }
        val arrivals = labels.mapNotNull { arrival.matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }
            .filter { it in 1..180 }.distinct()
        val minutes = arrivals.singleOrNull()
        val status = when {
            labels.any { it in ScreenTopic.ARRIVED.labels } -> ScreenTopic.ARRIVED
            minutes != null || labels.any { it in ScreenTopic.APPROACHING.labels } -> ScreenTopic.APPROACHING
            labels.any { it in ScreenTopic.ASSIGNED.labels } -> ScreenTopic.ASSIGNED
            else -> null
        }
        val payment = rows.filter { ScreenEvidenceReader.normal(it.first) == "payment" }
            .map { it.second }.distinct().singleOrNull()
        val currentRide = rows.filter { ScreenEvidenceReader.normal(it.first) == "your current ride" }
            .map { it.second }.distinct().singleOrNull()
        val bookedSheet = currentRide != null && (payment != null || labels.any {
            it == "cancel the ride" || it == "share my ride" || it in ScreenTopic.CONTACT.labels
        })
        if (status == null && !bookedSheet) return
        val previous = last
        val paymentCandidates = rows.mapNotNull { (label, bounds) ->
            val explicit = label.startsWith("Payment", ignoreCase = true) || label.endsWith(" Cash", ignoreCase = true)
            val inPaymentRow = payment != null && bounds.top >= payment.top &&
                (currentRide == null || bounds.bottom <= currentRide.top) &&
                (currentRide != null || bounds.top - payment.bottom <= payment.height * 3)
            if (!explicit && !inPaymentRow) return@mapNotNull null
            val amount = acceptedPayment.matchEntire(label)?.groupValues?.get(1) ?: return@mapNotNull null
            FareParser.parse(amount, FareKind.DISPLAYED)?.amount?.toPlainString()?.toIntOrNull()
        }.distinct()
        val models = rows.mapNotNull { pickupCarModel(it.first) }.distinct()
        val distances = labels.mapNotNull { distance.matchEntire(it)?.groupValues?.get(1)?.replace(',', '.') }.distinct()
        val lastEstimateIsRecent = snapshot.capturedAtElapsedMillis - estimateAt in 0..90_000
        val currentDistance = distances.singleOrNull()
        val remembered = minutes == null && currentDistance == null && lastEstimateIsRecent && arrivals.isEmpty() && distances.isEmpty()
        val facts = DriverPickupFacts(
            status ?: previous?.status ?: ScreenTopic.ASSIGNED,
            minutes ?: previous?.minutes?.takeIf { remembered },
            models.singleOrNull() ?: previous?.car?.takeIf { models.isEmpty() },
            paymentCandidates.singleOrNull() ?: previous?.fare?.takeIf { paymentCandidates.isEmpty() },
            currentDistance ?: previous?.distanceKm?.takeIf { remembered }, remembered, statusVisible = status != null,
        )
        rideWindow = snapshot.windowId
        if (minutes != null || currentDistance != null) estimateAt = snapshot.capturedAtElapsedMillis
        last = facts
        current = facts
    }

    fun clear() {
        rideWindow = null
        last = null
        current = null
        estimateAt = 0L
    }
}
