package com.example.sahulat.guidance

import com.example.sahulat.R
import com.example.sahulat.accessibility.ScreenBounds
import com.example.sahulat.accessibility.ScreenNode
import com.example.sahulat.accessibility.ScreenSnapshot
import com.example.sahulat.assist.PassengerGoal
import com.example.sahulat.assist.PastRideRequest
import com.example.sahulat.assist.AssistIntent
import com.example.sahulat.assist.RidePreferences
import com.example.sahulat.assist.VehiclePreference
import com.example.sahulat.assist.bookingReviewWarnings
import com.example.sahulat.assist.cashRideRequest
import com.example.sahulat.assist.confirmsLostItem
import com.example.sahulat.assist.continuesPastRide
import com.example.sahulat.assist.explicitVoiceAction
import com.example.sahulat.assist.finishesOnTransition
import com.example.sahulat.assist.passengerGoal
import com.example.sahulat.assist.passengerScreenQuestion
import com.example.sahulat.assist.pastRideRequest
import com.example.sahulat.assist.screenQuestion
import com.example.sahulat.assist.step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.example.sahulat.voice.VoiceIntent

class PassengerCoverageTest {
    private val viewport = ScreenBounds(0, 0, 720, 1568)
    private val button = ScreenBounds(30, 400, 690, 510)

    @Test
    fun paymentSheetScopesTargetsAndRequiresPositiveSelectionEvidence() {
        val nodes = arrayOf(
            node("design_bottom_sheet"), node("payment_method_screen"), node("payment_method_list"),
            node("payment_method_list_item_pakistan_cash", enabled = false),
            node("payment_method_list_item_easy_paisa", clickable = true),
            node("form_button_submit_facelift", clickable = true),
        )
        val sheet = evaluate(*nodes)
        assertEquals(InDriveScreen.PAYMENT_SELECTION, sheet.screen)
        assertEquals(setOf(GuidanceTarget.CASH_OPTION, GuidanceTarget.EASYPAISA_OPTION), sheet.availablePayments)
        assertEquals(setOf(GuidanceTarget.EASYPAISA_OPTION), sheet.controls.keys)
        assertNull(sheet.selectedPayment)
        assertEquals(R.string.coverage_payment_unconfirmed, PassengerGoal.CASH.step(sheet)?.message)
        nodes[3] = nodes[3].copy(isSelected = true)
        assertEquals(GuidanceTarget.CASH_OPTION, evaluate(*nodes).selectedPayment)
    }

    @Test
    fun mapNeverTargetsDisabledOrClippedConfirmation() {
        val markers = arrayOf(node("choose_address_map_screen"), node("choose_address_map_pin"),
            node("choose_address_map_btn_back"))
        val unavailable = evaluate(*markers, node("choose_address_map_btn_done", clickable = true, enabled = false))
        assertEquals(InDriveScreen.MAP_LOCATION, unavailable.screen)
        assertNull(PassengerGoal.MAP.step(unavailable)?.target)
        val ready = evaluate(*markers, node("choose_address_map_btn_done", clickable = true))
        assertEquals(GuidanceTarget.MAP_DONE, PassengerGoal.MAP.step(ready)?.target)
        val clipped = evaluate(*markers, node("choose_address_map_btn_done", clickable = true).copy(
            bounds = ScreenBounds(32, 1570, 690, 1650),
        ))
        assertNull(PassengerGoal.MAP.step(clipped)?.target)
    }

    @Test
    fun passengerToggleUsesItsOwnLabelAndCheckedState() {
        val option = node("options_picker_boolean_item_cell", clickable = true).copy(checked = false)
        val screen = evaluate(option, node("", text = "More than 4 passengers", parent = 0),
            node("options_picker_text_item_text", clickable = true), node("options_picker_button_main"))
        assertEquals(InDriveScreen.RIDE_PREFERENCES, screen.screen)
        assertEquals(false, screen.morePassengers)
        assertEquals(R.string.coverage_more_passengers_off, PassengerGoal.GROUP_RIDE.step(screen)?.message)
        val differentOption = evaluate(option.copy(checked = true), node("", text = "Different option", parent = 0),
            node("options_picker_text_item_text", clickable = true), node("options_picker_button_main"))
        assertNull(differentOption.morePassengers)
        assertFalse(GuidanceTarget.MORE_PASSENGERS in differentOption.controls)
    }

