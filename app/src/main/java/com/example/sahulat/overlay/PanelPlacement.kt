package com.example.sahulat.overlay

import com.example.sahulat.accessibility.ScreenBounds

internal fun availablePanelBands(
    space: ScreenBounds,
    protected: List<ScreenBounds>,
    margin: Int,
): List<ScreenBounds> {
    if (!space.hasArea) return emptyList()
    return protected.fold(listOf(space)) { bands, control ->
        val obstacle = control.copy(top = control.top - margin, bottom = control.bottom + margin)
        bands.flatMap { band ->
            if (band.intersect(obstacle) == null) listOf(band)
            else listOf(band.copy(bottom = obstacle.top), band.copy(top = obstacle.bottom)).filter { it.hasArea }
        }
    }
}
