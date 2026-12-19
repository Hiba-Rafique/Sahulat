package com.example.sahulat.guidance

import com.example.sahulat.accessibility.ScreenBounds
import com.example.sahulat.accessibility.ScreenNode
import com.example.sahulat.accessibility.ScreenSnapshot
import java.util.Locale

internal object PassengerScreens {
    val bookingControls = GuidanceTarget.entries.filter { it.onlineSupported }.toSet()
    val routeControls = setOf(GuidanceTarget.SAVED_TAB, GuidanceTarget.CHOOSE_ON_MAP)
    private val menuControls = setOf(
        GuidanceTarget.ORDER_HISTORY, GuidanceTarget.SAVED_PLACES, GuidanceTarget.PROFILE,
        GuidanceTarget.SETTINGS, GuidanceTarget.SUPPORT, GuidanceTarget.NOTIFICATIONS, GuidanceTarget.SAFETY,
        GuidanceTarget.OPEN_INTERCITY, GuidanceTarget.OPEN_COURIERS, GuidanceTarget.OPEN_FREIGHT,
    )
    val paymentControls = setOf(GuidanceTarget.CASH_OPTION, GuidanceTarget.EASYPAISA_OPTION, GuidanceTarget.JAZZCASH_OPTION)
    private val mapControls = setOf(GuidanceTarget.MAP_DONE, GuidanceTarget.MAP_CURRENT_LOCATION)
    private val signatures = mapOf(
        InDriveScreen.MAP_LOCATION to setOf("choose_address_map_screen", "choose_address_map_pin", "choose_address_map_btn_back"),
        InDriveScreen.PAYMENT_SELECTION to setOf("design_bottom_sheet", "payment_method_screen", "payment_method_list"),
        InDriveScreen.RIDE_PREFERENCES to setOf(
            "options_picker_boolean_item_cell", "options_picker_text_item_text", "options_picker_button_main",
        ),
        InDriveScreen.SIDE_MENU to setOf(
            "main_fragmentcontainerview_navigation", "navigation_drawer_container_profile", "navigation_drawer_recyclerview",
        ),
        InDriveScreen.ORDER_HISTORY to setOf("unifieddealhistorybackbutton", "expandable_navigation_bar_large_title", "deal_history_list_container"),
        InDriveScreen.PROFILE to setOf("profile_fragment_user_info", "profile_fragment_pager"),
        InDriveScreen.SETTINGS to setOf("app_settings_common_screen", "app_settings_common_navigation_bar", "app_settings_common_list"),
        InDriveScreen.SAFETY_CENTER to setOf("safetycenterheadertipslabel", "safetycenteremergencycontactsbutton"),
        InDriveScreen.INTERCITY to setOf("intercity_common_tab_container", "container_passenger_main_fragment"),
        InDriveScreen.INTERCITY_ROUTE to setOf("departure_field", "destination_field", "choose_on_map_button", "text_field_input"),
        InDriveScreen.COURIERS to setOf("customer_sbs_form_back_button", "order_form_fields_form_input_text_view_content"),
    )

    fun recognize(snapshot: ScreenSnapshot, viewport: ScreenBounds): InDriveScreen? {
        val area = snapshot.windowBounds.intersect(viewport) ?: return null
        val nodes = snapshot.nodes.filter { it.isVisibleToUser && it.bounds.intersect(area) != null }
        val ids = nodes.map(ScreenNode::idSuffix).toSet()
        if ("alerttitle" in ids && ("button1" in ids || "button2" in ids)) return InDriveScreen.UNKNOWN
        val known = signatures.filterValues(ids::containsAll).keys.toMutableSet()
        if ("deal_history_details_scroll_view" in ids &&
            ids.any { it in tripDetailsMarkers }
        ) known.add(InDriveScreen.TRIP_DETAILS)
        if (ids.count { it in freightMarkers } >= 2) known.add(InDriveScreen.FREIGHT)
        if (known.size > 1) return InDriveScreen.UNKNOWN
        known.singleOrNull()?.let { return it }
        val title = nodes.any { it.text in setOf("Saved places", "محفوظ مقامات") && it.idSuffix().isEmpty() }
        if (title && nodes.count { it.idSuffix() == "cell_text_title" } >= 2 &&
            "main_container" in ids && "autocomplete_close_button" !in ids && "navigation_drawer_recyclerview" !in ids
        ) return InDriveScreen.SAVED_PLACES
        return null
    }

