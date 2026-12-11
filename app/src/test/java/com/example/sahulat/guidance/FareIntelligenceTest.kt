package com.example.sahulat.guidance

import com.example.sahulat.accessibility.ScreenBounds
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FareIntelligenceTest {
    @Test
    fun parsesOnlyCurrencyAmountsAndPreservesEstimateAndCurrentStatus() {
        assertEquals(Fare(BigDecimal("1234.5"), "PKR", FareKind.ESTIMATED),
            FareParser.parse("~ PKR 1,234.50", FareKind.DISPLAYED))
        assertEquals(Fare(BigDecimal("289"), "PKR", FareKind.CURRENT),
            FareParser.parse("Current fare: PKR289", FareKind.CURRENT))
        assertEquals(Fare(BigDecimal("12.5"), "EUR", FareKind.DISPLAYED),
            FareParser.parse("12,50 EUR", FareKind.DISPLAYED))
        for (label in listOf("5 minutes", "Mini 300", "PKR250 to PKR500", "PKR 13,45,6", "PKR -20")) {
            assertNull(FareParser.parse(label, FareKind.DISPLAYED))
        }
    }

    @Test
    fun readsPakistaniAndArabicDigitsAndBareAmountsInTrustedFareNodes() {
        for (label in listOf("600", "600.00", "۶۰۰", "٦٠٠٫٠٠")) {
            assertEquals("600", FareParser.parse(label, FareKind.DISPLAYED, "PKR")?.amount?.toPlainString())
            assertNull(FareParser.parse(label, FareKind.DISPLAYED))
        }
        assertEquals("1200", FareParser.parse("PKR ۱٬۲۰۰", FareKind.DISPLAYED)?.amount?.toPlainString())
    }

    @Test
    fun comparesOnlyEligibleComparableRidesAndRecalculatesWhenPricesChange() {
        val moto = ride("Moto", Vehicle.MOTORCYCLE, AirConditioning.UNKNOWN, "118")
        val mini = ride("Mini", Vehicle.CAR, AirConditioning.NO, "289", selected = true)
        val ac = ride("Ride A/C", Vehicle.CAR, AirConditioning.YES, "347")
        val premium = ride("Premium", Vehicle.CAR, AirConditioning.YES, "656")
        val options = listOf(moto, mini, ac, premium)
        val cheapest = requireNotNull(RideComparison.compare(GuidanceGoal.CHEAPEST_RIDE, options, mini))
        assertEquals(moto, cheapest.option)
        assertEquals(RideMismatch.LOWER_FARE, cheapest.mismatch)
        assertEquals(FareDifference(BigDecimal("171"), "PKR", true), cheapest.difference)
        assertEquals(mini, RideComparison.compare(GuidanceGoal.AFFORDABLE_CAR, options, mini)?.option)
        assertEquals(ac, RideComparison.compare(GuidanceGoal.AC_CAR, options, mini)?.option)
        val newPremium = premium.copy(fare = Fare(BigDecimal("330"), "PKR", FareKind.ESTIMATED))
        assertEquals(newPremium,
            RideComparison.compare(GuidanceGoal.AC_CAR, listOf(moto, mini, ac, newPremium), mini)?.option)
    }

    @Test
    fun uncertainEligibilityIsReportedAndNeverTreatedAsAnExplicitMismatch() {
        val unknown = ride("Premium", Vehicle.UNKNOWN, AirConditioning.UNKNOWN, "150", selected = true)
        val ac = ride("Ride A/C", Vehicle.CAR, AirConditioning.YES, "347")
        val missing = ride("Another car", Vehicle.CAR, AirConditioning.YES, null)
        val advice = requireNotNull(RideComparison.compare(GuidanceGoal.AC_CAR, listOf(ac, unknown, missing), unknown))
        assertEquals(ac, advice.option)
        assertTrue(advice.incomplete)
        assertNull(advice.mismatch)

        val otherCurrency = ac.copy(key = "other", fare = Fare(BigDecimal("5"), "USD", FareKind.ESTIMATED))
        val incomparable = requireNotNull(RideComparison.compare(GuidanceGoal.AC_CAR, listOf(ac, otherCurrency), null))
        assertNull(incomparable.option)
        assertTrue(incomparable.incomplete)

        val moto = ride("Moto", Vehicle.MOTORCYCLE, AirConditioning.UNKNOWN, "118", selected = true)
        val carAdvice = requireNotNull(RideComparison.compare(GuidanceGoal.AFFORDABLE_CAR, listOf(ac, moto), moto))
        assertEquals(RideMismatch.MOTORCYCLE, carAdvice.mismatch)
        assertFalse(carAdvice.incomplete)
    }

    private fun ride(
        category: String,
        vehicle: Vehicle,
        ac: AirConditioning,
        price: String?,
        selected: Boolean = false,
    ): RideOption = RideOption(
        category, category, vehicle, ac,
        price?.let { Fare(BigDecimal(it), "PKR", if (selected) FareKind.CURRENT else FareKind.ESTIMATED) },
        selected, ScreenBounds(0, 0, 100, 100),
    )
}
