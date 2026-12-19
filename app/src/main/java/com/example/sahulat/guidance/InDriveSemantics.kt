package com.example.sahulat.guidance

import com.example.sahulat.accessibility.ScreenBounds
import com.example.sahulat.accessibility.ScreenNode
import com.example.sahulat.accessibility.ScreenSnapshot
import java.util.Locale

internal enum class Vehicle { MOTORCYCLE, CAR, UNKNOWN }
internal enum class AirConditioning { YES, NO, UNKNOWN }
internal enum class PaymentMethod { CASH, CARD, DIGITAL }
internal enum class PastTripStatus { COMPLETED, CANCELLED }

internal data class RideOption(
    val key: String,
    val category: String,
    val vehicle: Vehicle,
    val airConditioning: AirConditioning,
    val fare: Fare?,
    val selected: Boolean,
    val targetBounds: ScreenBounds?,
    val passengers: Int? = null,
    val etaMinutes: Int? = null,
) {
    fun target() = targetBounds?.let { ResolvedTarget(GuidanceTarget.RIDE_CARD, it, false, rideKey = key) }
}

internal data class SemanticScreen(
    val controls: Map<GuidanceTarget, ResolvedTarget>,
    val options: List<RideOption> = emptyList(),
    val currentFare: Fare? = null,
    val pickup: String? = null,
    val destination: String? = null,
    val payment: PaymentMethod? = null,
    val autoAccept: Boolean? = null,
    val recognition: ScreenRecognition = ScreenRecognition(InDriveScreen.UNKNOWN, 0),
    val fareFooterTop: Int? = null,
    val availablePayments: Set<GuidanceTarget> = emptySet(),
    val selectedPayment: GuidanceTarget? = null,
    val morePassengers: Boolean? = null,
    val dismissControls: List<ScreenBounds> = emptyList(),
    val pastTripStatus: PastTripStatus? = null,
) {
    val screen: InDriveScreen get() = recognition.screen
    val selectedRide: RideOption? get() = options.singleOrNull { it.selected }
}

internal fun ScreenNode.idSuffix(): String =
    resourceId.orEmpty().substringAfterLast('/').lowercase(Locale.ROOT)

internal val miniRideLabels = setOf("mini", "منی")
private val acRideLabel = Regex("""^(?:ride a\s*/?\s*c|رائیڈ اے سی|اے سی رائیڈ)$""")
internal fun isAcCategory(label: String) = acRideLabel.matches(label)

internal object InDriveSemantics {
    private val alternateCard = Regex("(?:sbs_tariff_card|ride_option_card|tariff_card)_?[0-9]+")
    private val alternatePrice = Regex("(?:sbs_tariff_price|ride_option_price|tariff_price)(?:_?[0-9]+)?")
    private val selectedCards = setOf("sbs_selected_tariff_card", "selected_ride_option_card")
    private val nonPassengerCategories = setOf("courier", "couriers", "delivery", "deliveries", "freight")
    private val priceTitles = setOf("sbs_tariff_title", "ride_option_title", "tariff_title")
    private val paymentIds = setOf("payment_method_button", "payment_method")
    private val autoIds = setOf("autoaccept_container", "auto_accept_switch")
    private val footerIds = setOf("form_footer_container", "autoaccept_container", "auto_accept_switch")
    private val pickupPrefix = Regex("^(?:from|pickup(?: location| point)?)(?:\\s*[:,]\\s*|\\s+)(.+)$", RegexOption.IGNORE_CASE)
    private val destinationPrefix = Regex("^(?:to|destination)(?:\\s*[:,]\\s*|\\s+)(.+)$", RegexOption.IGNORE_CASE)
    private val noAc = Regex("\\b(?:no|without|non[- ]?)\\s*a\\s*/?\\s*c\\b|\\b(?:no|without) air conditioning\\b|بغیر اے سی|اے سی نہیں")
    private val yesAc = Regex("\\b(?:with a\\s*/?\\s*c|air[- ]conditioned|with air conditioning|a/c)\\b|اے سی والی|اے سی کے ساتھ")
    private val carDescription = Regex("\\b(cars?|sedans?)\\b")
    private val seats = Regex("\\b(?:up to )?([0-9]{1,2}) (?:seats?|passengers?)\\b")
    private val eta = Regex("^(?:eta: |arrives in |pickup in )([0-9]{1,3}) (?:min|minutes?)\\.?$")
    private val cashLabel = Regex("\\bcash\\b", RegexOption.IGNORE_CASE)
    private val cardLabel = Regex("\\bcard\\b", RegexOption.IGNORE_CASE)
    private val digitalLabel = Regex("\\b(online|wallet|digital)\\b", RegexOption.IGNORE_CASE)
    private val autoState = Regex("^auto[- ]accept(?: offers?)?\\s*[:,-]?\\s+(on|off|enabled|disabled)$", RegexOption.IGNORE_CASE)

