package com.example.sahulat.overlay

import com.example.sahulat.accessibility.ScreenBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelPlacementTest {
    @Test fun choosesBandsOutsideBothRouteFieldsAndSearchResults() {
        val view = ScreenBounds(32, 48, 620, 980)
        val controls = listOf(
            ScreenBounds(32, 226, 688, 338),
            ScreenBounds(32, 354, 688, 466),
            ScreenBounds(32, 480, 688, 980),
        )
        val positions = availablePanelBands(view, controls, margin = 12)
        assertEquals(listOf(ScreenBounds(32, 48, 620, 214)), positions)
        assertTrue(positions.none { band -> controls.any { it.intersect(band) != null } })
    }

    @Test fun givesNoRoomWhenKeyboardLeavesOnlyProtectedControls() {
        val view = ScreenBounds(24, 200, 650, 430)
        assertTrue(availablePanelBands(view, listOf(view), margin = 8).isEmpty())
    }
}