    @Test
    fun historyJourneyUsesMenuRowsAndSuppressesUnderlyingBookingControls() {
        val home = evaluate(node("form_step_by_choose_destination_destination_button", clickable = true),
            node("form_floatingactionbutton_menu", clickable = true))
        val goal = requireNotNull(passengerGoal("Can I see my previous trips?"))
        assertEquals(goal, passengerGoal("مجھے پچھلے سفر دیکھنے ہیں"))
        assertEquals(goal, passengerGoal("purani rides dikhao"))
        assertEquals(GuidanceTarget.OPEN_MENU, goal.step(home)?.target)
        val menu = arrayOf(node("main_fragmentcontainerview_navigation"),
            node("navigation_drawer_container_profile", clickable = true),
            node("navigation_drawer_recyclerview"), node("", clickable = true, parent = 2),
            node("navigation_drawer_item_textview_name", text = "Order history", parent = 3),
            node("form_step_by_choose_destination_destination_button", clickable = true))
        val open = evaluate(*menu)
        assertEquals(InDriveScreen.SIDE_MENU, open.screen)
        assertFalse(GuidanceTarget.DESTINATION in open.controls)
        assertEquals(GuidanceTarget.ORDER_HISTORY, goal.step(open)?.target)
        val duplicate = evaluate(*menu, node("", clickable = true, parent = 2).copy(bounds = button.copy(top = 350)),
            node("navigation_drawer_item_textview_name", text = "Order history", parent = 6))
        assertNull(goal.step(duplicate))
        assertEquals(InDriveScreen.UNKNOWN, evaluate(*menu, node("alertTitle"), node("button1")).screen)
    }

    @Test
    fun reviewSeparatesKnownConflictsFromUnknownDetails() {
        val selected = RideOption("synthetic", "Example", Vehicle.MOTORCYCLE, AirConditioning.UNKNOWN,
            null, true, button)
        val screen = SemanticScreen(emptyMap(), listOf(selected),
            currentFare = FareParser.parse("Rs 650", FareKind.CURRENT))
        val preferences = RidePreferences(600, VehiclePreference.CAR, acRequired = true)
        val warnings = bookingReviewWarnings(screen, preferences, requiresCash = true)
        assertTrue(R.string.coverage_review_budget in warnings)
        assertTrue(R.string.coverage_review_vehicle in warnings)
        assertTrue(R.string.coverage_review_ac_unknown in warnings)
        assertTrue(R.string.coverage_review_cash_unknown in warnings)
        assertFalse(R.string.coverage_review_ac in warnings)
    }

    @Test
    fun reviewRequestsUseTheLocalFareReview() {
        val fare = SemanticScreen(emptyMap(), recognition = ScreenRecognition(InDriveScreen.FARE_SELECTION, 9))
        assertEquals(AssistIntent.REVIEW, screenQuestion("Review my ride before I send it", fare)?.intent)
        assertEquals(AssistIntent.REVIEW, screenQuestion("درخواست بھیجنے سے پہلے تفصیل دیکھ لیں", fare)?.intent)
        val history = fare.copy(recognition = ScreenRecognition(InDriveScreen.ORDER_HISTORY, 9))
        assertNull(screenQuestion("Review my ride before I send it", history))
    }

    @Test
    fun profileRecognitionUsesVisibleAccountAndPagerSignals() {
        val account = node("profile_fragment_user_info", clickable = true)
        val pager = node("profile_fragment_pager")
        assertEquals(InDriveScreen.PROFILE, evaluate(account, pager).screen)
        assertEquals(InDriveScreen.UNKNOWN, evaluate(account).screen)
    }

