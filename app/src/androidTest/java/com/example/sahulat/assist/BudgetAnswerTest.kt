package com.example.sahulat.assist

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.sahulat.accessibility.ScreenBounds
import com.example.sahulat.guidance.AirConditioning
import com.example.sahulat.guidance.Fare
import com.example.sahulat.guidance.FareKind
import com.example.sahulat.guidance.RideOption
import com.example.sahulat.guidance.SemanticScreen
import com.example.sahulat.guidance.Vehicle
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BudgetAnswerTest {
    @Test fun spokenBudgetAnswerListsObservedOptionsInEnglishAndUrdu() {
        val rides = listOf(
            ride("Moto", 118, Vehicle.MOTORCYCLE, AirConditioning.NO),
            ride("Mini", 289, Vehicle.CAR, AirConditioning.UNKNOWN).copy(selected = true),
            ride("Ride A/C", 347, Vehicle.CAR, AirConditioning.YES),
            ride("Premium", 656, Vehicle.CAR, AirConditioning.UNKNOWN),
        )
        val recognized = requireNotNull(offlineDecision("600 ka budget hai, options batao.", AssistMemory()))
        val result = budgetOptionsAnswer(SemanticScreen(emptyMap(), options = rides),
            RidePreferences().updated(recognized))

        assertEquals(rides.take(3).map { it.assistId }, result.references)
        val english = result.text(contextFor(Locale.US))
        assertTrue(english, english.contains("3 rides within 600 rupees"))
        assertTrue(english, english.contains("Mini is 289 rupees"))
        assertTrue(english, english.contains("Ride A/C has AC"))
        assertFalse(english, english.contains("Premium"))

        val urdu = result.text(contextFor(Locale.forLanguageTag("ur-PK")))
        assertTrue(urdu, urdu.contains("روپے"))
        assertTrue(urdu, urdu.contains("میں"))
        assertTrue(urdu, urdu.contains("Moto") && urdu.contains("Mini") && urdu.contains("Ride A/C"))
        assertFalse(urdu, urdu.contains("Premium"))
    }

    private fun ride(category: String, amount: Int, vehicle: Vehicle, ac: AirConditioning) =
        RideOption(category.lowercase(Locale.ROOT), category, vehicle, ac,
            Fare(amount.toBigDecimal(), "PKR", FareKind.DISPLAYED), false, ScreenBounds(0, 0, 100, 80))

    private fun contextFor(locale: Locale): Context {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        return context.createConfigurationContext(Configuration(context.resources.configuration).apply {
            setLocales(LocaleList(locale))
        })
    }
}