    fun read(
        snapshot: ScreenSnapshot,
        viewport: ScreenBounds,
        controls: Map<GuidanceTarget, ResolvedTarget>,
    ): SemanticScreen {
        val nodes = snapshot.nodes
        val area = snapshot.windowBounds.intersect(viewport) ?: return SemanticScreen(emptyMap())
        fun visible(node: ScreenNode) = node.isVisibleToUser && node.bounds.intersect(area) != null
        fun values(node: ScreenNode) = listOfNotNull(node.text, node.contentDescription)
        val ids = nodes.map(ScreenNode::idSuffix)
        val footerTop = nodes.indices.filter { index ->
            val bounds = nodes[index].bounds
            ids[index] in footerIds && visible(nodes[index]) &&
                bounds.top > area.top + area.height / 3 &&
                bounds.intersect(area)?.let { it.width >= area.width / 2 } == true
        }.minOfOrNull { nodes[it].bounds.top }
        // A scrolling ride can report bounds underneath the fixed Auto-accept and request footer.
        val rideArea = footerTop?.let { area.copy(bottom = it) } ?: area
        val cardGroup = nodes.indices.filter { ids[it] in selectedCards || alternateCard.matches(ids[it]) }.toSet()
        val cardContents = nodes.indices
            .filter { visible(nodes[it]) }
            .groupBy { nearest(it, nodes) { index -> index in cardGroup } }
        val liveControls = controls.mapNotNull { (target, control) ->
            val bounds = when (target) {
                GuidanceTarget.CURRENT_FARE, GuidanceTarget.INCREASE_FARE, GuidanceTarget.DECREASE_FARE ->
                    control.bounds.intersect(rideArea)
                else -> control.bounds
            }
            bounds?.let { target to control.copy(bounds = it) }
        }.toMap()
        val fareNode = liveControls[GuidanceTarget.CURRENT_FARE]?.sourceIndex?.let(nodes::getOrNull)
        val explicitCurrencies = (fareNode?.let(::values).orEmpty() +
            cardContents.values.flatten().filter { alternatePrice.matches(ids[it]) }.flatMap { values(nodes[it]) })
            .mapNotNull { FareParser.parse(it, FareKind.DISPLAYED)?.currency?.let { code ->
                if (code == "Rs") "PKR" else code
            } }.distinct()
        // Bare values are interpreted only inside known fare nodes in this PKR pilot.
        val bareCurrency = if (explicitCurrencies.isEmpty()) "PKR" else explicitCurrencies.singleOrNull()
        val currentFare = fareNode?.let { uniqueFare(values(it), FareKind.CURRENT, bareCurrency) }
        val options = cardGroup.mapNotNull { index ->
            val node = nodes[index]
            if (!visible(node) || !node.isEnabled) return@mapNotNull null
            val bounds = node.bounds.intersect(rideArea)
            val contents = cardContents[index].orEmpty()
            val titles = contents.filter { ids[it] in priceTitles }
            val category = titles.flatMap { values(nodes[it]) }
                .map(String::trim).filter { it.isNotEmpty() && it.length <= 48 }
                .distinctBy { it.lowercase(Locale.ROOT) }.singleOrNull() ?: return@mapNotNull null
            val key = category.lowercase(Locale.ROOT)
            if (key in nonPassengerCategories) return@mapNotNull null
            val descriptions = contents.filter { it !in titles && !alternatePrice.matches(ids[it]) }
                .flatMap { values(nodes[it]) }.map { it.lowercase(Locale.ROOT) }
            val negative = descriptions.any(noAc::containsMatchIn)
            val positive = isAcCategory(key) ||
                descriptions.any { !noAc.containsMatchIn(it) && yesAc.containsMatchIn(it) }
            val ac = when {
                negative && !positive -> AirConditioning.NO
                positive && !negative -> AirConditioning.YES
                else -> AirConditioning.UNKNOWN
            }
            val vehicle = when {
                key == "moto" || descriptions.any { "motorcycle" in it || "motorbike" in it } -> Vehicle.MOTORCYCLE
                key in miniRideLabels || isAcCategory(key) ||
                    descriptions.any(carDescription::containsMatchIn) -> Vehicle.CAR
                else -> Vehicle.UNKNOWN
            }
            val selected = ids[index] in selectedCards || node.isSelected || titles.any { nodes[it].isSelected }
            val listedFare = uniqueFare(
                contents.filter { alternatePrice.matches(ids[it]) }.flatMap { values(nodes[it]) },
                FareKind.DISPLAYED, bareCurrency,
            )
            val selectionGroup = nearest(index, nodes) { ids[it] == "sbs_selected_tariff_card_extended" }
            val amountIndex = controls[GuidanceTarget.CURRENT_FARE]?.sourceIndex
            val sameSelection = amountIndex != null &&
                nearest(amountIndex, nodes) { it == index || it == selectionGroup } != null
            RideOption(key, category, vehicle, ac,
                if (selected && sameSelection) currentFare ?: listedFare else listedFare,
                selected, bounds,
                descriptions.mapNotNull { seats.find(it)?.groupValues?.get(1)?.toIntOrNull() }
                    .distinct().singleOrNull()?.takeIf { it in 1..12 },
                descriptions.mapNotNull { eta.matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }
                    .distinct().singleOrNull()?.takeIf { it in 0..180 })
        }

        fun location(control: GuidanceTarget, prefix: Regex, summaryIds: Set<String>): String? {
            val field = controls[control]?.sourceIndex?.let(nodes::getOrNull)
            val fieldValue = field?.takeIf { it.isEditable }?.text?.trim()?.takeIf {
                it.isNotBlank() && !it.equals(field.hint, ignoreCase = true) &&
                    it.lowercase(Locale.ROOT) !in control.labels
            }
            if (fieldValue != null) return fieldValue.take(160)
            val labeled = nodes.indices.filter { visible(nodes[it]) }.flatMap { index ->
                if (ids[index] in summaryIds) {
                    values(nodes[index]).map { prefix.matchEntire(it.trim())?.groupValues?.get(1) ?: it }
                } else if (nearest(index, nodes) { ids[it] == "form_addresses_bar_compose" } != null) {
                    values(nodes[index]).mapNotNull { prefix.matchEntire(it.trim())?.groupValues?.get(1) }
                } else {
                    emptyList()
                }
            }
            return labeled.map { it.trim().take(160) }.filter(String::isNotBlank).distinct().singleOrNull()
        }

        val payment = nodes.indices.filter {
            visible(nodes[it]) && nearest(it, nodes) { index -> ids[index] in paymentIds } != null
        }.flatMap { values(nodes[it]) }.flatMap { label ->
            buildList {
                if (cashLabel.containsMatchIn(label)) add(PaymentMethod.CASH)
                if (cardLabel.containsMatchIn(label)) add(PaymentMethod.CARD)
                if (digitalLabel.containsMatchIn(label)) add(PaymentMethod.DIGITAL)
            }
        }.distinct().singleOrNull()
        val autoFlags = nodes.indices.filter { visible(nodes[it]) && ids[it] in autoIds }
            .mapNotNull { nodes[it].checked }
        val announcedAutoFlags = nodes.filter(::visible).flatMap(::values).mapNotNull { label ->
            autoState.matchEntire(label.trim())?.groupValues?.get(1)?.lowercase(Locale.ROOT)?.let {
                it == "on" || it == "enabled"
            }
        }
        val autoAccept = (autoFlags + announcedAutoFlags).distinct().singleOrNull()

        return SemanticScreen(
            liveControls, options, currentFare,
            location(GuidanceTarget.FROM, pickupPrefix, setOf("pickup_address", "departure_address")),
            location(GuidanceTarget.TO, destinationPrefix, setOf("destination_address")),
            payment, autoAccept, fareFooterTop = footerTop,
        )
    }

    private fun nearest(start: Int, nodes: List<ScreenNode>, matches: (Int) -> Boolean): Int? {
        var index: Int? = start
        while (index != null) {
            if (matches(index)) return index
            index = nodes[index].parentIndex
        }
        return null
    }

    private fun uniqueFare(values: List<String>, kind: FareKind, bareCurrency: String?): Fare? {
        val fares = values.mapNotNull { FareParser.parse(it, kind, bareCurrency) }.distinct()
        val amounts = fares.map { (if (it.currency == "Rs") "PKR" else it.currency) to it.amount }.distinct()
        return if (amounts.size == 1) fares.firstOrNull { it.kind == FareKind.ESTIMATED } ?: fares.first() else null
    }
}