    @Test
    fun lostItemRequestsDistinguishAConfirmedTripFromAnAmbiguousLoss() {
        assertEquals(PastRideRequest.LOST_ITEM,
            pastRideRequest("I forgot smth in a prevuous ride", InDriveScreen.HOME))
        assertEquals(PastRideRequest.CONFIRM_LOST_ITEM, pastRideRequest("I forgot something", InDriveScreen.HOME))
        assertEquals(PastRideRequest.LOST_ITEM, pastRideRequest("I forgot something", InDriveScreen.ORDER_HISTORY))
        assertEquals(PastRideRequest.LOST_ITEM, pastRideRequest("My wallet is still in the cab", InDriveScreen.HOME))
        assertEquals(PastRideRequest.LOST_ITEM, pastRideRequest("میرا فون گاڑی میں رہ گیا", InDriveScreen.HOME))
        assertEquals(PastRideRequest.LOST_ITEM, pastRideRequest("Mera phone gari mein reh gaya", InDriveScreen.HOME))
        assertNull(pastRideRequest("I forgot to order a ride", InDriveScreen.HOME))
        assertEquals(true, confirmsLostItem("Yes, please"))
        assertEquals(false, confirmsLostItem("No"))
        assertEquals(VoiceIntent.Next, explicitVoiceAction("What’s the first step?"))
        assertTrue(continuesPastRide("Can you show me?"))
        assertTrue(continuesPastRide("What should I write?"))
        assertFalse(continuesPastRide("Help me book a ride"))
    }

    @Test
    fun lostItemGuidanceNeverGuessesWhichPastRideOrAnInaccessibleChatControl() {
        val home = evaluate(node("form_step_by_choose_destination_destination_button", clickable = true),
            node("form_floatingactionbutton_menu", clickable = true))
        val history = evaluate(node("UnifiedDealHistoryBackButton", clickable = true),
            node("expandable_navigation_bar_large_title"), node("deal_history_list_container"))
        val support = node("deal_history_details_support_button")
        val details = evaluate(node("deal_history_details_scroll_view"), node("deal_history_details_actions"), support)
        val goal = PassengerGoal.LOST_ITEM
        assertEquals(GuidanceTarget.OPEN_MENU, goal.step(home)?.target)
        assertEquals(R.string.trip_choose_ride, goal.step(history)?.message)
        assertNull(goal.step(history)?.target)
        assertEquals(InDriveScreen.TRIP_DETAILS, details.screen)
        assertEquals(GuidanceTarget.TRIP_SUPPORT, goal.step(details)?.target)
        val inaccessible = evaluate(node("main_container"), support)
        assertEquals(R.string.trip_lost_support_message, goal.step(inaccessible)?.message)
        assertNull(goal.step(inaccessible)?.target)
        val offscreen = evaluate(node("deal_history_details_scroll_view"), node("deal_history_details_status_tag"),
            support.copy(isVisibleToUser = false))
        assertEquals(R.string.trip_find_support, goal.step(offscreen)?.message)
        assertNull(goal.step(offscreen)?.target)
    }

    @Test
    fun pastRideSupportAndReceiptUseDifferentControls() {
        val screen = evaluate(node("deal_history_details_scroll_view"), node("deal_history_details_actions"),
            node("deal_history_details_receipt_button"), node("deal_history_details_support_button"))
        assertEquals(PastRideRequest.ISSUE, pastRideRequest("I was overcharged on my last ride", InDriveScreen.HOME))
        assertEquals(PastRideRequest.RECEIPT, pastRideRequest("Can I get a receipt?", InDriveScreen.HOME))
        assertEquals(GuidanceTarget.TRIP_SUPPORT, PassengerGoal.PAST_RIDE_ISSUE.step(screen)?.target)
        assertEquals(GuidanceTarget.TRIP_RECEIPT, PassengerGoal.PAST_RIDE_RECEIPT.step(screen)?.target)
    }

