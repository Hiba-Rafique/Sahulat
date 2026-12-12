package com.example.sahulat.guidance

import androidx.annotation.StringRes
import com.example.sahulat.R
import com.example.sahulat.accessibility.ScreenBounds
import com.example.sahulat.accessibility.ScreenSnapshot

internal enum class GuidanceTarget(
    @get:StringRes val instruction: Int,
    val resourceIds: Set<String>,
    val labels: Set<String>,
    val requiresControl: Boolean = true,
) {
    DESTINATION(R.string.guide_destination,
        setOf("form_step_by_choose_destination_destination_button", "where_to_button"),
        setOf("where to & for how much", "where to and for how much", "where to")),
    PICKUP(R.string.guide_pickup, emptySet(), setOf("set pickup point", "set pick-up point")),
    FROM(R.string.guide_from,
        setOf("autocomplete_departure_field", "autocomplete_pickup_field"),
        setOf("from", "from field", "pickup", "pickup point", "پک اپ", "لینے کی جگہ")),
    TO(R.string.guide_to,
        setOf("autocomplete_destination_field"),
        setOf("to", "to field", "destination", "enter destination", "منزل", "منزل لکھیں")),
    CURRENT_FARE(R.string.guide_current_fare,
        setOf("selected_tariff_price"), setOf("current fare"), requiresControl = false),
    INCREASE_FARE(R.string.guide_increase_fare,
        setOf("sbs_increase_price_button"), setOf("increase fare", "کرایہ بڑھائیں")),
    DECREASE_FARE(R.string.guide_decrease_fare,
        setOf("sbs_decrease_price_button"), setOf("decrease fare", "کرایہ کم کریں", "کرایہ گھٹائیں")),
    FIND_DRIVERS(R.string.guide_find_drivers,
        setOf("form_button_submit_facelift", "form_button_submit"), setOf("find drivers", "ڈرائیور ڈھونڈیں")),
    PAYMENT(R.string.explain_cash_short, setOf("payment_method_button"), setOf("payment method", "ادائیگی کا طریقہ")),
    AUTO_ACCEPT(R.string.explain_auto_short, setOf("autoaccept_container", "auto_accept_switch"),
        setOf("auto-accept", "آٹو ایکسپٹ")),
    RIDE_CARD(R.string.guide_ride_card, emptySet(), emptySet()),
}

internal data class ResolvedTarget(
    val target: GuidanceTarget,
    val bounds: ScreenBounds,
    val isFocused: Boolean,
    val sourceIndex: Int? = null,
    val rideKey: String? = null,
)

internal enum class InDriveScreen(@get:StringRes val message: Int) {
    HOME(R.string.assistant_home),
    ROUTE_SELECTION(R.string.assistant_route),
    FARE_SELECTION(R.string.assistant_fare),
    RIDE_OPTIONS(R.string.assistant_fare),
    UNKNOWN(R.string.assistant_unknown),
}

internal object InDriveGuidance {
    fun evaluate(snapshot: ScreenSnapshot, viewport: ScreenBounds): SemanticScreen {
        val targets = InDriveTargetResolver.resolve(snapshot, viewport)
        val data = InDriveSemantics.read(snapshot, viewport, targets)
        return data.copy(recognition = InDriveScreenClassifier.classify(snapshot, data))
    }
}
