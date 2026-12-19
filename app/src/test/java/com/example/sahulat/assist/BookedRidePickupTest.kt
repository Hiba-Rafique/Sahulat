package com.example.sahulat.assist

import com.example.sahulat.accessibility.ScreenBounds
import com.example.sahulat.accessibility.ScreenNode
import com.example.sahulat.accessibility.ScreenSnapshot
import org.junit.Assert.*
import org.junit.Test

class BookedRidePickupTest {
    private val screen = ScreenBounds(0, 0, 500, 1000)
    private val reader = BookedRidePickup()

    @Test
    fun keepsHeaderDetailsWhenPaymentScrollsIntoView() {
        observe(1_000, "Driver is arriving in ~3 min", "White Example Sedan", "Driver is 1.2 km away")
        val header = requireNotNull(reader.current)
        assertEquals(3, header.minutes)
        assertEquals("White Example Sedan", header.car)
        assertEquals("1.2", header.distanceKm)
        assertNull(header.fare)
        observe(5_000, "Payment", "PKR420", "Cash", "Your current ride", "Cancel the ride")
        val payment = requireNotNull(reader.current)
        assertEquals(420, payment.fare)
        assertEquals(header.car, payment.car)
        assertEquals(header.minutes, payment.minutes)
        assertTrue(payment.rememberedEstimate)
        assertFalse(payment.statusVisible)
        observe(95_000, "Payment", "PKR420 Cash", "Your current ride", "Cancel the ride")
        assertNull(reader.current?.minutes)
        assertNull(reader.current?.distanceKm)
    }

    @Test
    fun ignoresOfferPricesAndClearsFactsWhenBookingEnds() {
        observe(1_000, "Driver is arriving in ~3 min", "White Example Sedan", "PKR420 Cash")
        assertEquals(420, reader.current?.fare)
        observe(2_000, "Choose a driver", "PKR200 Cash", "2 min", "Accept")
        assertNull(reader.current)
        observe(3_000, "Payment", "PKR460 Cash", "Your current ride", "Cancel the ride")
        assertEquals(460, reader.current?.fare)
        assertNull(reader.current?.car)
        observe(4_000, "Driver arrived", "Cancel your request?", "PKR460 Cash")
        assertNull(reader.current)
    }

    private fun observe(at: Long, vararg labels: String) {
        val nodes = labels.mapIndexed { index, label ->
            val top = 50 + index * 40
            ScreenNode(label, null, null, ScreenBounds(25, top, 400, top + 32), false, false, true, false,
                null, null, true, false)
        }
        reader.observe(ScreenSnapshot(1, at, nodes, screen), screen)
    }
}
