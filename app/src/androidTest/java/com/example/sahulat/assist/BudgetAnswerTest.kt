package com.example.sahulat.assist

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.sahulat.accessibility.ScreenBounds
import com.example.sahulat.accessibility.ScreenNode
import com.example.sahulat.accessibility.ScreenSnapshot
import com.example.sahulat.guidance.AirConditioning
import com.example.sahulat.guidance.AssistanceMode
import com.example.sahulat.guidance.Fare
import com.example.sahulat.guidance.FareKind
import com.example.sahulat.guidance.RideOption
import com.example.sahulat.guidance.SemanticScreen
import com.example.sahulat.guidance.InDriveScreen
import com.example.sahulat.guidance.InDriveTargetResolver
import com.example.sahulat.guidance.ScreenRecognition
import com.example.sahulat.guidance.Vehicle
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BudgetAnswerTest {
    @Test fun languageVariantsResolveTheSameControlAndRideCardBounds() {
        val minus = ScreenBounds(20, 420, 68, 468)
        val area = ScreenBounds(0, 0, 400, 800)
        val node = ScreenNode("کرایہ کم کریں", null, null, minus, true, false, true, false,
            null, null, true, false)
        val controls = InDriveTargetResolver.resolve(ScreenSnapshot(1, 0, listOf(node), area), area)
        val mini = ride("Mini", 289, Vehicle.CAR, AirConditioning.UNKNOWN)
        val cooled = ride("Ride A/C", 347, Vehicle.CAR, AirConditioning.YES)
            .copy(targetBounds = ScreenBounds(100, 500, 240, 620))
        val premium = ride("Premium", 656, Vehicle.CAR, AirConditioning.UNKNOWN)
        val screen = SemanticScreen(controls, listOf(mini, cooled, premium),
            recognition = ScreenRecognition(InDriveScreen.FARE_SELECTION, 100))
        fun respond(query: String): AssistAnswer {
            val decision = requireNotNull(screenQuestion(query, screen))
            val memory = AssistMemory(preferences = RidePreferences().applyRequest(decision))
            return answer(decision, screen, memory, AssistanceMode.TEACH,
                next = { error("Unexpected navigation") }, review = { error("Unexpected review") })
        }
        listOf("Where do I reduce the fare?", "کرایہ کم کرنے کے لیے کہاں دباؤں؟",
            "Kiraya kam karne ke liye kahan dabaun?").forEach {
            assertEquals(minus, respond(it).target?.let { target -> screen.controls[target]?.bounds })
        }
        listOf("Which ride has AC?", "اے سی والی گاڑی کون سی ہے؟", "AC wali gari konsi hai?").forEach {
            val reply = respond(it)
            assertEquals(cooled.targetBounds, reply.ride?.target()?.bounds)
            assertTrue(reply.text(contextFor(Locale.forLanguageTag("ur-PK"))).contains("347"))
        }
        listOf("What options can I afford with 600 rupees?", "چھ سو روپے میں کون کون سی گاڑیاں ہیں؟",
            "600 ka budget hai options batao.").forEach {
            assertEquals(listOf(mini.assistId, cooled.assistId), respond(it).references)
        }
        assertEquals(listOf(mini.assistId, cooled.assistId),
            respond("منی اور اے سی والی گاڑی میں کیا فرق ہے؟").references)
    }

    @Test fun answerOnlyHasNoTargetAndDoesNotReadTheNavigationStep() {
        val prose = "Drivers can decline a lower offer. You may have to wait longer."
        val reply = answer(AssistDecision(AssistIntent.ANSWER, explanation = prose),
            SemanticScreen(emptyMap()), AssistMemory(), AssistanceMode.TEACH,
            next = { error("Unexpected navigation") }, review = { error("Unexpected review") })

        assertEquals(prose, reply.text(contextFor(Locale.US)))
        assertNull(reply.target)
        assertNull(reply.ride)
    }

    @Test fun fareFollowupLeadsWithExplanationAndCalculatesTheDifferenceLocally() {
        val mini = ride("Mini", 289, Vehicle.CAR, AirConditioning.UNKNOWN)
        val cooled = ride("Ride A/C", 347, Vehicle.CAR, AirConditioning.YES)
        val screen = SemanticScreen(emptyMap(), options = listOf(mini, cooled),
            recognition = ScreenRecognition(InDriveScreen.RIDE_OPTIONS, 100))
        val memory = AssistMemory(preferences = RidePreferences(budgetPkr = 600, acRequired = true),
            recentRides = listOf(cooled.assistId, mini.assistId))
        val prose = "If you can go without AC, compare the fares you see here."
        val reply = answer(AssistDecision(AssistIntent.SAVINGS, explanation = prose), screen, memory,
            AssistanceMode.ASSIST, next = { error("Unexpected navigation") }, review = { error("Unexpected review") })
        val text = reply.text(contextFor(Locale.US))

        assertTrue(text, text.startsWith(prose))
        assertTrue(text, text.contains("58") && text.contains("Mini"))
        assertEquals(listOf(cooled.assistId, mini.assistId), reply.references)
        assertNull(reply.target)
    }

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
