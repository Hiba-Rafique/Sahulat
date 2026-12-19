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
    val onlineSupported: Boolean = true,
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
    FARE_EDIT_BACK(R.string.route_back_to_edit, setOf("form_step_by_step_back_button"), emptySet(), onlineSupported = false),
    SAVED_TAB(R.string.coverage_saved_tab, emptySet(), setOf("saved", "محفوظ"), onlineSupported = false),
    CHOOSE_ON_MAP(R.string.coverage_choose_map, emptySet(), setOf("choose on map", "نقشے پر چنیں"), onlineSupported = false),
    MAP_CURRENT_LOCATION(R.string.coverage_current_location, setOf("choose_address_map_btn_mylocation"), emptySet(), onlineSupported = false),
    MAP_DONE(R.string.coverage_map_done, setOf("choose_address_map_btn_done"), emptySet(), onlineSupported = false),
    CASH_OPTION(R.string.coverage_cash, setOf("payment_method_list_item_pakistan_cash"), emptySet(), onlineSupported = false),
    EASYPAISA_OPTION(R.string.coverage_easypaisa, setOf("payment_method_list_item_easy_paisa"), emptySet(), onlineSupported = false),
    JAZZCASH_OPTION(R.string.coverage_jazzcash, setOf("payment_method_list_item_jazz_cash"), emptySet(), onlineSupported = false),
    OPEN_RIDE_PREFERENCES(R.string.coverage_open_options, setOf("form_button_options"), emptySet(), onlineSupported = false),
    COMMENTS(R.string.coverage_comments, setOf("options_picker_text_item_text"), emptySet(), onlineSupported = false),
    MORE_PASSENGERS(R.string.coverage_more_passengers, setOf("options_picker_boolean_item_cell"), emptySet(), onlineSupported = false),
    OPEN_MENU(R.string.coverage_open_menu, setOf("form_floatingactionbutton_menu"), emptySet(), onlineSupported = false),
    ORDER_HISTORY(R.string.coverage_history, emptySet(), setOf("order history", "آرڈر کی تاریخ", "پچھلے سفر"), onlineSupported = false),
    HISTORY_CITY_RIDES(R.string.trip_city_filter, emptySet(), setOf("city rides", "شہری سواریاں"), onlineSupported = false),
    TRIP_SUPPORT(R.string.trip_open_support, setOf("deal_history_details_support_button"), emptySet(),
        requiresControl = false, onlineSupported = false),
    TRIP_RECEIPT(R.string.trip_open_receipt, setOf("deal_history_details_receipt_button"), emptySet(),
        requiresControl = false, onlineSupported = false),
    SAVED_PLACES(R.string.coverage_saved_places, emptySet(), setOf("saved places", "محفوظ مقامات"), onlineSupported = false),
    PROFILE(R.string.coverage_profile, setOf("navigation_drawer_container_profile"), emptySet(), onlineSupported = false),
    SETTINGS(R.string.coverage_settings, emptySet(), setOf("settings", "ترتیبات", "سیٹنگز"), onlineSupported = false),
    SUPPORT(R.string.coverage_support, emptySet(), setOf("support", "مدد"), onlineSupported = false),
    NOTIFICATIONS(R.string.coverage_notifications, emptySet(), setOf("notifications", "اطلاعات"), onlineSupported = false),
    SAFETY(R.string.safety_open, emptySet(), setOf("safety", "سیفٹی", "حفاظت"), onlineSupported = false),
    DRIVER_VERIFICATION_TIP(R.string.safety_driver_verification, emptySet(),
        setOf("drivers verification", "driver verification", "ڈرائیور کی تصدیق"), onlineSupported = false),
    APP_LANGUAGE(R.string.coverage_language, setOf("app_settings_common_list_item_language"), emptySet(), onlineSupported = false),
    APP_APPEARANCE(R.string.settings_appearance, setOf("app_settings_common_list_item_appearance"), emptySet(), onlineSupported = false),
    APP_DISTANCE(R.string.settings_distance, setOf("app_settings_common_list_item_distance_units"), emptySet(), onlineSupported = false),
    APP_LOCATION(R.string.settings_location, setOf("app_settings_common_list_item_location_sharing"), emptySet(), onlineSupported = false),
    OPEN_INTERCITY(R.string.service_open_intercity, emptySet(), setOf("city to city", "شہر سے شہر"), onlineSupported = false),
    OPEN_COURIERS(R.string.service_open_couriers, emptySet(), setOf("couriers", "کوریئر"), onlineSupported = false),
    OPEN_FREIGHT(R.string.service_open_freight, emptySet(), setOf("freight", "مال برداری"), onlineSupported = false),
    INTERCITY_SEARCH(R.string.service_intercity_search, setOf("search_field_container"), emptySet(), onlineSupported = false),
    INTERCITY_FROM(R.string.service_intercity_from, setOf("text_field_input"), emptySet(),
        requiresControl = false, onlineSupported = false),
    INTERCITY_TO(R.string.service_intercity_to, setOf("text_field_input"), emptySet(),
        requiresControl = false, onlineSupported = false),
    INTERCITY_PARCEL(R.string.service_intercity_parcel, emptySet(), setOf("send a parcel", "پارسل بھیجیں"), onlineSupported = false),
    COURIER_PICKUP(R.string.service_courier_pickup, setOf("order_form_fields_form_input_text_view_content"),
        setOf("pickup point", "set pickup point", "لینے کی جگہ", "پک اپ پوائنٹ"), onlineSupported = false),
    COURIER_TO(R.string.service_courier_to, emptySet(), setOf("to", "destination", "منزل"), onlineSupported = false),
    COURIER_DETAILS(R.string.service_courier_details, emptySet(),
        setOf("enter details", "تفصیل لکھیں", "تفصیلات درج کریں"), onlineSupported = false),
    FREIGHT_FROM(R.string.service_freight_from, setOf("order_form_edit_text_layout_departure"), emptySet(), onlineSupported = false),
    FREIGHT_TO(R.string.service_freight_to, setOf("order_form_edit_text_layout_destination"), emptySet(), onlineSupported = false),
    FREIGHT_CARGO(R.string.service_freight_cargo, setOf("order_form_edit_text_layout_description"), emptySet(), onlineSupported = false),
    FREIGHT_VEHICLE(R.string.service_freight_vehicle, setOf("order_form_edit_text_layout_vehicle_type"), emptySet(), onlineSupported = false),
    FREIGHT_FAST_PICKUP(R.string.service_freight_fast_pickup, setOf("order_form_chip_view_fast_pickup"),
        emptySet(), onlineSupported = false),
    FREIGHT_SCHEDULE(R.string.service_freight_schedule, setOf("order_form_chip_view_delivery"),
        setOf("schedule delivery", "وقت چنیں"), onlineSupported = false),
    SCREEN_CONTROL(R.string.screen_point_button, emptySet(), emptySet(), onlineSupported = false),
}

