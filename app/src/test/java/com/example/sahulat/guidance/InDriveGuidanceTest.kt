package com.example.sahulat.guidance

import com.example.sahulat.accessibility.ScreenBounds
import com.example.sahulat.accessibility.ScreenNode
import com.example.sahulat.accessibility.ScreenSnapshot
import com.example.sahulat.assist.initialVoiceGoal
import com.example.sahulat.voice.followVoiceRequest
import java.io.File
import java.math.BigDecimal
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class InDriveGuidanceTest {
    @Test
    fun typedCheapRideKeepsOneGuidanceGoalFromHomeToFare() {
        val session = GuidanceSession()
        session.followVoiceRequest(requireNotNull(initialVoiceGoal("Get a cheap ride")))
        fun cueFor(fixture: String): GuidanceCue? {
            val snapshot = readSnapshot(fixture)
            val screen = InDriveGuidance.evaluate(snapshot, snapshot.windowBounds)
            return session.cueFor(TaskGuidance.plan(screen, session.goal))
        }

        assertEquals(GuidanceTarget.DESTINATION, cueFor("home")?.target?.target)
        assertEquals(GuidanceTarget.FROM, cueFor("destination")?.target?.target)
        assertEquals(GuidanceTarget.RIDE_CARD, cueFor("fare")?.target?.target)
        assertEquals(GuidanceGoal.CHEAPEST_RIDE, session.goal)
    }

    @Test
    fun typedCheapRideWithCarRequirementExcludesMotorcyclesFromLiveFareComparison() {
        val snapshot = readSnapshot("fare")
        val screen = InDriveGuidance.evaluate(snapshot, snapshot.windowBounds)
        val session = GuidanceSession()
        session.followVoiceRequest(requireNotNull(initialVoiceGoal("I want a cheap ride but I want a car")))
        val plan = TaskGuidance.plan(screen, session.goal)
        assertEquals(Vehicle.CAR, plan.advice?.option?.vehicle)
        assertEquals(screen.selectedRide?.key, plan.advice?.option?.key)
    }

    @Test
    fun homeLabelsResolveToTheirClickableControls() {
        val snapshot = readSnapshot("home")
        val result = InDriveGuidance.evaluate(snapshot, snapshot.windowBounds)

        assertEquals(InDriveScreen.HOME, result.screen)
        assertEquals(GuidanceTarget.DESTINATION, TaskGuidance.plan(result, GuidanceGoal.BOOK).target?.target)
        assertEquals(
            snapshot.nodes.first { it.resourceId?.endsWith("/title_view") == true }.bounds,
            result.controls[GuidanceTarget.PICKUP]?.bounds,
        )
    }

    @Test
    fun routePrefersTheFocusedFieldAndIgnoresHiddenFields() {
        val snapshot = readSnapshot("destination")
        val result = InDriveGuidance.evaluate(snapshot, snapshot.windowBounds)
        assertEquals(InDriveScreen.ROUTE_SELECTION, result.screen)
        assertEquals(GuidanceTarget.FROM, TaskGuidance.plan(result, GuidanceGoal.BOOK).target?.target)

        val destinationOnly = snapshot.copy(nodes = snapshot.nodes.map { node ->
            if (node.resourceId?.endsWith("/autocomplete_departure_field") == true) {
                node.copy(isVisibleToUser = false)
            } else {
                node
            }
        })
        assertEquals(
            GuidanceTarget.TO,
            TaskGuidance.plan(InDriveGuidance.evaluate(destinationOnly, snapshot.windowBounds), GuidanceGoal.BOOK).target?.target,
        )
    }

    @Test
    fun fareResolvesTheReadoutAndControlsWithoutSuggestingSubmission() {
        val snapshot = readSnapshot("fare")
        val result = InDriveGuidance.evaluate(snapshot, snapshot.windowBounds)
        assertEquals(InDriveScreen.FARE_SELECTION, result.screen)
        val plan = TaskGuidance.plan(result, GuidanceGoal.BOOK)
        assertEquals(GuidanceTarget.CURRENT_FARE, plan.target?.target)
        assertTrue(result.controls.keys.containsAll(
            setOf(
                GuidanceTarget.CURRENT_FARE, GuidanceTarget.INCREASE_FARE,
                GuidanceTarget.DECREASE_FARE, GuidanceTarget.FIND_DRIVERS,
            ),
        ))

        val readout = requireNotNull(plan.target).bounds
        val clipped = InDriveTargetResolver.resolve(snapshot, readout.copy(left = readout.left + 1))
        assertEquals(readout.copy(left = readout.left + 1), clipped[GuidanceTarget.CURRENT_FARE]?.bounds)
        assertFalse(clipped.containsKey(GuidanceTarget.FIND_DRIVERS))
        val empty = InDriveGuidance.evaluate(snapshot.copy(nodes = emptyList()), snapshot.windowBounds)
        assertEquals(InDriveScreen.UNKNOWN, empty.screen)
        assertNull(TaskGuidance.plan(empty, GuidanceGoal.BOOK).target)
        assertNull(empty.payment)
        assertNull(empty.autoAccept)
        assertNull(empty.pickup)
    }

    @Test
    fun fareCardsKeepTheirPricesAndExplicitDetails() {
        val snapshot = readSnapshot("fare")
        val result = InDriveGuidance.evaluate(snapshot, snapshot.windowBounds)
        val fares = result.options.associateBy { it.category }
        assertEquals(setOf("Mini", "Moto", "Ride A/C", "Premium"), fares.keys)
        assertEquals(Fare(BigDecimal("289"), "PKR", FareKind.CURRENT), result.selectedRide?.fare)
        assertEquals(Fare(BigDecimal("118"), "PKR", FareKind.ESTIMATED), fares["Moto"]?.fare)
        assertEquals(Fare(BigDecimal("347"), "PKR", FareKind.ESTIMATED), fares["Ride A/C"]?.fare)
        assertEquals(AirConditioning.NO, fares["Mini"]?.airConditioning)
        assertEquals(AirConditioning.YES, fares["Ride A/C"]?.airConditioning)
        assertEquals(AirConditioning.UNKNOWN, fares["Premium"]?.airConditioning)
        assertEquals(PaymentMethod.CASH, result.payment)
        assertEquals(false, result.autoAccept)
        assertTrue(!result.pickup.isNullOrBlank())
        assertTrue(!result.destination.isNullOrBlank())
        val ac = TaskGuidance.plan(result, GuidanceGoal.AC_CAR)
        assertEquals(fares["Ride A/C"]?.targetBounds, ac.target?.bounds)
        assertEquals(RideMismatch.NO_AC, ac.advice?.mismatch)
    }

    @Test
    fun optionsRemainRecognizableWithoutTheFareEditorAndDialogsStayUnknown() {
        val snapshot = readSnapshot("fare")
        val editorHidden = snapshot.copy(nodes = snapshot.nodes.map { node ->
            if (node.idSuffix() in setOf("selected_tariff_price", "sbs_increase_price_button", "sbs_decrease_price_button") ||
                node.contentDescription in setOf("Increase fare", "Decrease fare")
            ) node.copy(isVisibleToUser = false) else node
        })
        assertEquals(InDriveScreen.RIDE_OPTIONS, InDriveGuidance.evaluate(editorHidden, snapshot.windowBounds).screen)
        val dialog = snapshot.copy(nodes = snapshot.nodes + listOf("alertTitle", "button1").map { id ->
            snapshot.nodes.first().copy(resourceId = id)
        })
        assertEquals(InDriveScreen.UNKNOWN, InDriveGuidance.evaluate(dialog, snapshot.windowBounds).screen)
    }

    @Test
    fun fareSpotlightsStayAboveTheFixedRequestFooter() {
        val snapshot = readSnapshot("fare")
        val result = InDriveGuidance.evaluate(snapshot, snapshot.windowBounds)
        val footerTop = requireNotNull(result.fareFooterTop)
        val clippedRide = requireNotNull(result.options.first { it.category == "Ride A/C" }.targetBounds)
        assertEquals(footerTop, clippedRide.bottom)
        val coveredRide = result.options.first { it.category == "Premium" }
        assertNull(coveredRide.target())
        assertTrue(coveredRide.fare != null)
    }

    @Test
    fun aCourierCardIsExcludedFromThePassengerFareComparison() {
        val snapshot = readSnapshot("fare")
        val withCourier = snapshot.copy(nodes = snapshot.nodes.map { node ->
            if (node.idSuffix() == "sbs_tariff_title" && node.text == "Moto") {
                node.copy(text = "Couriers")
            } else node
        })
        val screen = InDriveGuidance.evaluate(withCourier, snapshot.windowBounds)
        assertFalse(screen.options.any { it.category == "Couriers" })
        assertEquals("Mini", TaskGuidance.plan(screen, GuidanceGoal.CHEAPEST_RIDE).advice?.option?.category)
    }

    @Test
    fun aCompetingScreenNeedsASecondSnapshotAndUnknownNeverReusesTargets() {
        val stability = ScreenStability()
        assertTrue(stability.accepts(ScreenRecognition(InDriveScreen.HOME, 9)))
        assertFalse(stability.accepts(ScreenRecognition(InDriveScreen.ROUTE_SELECTION, 6)))
        assertTrue(stability.needsConfirmation)
        assertFalse(stability.accepts(ScreenRecognition(InDriveScreen.UNKNOWN, 0)))
        assertFalse(stability.needsConfirmation)
        assertFalse(stability.accepts(ScreenRecognition(InDriveScreen.ROUTE_SELECTION, 6)))
        assertTrue(stability.accepts(ScreenRecognition(InDriveScreen.ROUTE_SELECTION, 6)))
    }

    private fun readSnapshot(screen: String): ScreenSnapshot {
        val filename = "indrive_$screen.xml"
        val reference = listOf(File("docs", filename), File("../docs", filename)).first { it.isFile }
        val tree = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(reference)
        val nodes = mutableListOf<ScreenNode>()
        fun visit(element: Element, parentIndex: Int?) {
            val values = Regex("-?\\d+").findAll(element.getAttribute("bounds")).map { it.value.toInt() }.toList()
            val bounds = ScreenBounds(values[0], values[1], values[2], values[3])
            val index = nodes.size
            nodes += ScreenNode(
                text = element.getAttribute("text").ifEmpty { null },
                contentDescription = element.getAttribute("content-desc").ifEmpty { null },
                resourceId = element.getAttribute("resource-id").ifEmpty { null },
                bounds = bounds,
                isClickable = element.getAttribute("clickable").toBoolean(),
                isEditable = element.getAttribute("class") == "android.widget.EditText",
                isVisibleToUser = bounds.hasArea,
                isSelected = element.getAttribute("selected").toBoolean(),
                parentIndex = parentIndex,
                hint = null,
                isEnabled = element.getAttribute("enabled").toBoolean(),
                isFocused = element.getAttribute("focused").toBoolean(),
                checked = if (element.getAttribute("checkable").toBoolean()) {
                    element.getAttribute("checked").toBoolean()
                } else null,
            )
            for (child in 0 until element.childNodes.length) {
                val node = element.childNodes.item(child)
                if (node is Element && node.tagName == "node") visit(node, index)
            }
        }
        visit(tree.getElementsByTagName("node").item(0) as Element, null)
        return ScreenSnapshot(1, 0, nodes, nodes.first().bounds)
    }
}
