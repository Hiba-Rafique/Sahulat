package com.example.sahulat.guidance

import com.example.sahulat.accessibility.ScreenSnapshot

internal data class ScreenRecognition(val screen: InDriveScreen, val confidence: Int)

internal object InDriveScreenClassifier {
    fun classify(snapshot: ScreenSnapshot, data: SemanticScreen): ScreenRecognition {
        val nodes = snapshot.nodes
        val ids = nodes.asSequence().filter { it.isVisibleToUser && it.bounds.hasArea }
            .map { it.idSuffix() }.toSet()
        if ("alerttitle" in ids && ("button1" in ids || "button2" in ids)) return unknown

        val controls = data.controls
        val editableFields = listOf(GuidanceTarget.FROM, GuidanceTarget.TO).count { target ->
            controls[target]?.sourceIndex?.let(nodes::getOrNull)?.isEditable == true
        }
        val autocomplete = ids.any { it == "autocomplete_results_list" || it == "autocomplete_close_button" ||
            it.startsWith("autocomplete_departure_field") || it.startsWith("autocomplete_destination_field") }
        val route = editableFields * 3 + if (autocomplete && editableFields > 0) 3 else 0
        val fareControls = listOf(GuidanceTarget.INCREASE_FARE, GuidanceTarget.DECREASE_FARE).count(controls::containsKey)
        val hasFare = GuidanceTarget.CURRENT_FARE in controls
        val footer = GuidanceTarget.FIND_DRIVERS in controls && (GuidanceTarget.PAYMENT in controls ||
            "form_footer_container" in ids)
        val fare = if (hasFare || fareControls > 0) {
            (if (hasFare) 4 else 0) + fareControls * 2 + (if (footer) 2 else 0) +
                (if (data.selectedRide != null) 2 else 0)
        } else 0
        val options = if (fare < 6 && data.options.size >= 2) {
            5 + (if (data.options.any { it.fare != null }) 2 else 0) + (if (footer) 1 else 0)
        } else 0
        val homeMarker = ids.any { it == "widget_container_rh_choose_destination" ||
            it == "widget_container_shelf_verticals_rh_tariffs" || it == "form_step_by_choose_destination_destination_button" }
        val home = if (GuidanceTarget.DESTINATION in controls || GuidanceTarget.PICKUP in controls) {
            (if (GuidanceTarget.DESTINATION in controls) 3 else 0) +
                (if (GuidanceTarget.PICKUP in controls) 2 else 0) + (if (homeMarker) 4 else 0)
        } else 0

        val ranked = listOf(
            ScreenRecognition(InDriveScreen.ROUTE_SELECTION, route),
            ScreenRecognition(InDriveScreen.FARE_SELECTION, fare),
            ScreenRecognition(InDriveScreen.RIDE_OPTIONS, options),
            ScreenRecognition(InDriveScreen.HOME, home),
        ).sortedByDescending { it.confidence }
        val best = ranked.first()
        return if (best.confidence >= 6 && best.confidence - ranked[1].confidence >= 2) best else unknown
    }

    private val unknown = ScreenRecognition(InDriveScreen.UNKNOWN, 0)
}

internal class ScreenStability {
    private var stable = InDriveScreen.UNKNOWN
    private var pending: InDriveScreen? = null

    // A competing screen needs confirmation; an unverified snapshot cannot drive an overlay.
    fun accepts(recognition: ScreenRecognition): Boolean {
        val screen = recognition.screen
        if (screen == InDriveScreen.UNKNOWN) {
            pending = null
            return false
        }
        if (screen == stable || stable == InDriveScreen.UNKNOWN || recognition.confidence >= 9 ||
            pending == screen
        ) {
            stable = screen
            pending = null
            return true
        }
        pending = screen
        return false
    }

    val needsConfirmation: Boolean get() = pending != null

    fun reset() {
        stable = InDriveScreen.UNKNOWN
        pending = null
    }
}