    private val tripDetailsMarkers = setOf(
        "deal_history_details_status_tag", "deal_history_details_addresses", "deal_history_details_actions",
    )
    private val freightMarkers = setOf(
        "order_form_edit_text_layout_departure", "order_form_edit_text_layout_destination",
        "order_form_edit_text_layout_description", "order_form_edit_text_layout_vehicle_type",
        "order_form_chip_view_fast_pickup", "order_form_chip_area_side_options",
    )

    fun controls(screen: InDriveScreen) = when (screen) {
        InDriveScreen.MAP_LOCATION -> mapControls
        InDriveScreen.PAYMENT_SELECTION -> paymentControls
        InDriveScreen.RIDE_PREFERENCES -> setOf(GuidanceTarget.COMMENTS, GuidanceTarget.MORE_PASSENGERS)
        InDriveScreen.SIDE_MENU -> menuControls
        InDriveScreen.ORDER_HISTORY -> setOf(GuidanceTarget.HISTORY_CITY_RIDES)
        InDriveScreen.TRIP_DETAILS -> setOf(GuidanceTarget.TRIP_SUPPORT, GuidanceTarget.TRIP_RECEIPT)
        InDriveScreen.SAFETY_CENTER -> setOf(GuidanceTarget.DRIVER_VERIFICATION_TIP)
        InDriveScreen.INTERCITY -> setOf(GuidanceTarget.INTERCITY_SEARCH, GuidanceTarget.INTERCITY_PARCEL)
        InDriveScreen.INTERCITY_ROUTE -> setOf(GuidanceTarget.INTERCITY_FROM, GuidanceTarget.INTERCITY_TO)
        InDriveScreen.COURIERS -> setOf(GuidanceTarget.COURIER_PICKUP, GuidanceTarget.COURIER_TO, GuidanceTarget.COURIER_DETAILS)
        InDriveScreen.FREIGHT -> setOf(GuidanceTarget.FREIGHT_FROM, GuidanceTarget.FREIGHT_TO,
            GuidanceTarget.FREIGHT_CARGO, GuidanceTarget.FREIGHT_VEHICLE,
            GuidanceTarget.FREIGHT_FAST_PICKUP, GuidanceTarget.FREIGHT_SCHEDULE)
        InDriveScreen.SETTINGS -> setOf(
            GuidanceTarget.APP_LANGUAGE, GuidanceTarget.APP_APPEARANCE, GuidanceTarget.APP_DISTANCE,
            GuidanceTarget.APP_LOCATION,
        )
        else -> emptySet()
    }

    fun isDrawerRow(target: GuidanceTarget) = target in menuControls && target != GuidanceTarget.PROFILE

    fun belongsToControl(target: GuidanceTarget, index: Int, nodes: List<ScreenNode>): Boolean {
        if (isDrawerRow(target)) {
            return nodes[index].idSuffix() == "navigation_drawer_item_textview_name" &&
                ancestors(index, nodes).any { it == "navigation_drawer_recyclerview" }
        }
        if (target == GuidanceTarget.CHOOSE_ON_MAP) {
            return ancestors(index, nodes).any {
                it == "autocomplete_departure_field" || it == "autocomplete_destination_field"
            }
        }
        if (target == GuidanceTarget.SAVED_TAB) return ancestors(index, nodes).any { it == "compose_content" }
        if (target == GuidanceTarget.INTERCITY_PARCEL) {
            return nodes[index].idSuffix() == "order_type_item_title" &&
                ancestors(index, nodes).any { it == "order_type_item" }
        }
        if (target == GuidanceTarget.INTERCITY_FROM || target == GuidanceTarget.INTERCITY_TO) {
            val field = if (target == GuidanceTarget.INTERCITY_FROM) "departure_field" else "destination_field"
            return ancestors(index, nodes).any { it == field }
        }
        if (target == GuidanceTarget.COURIER_TO) {
            return nodes[index].idSuffix() == "form_input_text_middle" &&
                ancestors(index, nodes).any { it == "order_form_fields_form_input_text_view_content" }
        }
        if (target == GuidanceTarget.COURIER_PICKUP) {
            val row = nodes[index]
            val parent = row.parentIndex?.let(nodes::getOrNull) ?: return false
            if (row.idSuffix() != "order_form_fields_form_input_text_view_content" ||
                parent.idSuffix() != "order_form_fields_section_recycler_view_content"
            ) return false
            val rows = nodes.indices.filter {
                nodes[it].parentIndex == row.parentIndex && nodes[it].isVisibleToUser &&
                    nodes[it].idSuffix() == row.idSuffix()
            }
            val dropOff = rows.singleOrNull { candidate ->
                nodes.indices.any { child ->
                    nodes[child].isVisibleToUser && nodes[child].idSuffix() == "form_input_text_end" &&
                        generateSequence(nodes[child].parentIndex) { nodes.getOrNull(it)?.parentIndex }.any { it == candidate }
                }
            }
            return rows.size == 2 && dropOff != null && index != dropOff
        }
        if (target == GuidanceTarget.DRIVER_VERIFICATION_TIP) {
            return nodes[index].idSuffix() == "safety_center_tip_item_text" &&
                ancestors(index, nodes).any { it.startsWith("safety_center_tip_item_") }
        }
        if (target == GuidanceTarget.MORE_PASSENGERS) {
            return nodes[index].idSuffix() in target.resourceIds && nodes.withIndex().any { (child, node) ->
                node.isVisibleToUser && node.text in setOf("More than 4 passengers", "۴ سے زیادہ مسافر") &&
                    generateSequence(nodes[child].parentIndex) { nodes.getOrNull(it)?.parentIndex }.any { it == index }
            }
        }
        return true
    }

