package com.example.sahulat.assist

import com.example.sahulat.R
import com.example.sahulat.accessibility.ScreenBounds
import com.example.sahulat.accessibility.ScreenNode
import com.example.sahulat.accessibility.ScreenSnapshot
import com.example.sahulat.guidance.GuidanceTarget
import org.junit.Assert.*
import org.junit.Test

class ScreenEvidenceTest {
    private val viewport = ScreenBounds(0, 0, 720, 1500)
    private val button = ScreenBounds(32, 400, 500, 510)

    @Test
    fun tripStatusRequiresUnambiguousScreenEvidence() {
        val assigned = node("trip_status", "Driver assigned", clickable = false)
        assertEquals(R.string.screen_status_assigned,
            observedTripStatusReply("Has my driver been assigned?", evidence(assigned))?.message)
        val arriving = node("trip_status_new", "Driver arrived", clickable = false)
        assertNull(observedTripStatusReply("What is the trip status?", evidence(assigned, arriving)))
        assertNull(observedTripStatusReply("Has my driver been assigned?", evidence(node("button", "Find drivers"))))
    }

    @Test
    fun unclassifiedScreenKeepsLocalLabelsAndSharesOnlyCanonicalFacts() {
        val screen = evidence(
            node("title", "Appearance", clickable = false),
            node("theme_option", "Dark", bounds = button.copy(top = 520, bottom = 620)),
            node("driver_name", "Example Person"),
            node("item", "Contact at +92 310 555 0123"),
            node("editor", "Private note").copy(isEditable = true),
            node("custom_button", "Restore defaults", bounds = button.copy(top = 650, bottom = 750)),
        )
        assertEquals(setOf(ScreenTopic.APPEARANCE, ScreenTopic.DARK_THEME), screen.shareable.mapNotNull { it.topic }.toSet())
        assertFalse(screen.items.any { "Example" in it.label || "555" in it.label || "Private" in it.label })
        assertEquals(R.string.screen_summary, generalScreenReply("Read this screen to me", screen)?.message)
        assertTrue(generalScreenReply("Where is restore defaults?", screen)?.point == true)
    }

    @Test
    fun englishUrduAndRomanUrduPointToTheSameLiveTarget() {
        val screen = evidence(node("theme_option", "Dark"))
        val en = generalScreenReply("Where is dark mode?", screen)
        val ur = generalScreenReply("ڈارک موڈ کہاں ہے؟", screen)
        val roman = generalScreenReply("Dark mode kahan hai?", screen)
        assertEquals(en, ur)
        assertEquals(en, roman)
        assertEquals(GuidanceTarget.SCREEN_CONTROL, screen.targetFrom(screen, en!!.item!!.id, 1100)?.target)
        assertEquals(R.string.screen_explain_button,
            generalScreenReply("What does it mean?", screen, en.item!!.id)?.message)
    }

    @Test
    fun duplicateControlsAndInvisibleOrChangedTargetsAreRejected() {
        val node = node("action", "Support")
        val duplicates = evidence(node, node.copy(bounds = button.copy(top = 560, bottom = 670)))
        assertEquals(R.string.screen_ambiguous, generalScreenReply("Where is support?", duplicates)?.message)
        assertNull(duplicates.targetFrom(duplicates, duplicates.items.first().id, 1100))
        val first = evidence(node)
        val id = first.items.single().id
        assertNull(first.targetFrom(first, id, 4100))
        assertNull(evidence(node.copy(isEnabled = false)).targetFrom(first, id, 1100))
        assertNull(first.copy(windowId = 2).targetFrom(first, id, 1100))
        val moved = evidence(node.copy(bounds = button.copy(top = 530, bottom = 640)))
        assertEquals(530, moved.targetFrom(first, id, 1100)?.bounds?.top)
    }

    @Test
    fun unknownAndChangedScreenInformationHasAnExplicitLocalFallback() {
        assertEquals(R.string.screen_no_evidence, generalScreenReply("What is happening?", evidence())?.message)
        val status = evidence(node("status_title", "Driver arrived", clickable = false))
        assertEquals(R.string.screen_status_arrived,
            generalScreenReply("Does it say the driver arrived?", status)?.message)
        val pickup = evidence(node("estimate", "Arrives in 8 min", clickable = false))
        assertEquals(8, generalScreenReply("What is the pickup time?", pickup)?.item?.value)
        val fare = evidence(node("cost", "PKR 550", clickable = false))
        assertEquals(R.string.screen_observed_fare, generalScreenReply("What fare is shown?", fare)?.message)
        assertEquals(550, fare.shareable.single().value)
    }

    @Test
    fun arrivingDriverHeaderAndCashRowProvidePickupDetails() {
        val arrival = node("status_title", "Driver is arriving in ~3 min", clickable = false)
        val car = node("vehicle_title", "White Example Sedan", clickable = false)
        val fare = node("fare_label", "PKR420 Cash", clickable = false)
        val facts = requireNotNull(driverPickupFacts(evidence(arrival, car, fare)))
        assertEquals(ScreenTopic.APPROACHING, facts.status)
        assertEquals(3, facts.minutes)
        assertEquals("White Example Sedan", facts.car)
        assertEquals(420, facts.fare)
        assertNull(driverPickupFacts(evidence(car, fare)))
        assertNull(driverPickupFacts(evidence(arrival, car, fare, node("title", "Why do you want to cancel?"))))
        assertEquals(R.string.driver_cancel_reason_only,
            observedTripStatusReply("How do I cancel?", evidence(node("title", "Why do you want to cancel?")))?.message)
    }

    private fun evidence(vararg nodes: ScreenNode) =
        ScreenEvidenceReader.read(ScreenSnapshot(1, 1000, nodes.toList(), viewport), viewport)

    private fun node(id: String, text: String, clickable: Boolean = true, bounds: ScreenBounds = button) =
        ScreenNode(text, null, id, bounds, clickable, false, true, false, null, null, true, false)
}