internal data class ResolvedTarget(
    val target: GuidanceTarget,
    val bounds: ScreenBounds,
    val isFocused: Boolean,
    val sourceIndex: Int? = null,
    val rideKey: String? = null,
    val isSelected: Boolean = false,
    val screenKey: String? = null,
)

internal enum class InDriveScreen(@get:StringRes val message: Int, val onlineSupported: Boolean = true) {
    HOME(R.string.assistant_home),
    ROUTE_SELECTION(R.string.assistant_route),
    FARE_SELECTION(R.string.assistant_fare),
    RIDE_OPTIONS(R.string.assistant_fare),
    UNKNOWN(R.string.assistant_unknown),
    MAP_LOCATION(R.string.coverage_map, false),
    PAYMENT_SELECTION(R.string.coverage_payment, false),
    RIDE_PREFERENCES(R.string.coverage_options, false),
    SIDE_MENU(R.string.coverage_menu, false),
    ORDER_HISTORY(R.string.coverage_history, false),
    TRIP_DETAILS(R.string.trip_details, false),
    SAVED_PLACES(R.string.coverage_saved_places, false),
    PROFILE(R.string.coverage_profile, false),
    SETTINGS(R.string.coverage_settings, false),
    SAFETY_CENTER(R.string.safety_center, false),
    INTERCITY(R.string.service_intercity, false),
    INTERCITY_ROUTE(R.string.service_intercity_route, false),
    COURIERS(R.string.service_couriers, false),
    FREIGHT(R.string.service_freight, false),
}

internal object InDriveGuidance {
    fun evaluate(snapshot: ScreenSnapshot, viewport: ScreenBounds): SemanticScreen {
        val extended = PassengerScreens.recognize(snapshot, viewport)
        if (extended != null) {
            val targets = InDriveTargetResolver.resolve(snapshot, viewport, PassengerScreens.controls(extended))
            return PassengerScreens.read(snapshot, viewport, extended, targets)
        }
        val targets = InDriveTargetResolver.resolve(snapshot, viewport, PassengerScreens.bookingControls)
        val data = InDriveSemantics.read(snapshot, viewport, targets)
        val recognition = InDriveScreenClassifier.classify(snapshot, data)
        val extra = when (recognition.screen) {
            InDriveScreen.HOME -> setOf(GuidanceTarget.OPEN_MENU)
            InDriveScreen.ROUTE_SELECTION -> PassengerScreens.routeControls
            InDriveScreen.FARE_SELECTION, InDriveScreen.RIDE_OPTIONS ->
                setOf(GuidanceTarget.OPEN_RIDE_PREFERENCES, GuidanceTarget.FARE_EDIT_BACK)
            else -> emptySet()
        }
        return data.copy(
            recognition = recognition,
            controls = data.controls + InDriveTargetResolver.resolve(snapshot, viewport, extra),
        )
    }
}