    @Test
    fun historyFiltersAndTripStatusUseObservedControlsWithoutRepeatingTheTrip() {
        val history = evaluate(node("UnifiedDealHistoryBackButton", clickable = true),
            node("expandable_navigation_bar_large_title"), node("deal_history_list_container"),
            node("filter", clickable = true, text = "City rides"))
        val details = evaluate(node("deal_history_details_scroll_view"), node("deal_history_details_actions"),
            node("deal_history_details_status_tag", text = "Ride · Completed"),
            node("deal_history_details_repeat_ride_button"), node("deal_history_details_return_route_button"))
        assertEquals(GuidanceTarget.HISTORY_CITY_RIDES, passengerScreenQuestion("Show city rides", history)?.target)
        assertEquals(R.string.screen_status_complete, passengerScreenQuestion("Was this ride completed?", details)?.message)
        val repeat = passengerScreenQuestion("What does Repeat ride do?", details)
        assertEquals(R.string.trip_repeat_explain, repeat?.message)
        assertNull(repeat?.target)
        assertFalse(PassengerGoal.HISTORY.finishesOnTransition(InDriveScreen.ORDER_HISTORY, details))
    }

    @Test
    fun cashAndCheapCarAreRecognizedAsOneBookingRequest() {
        assertEquals(GuidanceGoal.AFFORDABLE_CAR, cashRideRequest("I want a cheap car and I only have cash")?.goal)
        assertEquals(GuidanceGoal.CHEAPEST_RIDE, cashRideRequest("Find me a cheap ride and I’ll pay cash")?.goal)
        assertNull(cashRideRequest("What about a cheap car and cash?"))
    }

    @Test
    fun supportingFlowsUseScopedSettingsAndEducationalSafetyControls() {
        val appearance = requireNotNull(passengerGoal("Where in settings can I find dark mode?"))
        val location = requireNotNull(passengerGoal("Who can see my location?"))
        val settings = evaluate(node("app_settings_common_screen"), node("app_settings_common_navigation_bar"),
            node("app_settings_common_list"), node("app_settings_common_list_item_appearance", clickable = true),
            node("app_settings_common_list_item_location_sharing", clickable = true))
        assertEquals(GuidanceTarget.APP_APPEARANCE, appearance.step(settings)?.target)
        assertEquals(GuidanceTarget.APP_LOCATION, location.step(settings)?.target)

        val verification = requireNotNull(passengerGoal("How does inDrive verify drivers?"))
        val safety = evaluate(node("SafetyCenterHeaderTipsLabel"), node("SafetyCenterEmergencyContactsButton"),
            node("safety_center_tip_item_3", clickable = true),
            node("safety_center_tip_item_text", text = "Drivers verification", parent = 2),
            node("SafetyCenterCallEmergencyButton", clickable = true))
        assertEquals(InDriveScreen.SAFETY_CENTER, safety.screen)
        assertEquals(setOf(GuidanceTarget.DRIVER_VERIFICATION_TIP), safety.controls.keys)
        assertEquals(GuidanceTarget.DRIVER_VERIFICATION_TIP, verification.step(safety)?.target)
        assertNull(verification.step(settings))
    }

    @Test
    fun cityRouteRepairFinishesAtTheNextFarePreviewAndCanExplainSimilarResults() {
        val edit = requireNotNull(passengerGoal("I put the wrong pickup point"))
        assertEquals(PassengerGoal.EDIT_PICKUP, edit)
        assertEquals(PassengerGoal.EDIT_DESTINATION, passengerGoal("Change my destination"))
        assertEquals(PassengerGoal.MANAGE_PLACES, passengerGoal("Show my saved places"))
        val preview = SemanticScreen(
            mapOf(GuidanceTarget.FARE_EDIT_BACK to ResolvedTarget(GuidanceTarget.FARE_EDIT_BACK, button, false)),
            recognition = ScreenRecognition(InDriveScreen.FARE_SELECTION, 9),
        )
        val route = SemanticScreen(
            mapOf(GuidanceTarget.FROM to ResolvedTarget(GuidanceTarget.FROM, button, false),
                GuidanceTarget.SAVED_TAB to ResolvedTarget(GuidanceTarget.SAVED_TAB, button, false, isSelected = true)),
            recognition = ScreenRecognition(InDriveScreen.ROUTE_SELECTION, 9),
        )
        assertEquals(GuidanceTarget.FARE_EDIT_BACK, edit.step(preview)?.target)
        assertEquals(GuidanceTarget.FROM, edit.step(route)?.target)
        assertEquals(R.string.route_choose_saved, PassengerGoal.SAVED.step(route)?.message)
        assertNull(PassengerGoal.SAVED.step(route)?.target)
        assertEquals(R.string.route_compare_results, passengerScreenQuestion("Which result has the right address?", route)?.message)
        assertTrue(edit.finishesOnTransition(InDriveScreen.ROUTE_SELECTION, preview))
        assertFalse(edit.finishesOnTransition(InDriveScreen.FARE_SELECTION, route))
    }