    private fun ancestors(index: Int, nodes: List<ScreenNode>) =
        generateSequence(nodes[index].parentIndex) { nodes.getOrNull(it)?.parentIndex }
            .mapNotNull { nodes.getOrNull(it)?.idSuffix() }

    fun read(
        snapshot: ScreenSnapshot,
        viewport: ScreenBounds,
        screen: InDriveScreen,
        targets: Map<GuidanceTarget, ResolvedTarget>,
    ): SemanticScreen {
        val dismissIds = when (screen) {
            InDriveScreen.PAYMENT_SELECTION, InDriveScreen.RIDE_PREFERENCES ->
                setOf("sheet_end_button", "options_picker_button_main")
            InDriveScreen.MAP_LOCATION -> setOf("choose_address_map_btn_back")
            InDriveScreen.ORDER_HISTORY -> setOf("unifieddealhistorybackbutton")
            InDriveScreen.SETTINGS, InDriveScreen.SAFETY_CENTER -> setOf("navigation_icon")
            InDriveScreen.INTERCITY -> setOf("nav_button")
            InDriveScreen.INTERCITY_ROUTE -> setOf("close_button")
            InDriveScreen.COURIERS -> setOf("customer_sbs_form_back_button")
            else -> emptySet()
        }
        val dismissControls = snapshot.nodes.filter { it.isVisibleToUser && it.isEnabled && it.idSuffix() in dismissIds }
            .mapNotNull { it.bounds.intersect(viewport) }
        val paymentOptions = if (screen == InDriveScreen.PAYMENT_SELECTION) {
            val visible = snapshot.nodes.filter { it.isVisibleToUser && it.bounds.intersect(viewport) != null }
            paymentControls.mapNotNull { method ->
                visible.singleOrNull { it.idSuffix() in method.resourceIds }?.let { method to it }
            }.toMap()
        } else emptyMap()
        val selectedPayment = paymentOptions.entries.singleOrNull { (_, row) -> row.isSelected || row.checked == true }?.key
        val tripStatus = if (screen == InDriveScreen.TRIP_DETAILS) snapshot.nodes
            .filter { it.isVisibleToUser && it.bounds.intersect(viewport) != null &&
                it.idSuffix() == "deal_history_details_status_tag" }
            .flatMap { node -> listOfNotNull(node.text, node.contentDescription) }
            .mapNotNull { label ->
                when (label.replace('·', ' ').replace('•', ' ').replace(Regex("\\s+"), " ").trim().lowercase(Locale.ROOT)) {
                    "completed", "trip completed", "ride completed", "order completed", "سفر مکمل" ->
                        PastTripStatus.COMPLETED
                    "cancelled", "canceled", "ride cancelled", "ride canceled", "trip cancelled", "trip canceled",
                    "order cancelled", "order canceled", "سفر منسوخ" -> PastTripStatus.CANCELLED
                    else -> null
                }
            }.distinct().singleOrNull() else null
        return SemanticScreen(
            controls = targets,
            recognition = ScreenRecognition(screen, if (screen == InDriveScreen.UNKNOWN) 0 else 9),
            availablePayments = paymentOptions.keys,
            selectedPayment = selectedPayment,
            morePassengers = targets[GuidanceTarget.MORE_PASSENGERS]?.sourceIndex?.let { snapshot.nodes[it].checked },
            dismissControls = dismissControls,
            pastTripStatus = tripStatus,
        )
    }
}