    @Test
    fun extraStopHelpOnlyPointsToAVerifiedSearchField() {
        val fare = SemanticScreen(emptyMap(), recognition = ScreenRecognition(InDriveScreen.FARE_SELECTION, 9))
        val hint = passengerScreenQuestion("Can I make an extra stop?", fare)
        assertEquals(R.string.route_add_stop, hint?.message)
        assertNull(hint?.target)
        val stopSearch = evaluate(node("autocomplete_destination_field", clickable = true).copy(isEditable = true))
        assertEquals(InDriveScreen.ROUTE_SELECTION, stopSearch.screen)
        val field = passengerScreenQuestion("راستے میں رکنا ہے", stopSearch)
        assertEquals(R.string.route_search_stop, field?.message)
        assertEquals(GuidanceTarget.TO, field?.target)
        val unknown = fare.copy(recognition = ScreenRecognition(InDriveScreen.UNKNOWN, 0))
        assertNull(passengerScreenQuestion("Can I add a stop?", unknown))
    }

    @Test
    fun intercityFieldsKeepTheirOwnMeaningAndDoNotEndTheGoalOnEntry() {
        val search = evaluate(node("departure_field"),
            node("text_field_input", parent = 0),
            node("destination_field"), node("text_field_input", parent = 2).copy(isFocused = true),
            node("choose_on_map_button", clickable = true))
        val goal = requireNotNull(passengerGoal("I need a ride to another city"))
        assertEquals(InDriveScreen.INTERCITY_ROUTE, search.screen)
        assertFalse(goal.finishesOnTransition(InDriveScreen.INTERCITY, search))
        assertEquals(GuidanceTarget.INTERCITY_TO, goal.step(search)?.target)
        assertFalse(GuidanceTarget.TO in search.controls)
        assertEquals(PassengerGoal.INTERCITY_DELIVERY, passengerGoal("Send a parcel to another city"))
    }

    @Test
    fun courierAndFreightNeverResolveACityRideOrOrderSubmissionControl() {
        val courier = evaluate(node("customer_sbs_form_back_button"), node("customer_sbs_form_navigation_container"),
            node("order_form_fields_form_input_text_view_content", clickable = true),
            node("form_input_text_middle", text = "To", parent = 2),
            node("form_button_submit", clickable = true))
        assertEquals(InDriveScreen.COURIERS, courier.screen)
        assertEquals(setOf(GuidanceTarget.COURIER_TO), courier.controls.keys)
        assertEquals(GuidanceTarget.COURIER_TO, passengerGoal("I want to send a package")?.step(courier)?.target)

        val freight = evaluate(node("order_form_edit_text_layout_departure", clickable = true),
            node("order_form_edit_text_layout_description", clickable = true),
            node("order_form_button_submit", clickable = true))
        assertEquals(InDriveScreen.FREIGHT, freight.screen)
        assertEquals(setOf(GuidanceTarget.FREIGHT_FROM, GuidanceTarget.FREIGHT_CARGO), freight.controls.keys)
        assertEquals(GuidanceTarget.FREIGHT_FROM, passengerGoal("I need to move furniture")?.step(freight)?.target)
        assertEquals(GuidanceTarget.FREIGHT_CARGO, passengerScreenQuestion("Where are the cargo details?", freight)?.target)
        assertEquals(InDriveScreen.UNKNOWN,
            evaluate(node("order_form_edit_text_layout_departure", clickable = true)).screen)
    }

    @Test
    fun packageDeliveryRequestsInMixedLanguageUseTheExistingCourierSteps() {
        val localDelivery = listOf(
            "package deliver krwana hai",
            "Mujhe ek parcel bhijwana hai",
            "Can someone pick up my envelope?",
            "پیکیج ڈیلیور کروانا ہے",
            "یہ لفافہ کسی کو پہنچانا ہے",
        )
        localDelivery.forEach { request ->
            assertEquals(request, PassengerGoal.COURIER_DELIVERY, passengerGoal(request))
        }
        assertEquals(PassengerGoal.INTERCITY_DELIVERY, passengerGoal("Doosre shehar parcel bhijwana hai"))
        assertEquals(PassengerGoal.INTERCITY_DELIVERY, passengerGoal("دوسرے شہر پیکیج بھیجنا ہے"))
        assertNull(passengerGoal("I don't want to send a package"))
        assertNull(passengerGoal("Package deliver nahi karwana"))
        assertNull(passengerGoal("I want to track my courier package"))
        assertNull(passengerGoal("What is this software package?"))
    }

    @Test fun courierPickupAndDetailsUseOnlyControlsOnTheCourierForm() {
        val screen = evaluate(node("customer_sbs_form_back_button"),
            node("order_form_fields_section_recycler_view_content"),
            node("order_form_fields_form_input_text_view_content", clickable = true, parent = 1),
            node("order_form_fields_form_input_text_view_content", clickable = true, parent = 1),
            node("form_input_text_middle", text = "To", parent = 3),
            node("form_input_text_end", text = "Add stops", parent = 3),
            node("details", text = "Enter details", clickable = true),
            node("submit", text = "Send request", clickable = true))
        assertEquals(GuidanceTarget.COURIER_PICKUP, passengerScreenQuestion("Kahan se uthana hai?", screen)?.target)
        assertEquals(GuidanceTarget.COURIER_DETAILS, passengerScreenQuestion("Where are the parcel details?", screen)?.target)
        val review = passengerScreenQuestion("Double-check the delivery before I submit", screen)
        assertEquals(R.string.service_courier_review, review?.message)
        assertNull(review?.target)
        assertNull(passengerScreenQuestion("Where is pickup?", screen.copy(controls = emptyMap()))?.target)
    }

    @Test fun freightSchedulingAndReviewKeepSubmissionUserControlled() {
        val screen = evaluate(node("order_form_edit_text_layout_departure", clickable = true),
            node("order_form_edit_text_layout_description", clickable = true),
            node("order_form_chip_view_fast_pickup", clickable = true),
            node("order_form_chip_view_delivery", text = "Schedule delivery", clickable = true),
            node("submit", text = "Send request", clickable = true))
        assertEquals(GuidanceTarget.FREIGHT_SCHEDULE, passengerScreenQuestion("Can I schedule pickup tomorrow?", screen)?.target)
        assertEquals(GuidanceTarget.FREIGHT_FAST_PICKUP, passengerScreenQuestion("Where is Fast pickup?", screen)?.target)
        assertEquals(R.string.service_freight_timing_choices, passengerScreenQuestion("What pickup times can I choose?", screen)?.message)
        val missing = passengerScreenQuestion("Can I schedule pickup tomorrow?",
            screen.copy(controls = screen.controls - GuidanceTarget.FREIGHT_SCHEDULE))
        assertEquals(R.string.service_freight_find_timing, missing?.message)
        assertNull(missing?.target)
        val review = passengerScreenQuestion("What should I check before I send the request?", screen)
        assertEquals(R.string.service_freight_review, review?.message)
        assertNull(review?.target)
    }

    private fun evaluate(vararg nodes: ScreenNode): SemanticScreen =
        InDriveGuidance.evaluate(ScreenSnapshot(1, 0, nodes.toList(), viewport), viewport)

    private fun node(id: String, clickable: Boolean = false, enabled: Boolean = true, text: String? = null,
        parent: Int? = null,
    ) = ScreenNode(text, null, id, button, clickable, false, true, false, parent, null, enabled, false)
}
